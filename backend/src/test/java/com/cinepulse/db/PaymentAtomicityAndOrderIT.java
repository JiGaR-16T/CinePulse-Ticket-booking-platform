package com.cinepulse.db;

import com.cinepulse.common.RedisKeys;
import com.cinepulse.payment.PaymentSettlementSteps;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class PaymentAtomicityAndOrderIT extends AbstractSpringFoundationIT {

    private static final AtomicInteger IP_SEQ = new AtomicInteger(10);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @MockitoSpyBean
    private PaymentSettlementSteps settlementSteps;

    private FixtureBuilder fx;
    private String tag;
    private Long userId;
    private String userToken;

    @BeforeEach
    void setupActor() throws Exception {
        fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        tag = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String email = "atom_" + tag + "@cinepulse.local";
        userId = registerCustomer(email);
        userToken = loginMobile(email);
        stringRedisTemplate.delete(RedisKeys.rateLimitHold(userId));
    }

    @AfterEach
    void resetSpy() {
        reset(settlementSteps);
    }

    @Test
    void step3FailureAtPendingPaymentInsertRollsBackCompletelyAndBookingRemainsRetryable() throws Exception {
        doThrow(new DataAccessResourceFailureException("Injected Step 3 PENDING insert failure"))
                .when(settlementSteps).insertPendingPayment(any());
        assertRollbackAndRetryRecovery("s3");
    }

    @Test
    void step4FailureAtPaymentSuccessUpdateRollsBackCompletelyAndBookingRemainsRetryable() throws Exception {
        doThrow(new DataAccessResourceFailureException("Injected Step 4 SUCCESS transition failure"))
                .when(settlementSteps).markPaymentSucceeded(any(), any(Instant.class));
        assertRollbackAndRetryRecovery("s4");
    }

    @Test
    void step5FailureAtCouponConsumeRollsBackCompletelyAndBookingRemainsRetryable() throws Exception {
        doThrow(new DataAccessResourceFailureException("Injected Step 5 coupon consume failure"))
                .when(settlementSteps).consumeCoupon(any(), anyLong(), anyLong(), any(BigDecimal.class), any(Instant.class));
        assertRollbackAndRetryRecovery("s5");
    }

    @Test
    void step6FailureAtBookingConfirmRollsBackCompletelyAndBookingRemainsRetryable() throws Exception {
        doThrow(new DataAccessResourceFailureException("Injected Step 6 booking CONFIRMED failure"))
                .when(settlementSteps).confirmBooking(any(), any(Instant.class));
        assertRollbackAndRetryRecovery("s6");
    }

    @Test
    void step7FailureAtShowSeatsBookedRollsBackCompletelyAndBookingRemainsRetryable() throws Exception {
        doThrow(new DataAccessResourceFailureException("Injected Step 7 show_seats BOOKED failure"))
                .when(settlementSteps).bookShowSeats(anyList());
        assertRollbackAndRetryRecovery("s7");
    }

    @Test
    void step8FailureAtTicketInsertRollsBackCompletelyAndBookingRemainsRetryable() throws Exception {
        doThrow(new DataAccessResourceFailureException("Injected Step 8 ACTIVE ticket insert failure"))
                .when(settlementSteps).insertActiveTicket(any());
        assertRollbackAndRetryRecovery("s8");
    }

    @Test
    void step9FailureAtOutboxInsertRollsBackCompletelyAndBookingRemainsRetryable() throws Exception {
        doThrow(new DataAccessResourceFailureException("Injected Step 9 notification outbox failure"))
                .when(settlementSteps).writeConfirmationHistoryAndOutbox(any(), any(Instant.class));
        assertRollbackAndRetryRecovery("s9");
    }

    @Test
    void test110To112AndOrderProofRejectPrematureTicketAndIllegalBookingSettlement() throws Exception {
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("ord_" + tag, new BigDecimal("220.00"), 2);
        long seatId = show.seatIds().get(0);
        long holdBookingId = createHoldViaHttp(show.showId(), List.of(seatId));

        // Direct ticket INSERT before booking CONFIRMED & SUCCESS payment fails trigger (order proof),
        // even if a PENDING payment exists for the HOLD booking
        SqlAssertions.assertThrowsSqlState("P0001", () -> {
            APP_JDBC.update(
                    """
                    INSERT INTO public.payments (booking_id, idempotency_key, payment_mode, provider_code, amount, payment_method, payment_status, transaction_ref, paid_at)
                    VALUES (?, ?, 'MOCK', 'MOCK_GATEWAY', 242.00, 'UPI', 'PENDING', ?, NULL)
                    """,
                    holdBookingId, UUID.randomUUID(), "SIM-TXN-" + tag.toUpperCase() + "1234"
            );
            APP_JDBC.update(
                    """
                    INSERT INTO public.tickets (booking_id, ticket_code, qr_nonce, key_version, qr_token_hash, delivery_mode, status)
                    VALUES (?, ?, 'nonce1234567890123456', 1, ?, 'M_TICKET', 'ACTIVE')
                    """,
                    holdBookingId,
                    "TKT-" + tag.toUpperCase() + "ABCDEFGH",
                    "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789"
            );
        });

        // #111: Booking cannot confirm directly without SUCCESS payment
        SqlAssertions.assertThrowsSqlState("P0001", () -> APP_JDBC.update(
                "UPDATE public.bookings SET status = 'CONFIRMED', confirmed_at = NOW() WHERE id = ?",
                holdBookingId
        ));

        // #112: Same-UPDATE financial tamper during HOLD -> EXPIRED rejected
        SqlAssertions.assertThrowsSqlState("P0001", () -> APP_JDBC.update(
                "UPDATE public.bookings SET status = 'EXPIRED', total_price = 1.00 WHERE id = ?",
                holdBookingId
        ));

        // Real FAILED payment transitions booking -> FAILED, and #110 backward FAILED -> HOLD rejected
        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + holdBookingId + ",\"paymentMethod\":\"UPI\",\"simulateOutcome\":\"FAILED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingStatus").value("FAILED"));

        SqlAssertions.assertThrowsSqlState("P0001", () -> APP_JDBC.update(
                "UPDATE public.bookings SET status = 'HOLD' WHERE id = ?",
                holdBookingId
        ));
    }

    private void assertRollbackAndRetryRecovery(String stepTag) throws Exception {
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats(stepTag + "_" + tag, new BigDecimal("250.00"), 2);
        long seatId = show.seatIds().get(0);
        long bookingId = createHoldViaHttp(show.showId(), List.of(seatId));

        String couponCode = (stepTag + "_" + tag).toUpperCase();
        Instant now = Instant.now();
        SUPERUSER_JDBC.update(
                """
                INSERT INTO public.coupons (code, description, discount_type, discount_value, valid_from, valid_until, usage_limit, used_count, max_uses_per_user, is_active)
                VALUES (?, 'Atomicity coupon', 'FLAT', 50.00, ?, ?, 5, 0, 1, TRUE)
                """,
                couponCode, Timestamp.from(now.minus(1, ChronoUnit.HOURS)), Timestamp.from(now.plus(3, ChronoUnit.DAYS))
        );

        UUID idemKey = UUID.randomUUID();
        int failedStatus = mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .header("Idempotency-Key", idemKey.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + bookingId + ",\"paymentMethod\":\"UPI\",\"couponCode\":\""
                                + couponCode + "\",\"simulateOutcome\":\"SUCCESS\"}"))
                .andReturn().getResponse().getStatus();

        assertThat(failedStatus).isGreaterThanOrEqualTo(500);

        // Entire transaction rolled back: no payment, coupon unchanged, seat still HOLD, booking still HOLD, no ticket, no notifications
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.payments WHERE booking_id = ?", Integer.class, bookingId
        )).isZero();
        assertThat(APP_JDBC.queryForObject(
                "SELECT used_count FROM public.coupons WHERE code = ?", Integer.class, couponCode
        )).isZero();
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.coupon_usage WHERE booking_id = ?", Integer.class, bookingId
        )).isZero();
        assertThat(APP_JDBC.queryForObject(
                "SELECT status FROM public.bookings WHERE id = ?", String.class, bookingId
        )).isEqualTo("HOLD");
        assertThat(APP_JDBC.queryForObject(
                "SELECT discount_amount FROM public.bookings WHERE id = ?", BigDecimal.class, bookingId
        )).isEqualByComparingTo("0.00");
        assertThat(APP_JDBC.queryForObject(
                "SELECT status FROM public.show_seats WHERE show_id = ? AND seat_id = ?",
                String.class, show.showId(), seatId
        )).isEqualTo("HOLD");
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.tickets WHERE booking_id = ?", Integer.class, bookingId
        )).isZero();
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.notifications WHERE booking_id = ?", Integer.class, bookingId
        )).isZero();
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.booking_status_history WHERE booking_id = ?", Integer.class, bookingId
        )).isEqualTo(1);
        assertThat(stringRedisTemplate.hasKey(RedisKeys.holdSeat(show.showId(), seatId))).isTrue();

        // Clear fault and retry with the same Idempotency-Key -> succeeds atomically!
        reset(settlementSteps);
        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .header("Idempotency-Key", idemKey.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + bookingId + ",\"paymentMethod\":\"UPI\",\"couponCode\":\""
                                + couponCode + "\",\"simulateOutcome\":\"SUCCESS\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("SUCCESS"))
                .andExpect(jsonPath("$.bookingStatus").value("CONFIRMED"))
                .andExpect(jsonPath("$.amountPaid").value(225.00))
                .andExpect(jsonPath("$.ticketCode").isNotEmpty());

        assertThat(APP_JDBC.queryForObject(
                "SELECT used_count FROM public.coupons WHERE code = ?", Integer.class, couponCode
        )).isEqualTo(1);
    }

    private long createHoldViaHttp(long showId, List<Long> seatIds) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showId\":" + showId + ",\"seatIds\":" + jsonMapper.writeValueAsString(seatIds) + "}"))
                .andExpect(status().isCreated())
                .andReturn();
        return jsonMapper.readTree(res.getResponse().getContentAsString()).get("bookingId").asLong();
    }

    private long registerCustomer(String email) {
        String hash = new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, 12).encode("Password123");
        Long userId = APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, NULL)",
                Long.class, "AtomUser", email, hash
        );
        APP_JDBC.update(
                "UPDATE public.users SET whatsapp_number = '+919876543210', whatsapp_opt_in = TRUE, whatsapp_opted_in_at = NOW(), whatsapp_consent_source = 'REGISTRATION' WHERE id = ?",
                userId
        );
        return userId;
    }

    private String loginMobile(String email) throws Exception {
        int octet = IP_SEQ.incrementAndGet();
        String ip = "10.23." + (octet / 250) + "." + (octet % 250 + 1);
        MvcResult res = mockMvc.perform(post("/api/v1/mobile/auth/login")
                        .with(req -> {
                            req.setRemoteAddr(ip);
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return jsonMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asString();
    }
}
