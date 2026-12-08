package com.cinepulse.db;

import com.cinepulse.admin.PerBookingShowCancellationExecutor;
import com.cinepulse.common.RedisKeys;
import com.cinepulse.refund.RefundProvider;
import com.cinepulse.refund.RefundProvider.RefundExecutionResult;
import com.cinepulse.refund.RefundStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class RefundFailureRetryAndShowCancelIsolationIT extends AbstractSpringFoundationIT {

    private static final AtomicInteger IP_SEQ = new AtomicInteger(10);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @MockitoSpyBean
    private RefundProvider refundProvider;

    @MockitoSpyBean
    private PerBookingShowCancellationExecutor perBookingExecutor;

    private FixtureBuilder fx;
    private String tag;
    private long userId;
    private String userToken;
    private String adminToken;

    @BeforeEach
    void setupActors() throws Exception {
        reset(refundProvider, perBookingExecutor);
        fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        tag = UUID.randomUUID().toString().replace("-", "").substring(0, 8);

        String adminEmail = "rfi_adm_" + tag + "@cinepulse.local";
        String userEmail = "rfi_usr_" + tag + "@cinepulse.local";

        long adminId = registerCustomer(adminEmail);
        Long adminRoleId = SUPERUSER_JDBC.queryForObject("SELECT id FROM public.roles WHERE name = 'ADMIN'", Long.class);
        SUPERUSER_JDBC.update(
                "UPDATE public.users SET role_id = ?, authz_version = authz_version + 1 WHERE id = ?",
                adminRoleId, adminId
        );
        userId = registerCustomer(userEmail);

        adminToken = loginMobile(adminEmail);
        userToken = loginMobile(userEmail);
        stringRedisTemplate.delete(RedisKeys.rateLimitHold(userId));
    }

    @AfterEach
    void resetSpies() {
        reset(refundProvider, perBookingExecutor);
    }

    @Test
    void refundFailureHookAdminRetryRaceAndProcessedImmutability() throws Exception {
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("rf_" + tag, new BigDecimal("200.00"), 2);
        long bookingId = createHoldAndConfirm(userToken, show.showId(), show.seatIds().get(0));

        // Force MockRefundProvider to simulate FAILED once -> INITIATED -> FAILED row commits cleanly
        doReturn(new RefundExecutionResult(RefundStatus.FAILED, "Simulated failure hook"))
                .when(refundProvider).process(any(), anyString());

        mockMvc.perform(put("/api/v1/bookings/" + bookingId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Trigger refund retry test\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.refundStatus").value("FAILED"))
                .andExpect(jsonPath("$.refundAmount").value(220.00));

        Map<String, Object> refundRow = APP_JDBC.queryForMap(
                "SELECT id, refund_status, completed_at, amount FROM public.refunds WHERE booking_id = ?",
                bookingId
        );
        long refundId = ((Number) refundRow.get("id")).longValue();
        assertThat(refundRow.get("refund_status")).isEqualTo("FAILED");
        assertThat(refundRow.get("completed_at")).isNull();
        assertThat((BigDecimal) refundRow.get("amount")).isEqualByComparingTo("220.00");

        // Admin filter finds FAILED refund
        mockMvc.perform(get("/api/v1/admin/refunds")
                        .param("refundStatus", "FAILED")
                        .param("bookingId", String.valueOf(bookingId))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(refundId))
                .andExpect(jsonPath("$.content[0].refundStatus").value("FAILED"));

        // Non-admin cannot call admin refund list or retry -> 403
        mockMvc.perform(post("/api/v1/admin/refunds/" + refundId + "/retry")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden());

        // Restore real MockRefundProvider behavior and race 5 concurrent retries -> exact 1 200 and 4 409s
        reset(refundProvider);
        int threads = 5;
        CyclicBarrier barrier = new CyclicBarrier(threads);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<Integer>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                barrier.await(15, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/v1/admin/refunds/" + refundId + "/retry")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                        .andReturn().getResponse().getStatus();
            }));
        }
        pool.shutdown();
        assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();

        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> f : futures) {
            statuses.add(f.get());
        }
        assertThat(statuses.stream().filter(s -> s == 200).count()).isEqualTo(1);
        assertThat(statuses.stream().filter(s -> s == 409).count()).isEqualTo(4);

        // Retrying PROCESSED -> 409; PROCESSED row immutable in DB
        mockMvc.perform(post("/api/v1/admin/refunds/" + refundId + "/retry")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REFUND_NOT_FAILED"));

        assertThatThrownBy(() -> APP_JDBC.update(
                "UPDATE public.refunds SET reason = 'Tampered' WHERE id = ?", refundId))
                .hasMessageContaining("PROCESSED refund");

        // INITIATED refund row also rejected cleanly with 409 on retry
        long booking2 = createHoldAndConfirm(userToken, show.showId(), show.seatIds().get(1));
        Long payment2Id = APP_JDBC.queryForObject(
                "SELECT id FROM public.payments WHERE booking_id = ? AND payment_status = 'SUCCESS'",
                Long.class, booking2
        );
        Long initiatedRefundId = APP_JDBC.queryForObject(
                """
                INSERT INTO public.refunds (payment_id, booking_id, refund_mode, amount, refund_status, reason, refund_ref, created_at)
                VALUES (?, ?, 'MOCK', 220.00, 'INITIATED', 'Pending', ?, NOW())
                RETURNING id
                """,
                Long.class, payment2Id, booking2, "SIM-REF-INIT" + tag.toUpperCase()
        );
        mockMvc.perform(post("/api/v1/admin/refunds/" + initiatedRefundId + "/retry")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REFUND_NOT_FAILED"));
    }

    @Test
    void adminShowCancelPerBookingFailureIsolationAndIdempotentRerun() throws Exception {
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("iso_" + tag, new BigDecimal("250.00"), 4);

        // Booking 1: HOLD
        MvcResult holdRes = mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showId\":" + show.showId() + ",\"seatIds\":[" + show.seatIds().get(0) + "]}"))
                .andExpect(status().isCreated())
                .andReturn();
        long holdBookingId = jsonMapper.readTree(holdRes.getResponse().getContentAsString()).get("bookingId").asLong();

        // Booking 2 & Booking 3: CONFIRMED paid
        long confirmedBookingA = createHoldAndConfirm(userToken, show.showId(), show.seatIds().get(1));
        long confirmedBookingB = createHoldAndConfirm(userToken, show.showId(), show.seatIds().get(2));

        // Inject failure ONLY for confirmedBookingA
        doThrow(new RuntimeException("Simulated per-booking failure"))
                .when(perBookingExecutor)
                .cancelOneBookingInNewTx(any(Long.class), eq(show.showId()), eq(confirmedBookingA));

        mockMvc.perform(put("/api/v1/admin/shows/" + show.showId() + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.showId").value(show.showId()))
                .andExpect(jsonPath("$.showStatus").value("CANCELLED"))
                .andExpect(jsonPath("$.cancelledBookings").value(2))
                .andExpect(jsonPath("$.refundedBookings").value(1))
                .andExpect(jsonPath("$.failures.length()").value(1))
                .andExpect(jsonPath("$.failures[0].bookingId").value(confirmedBookingA));

        // Verify HOLD and confirmedBookingB are CANCELLED while confirmedBookingA rolled back cleanly
        assertThat(APP_JDBC.queryForObject(
                "SELECT status FROM public.bookings WHERE id = ?", String.class, holdBookingId))
                .isEqualTo("CANCELLED");
        assertThat(APP_JDBC.queryForObject(
                "SELECT status FROM public.bookings WHERE id = ?", String.class, confirmedBookingB))
                .isEqualTo("CANCELLED");
        assertThat(APP_JDBC.queryForObject(
                "SELECT status FROM public.bookings WHERE id = ?", String.class, confirmedBookingA))
                .isEqualTo("CONFIRMED");
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.refunds WHERE booking_id = ?", Integer.class, confirmedBookingA))
                .isZero();

        // Clear fault and re-run PUT /admin/shows/{id}/cancel -> processes ONLY confirmedBookingA
        reset(perBookingExecutor);
        mockMvc.perform(put("/api/v1/admin/shows/" + show.showId() + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cancelledBookings").value(1))
                .andExpect(jsonPath("$.refundedBookings").value(1))
                .andExpect(jsonPath("$.failures.length()").value(0));

        assertThat(APP_JDBC.queryForObject(
                "SELECT status FROM public.bookings WHERE id = ?", String.class, confirmedBookingA))
                .isEqualTo("CANCELLED");
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.refunds WHERE booking_id = ? AND refund_status = 'PROCESSED'",
                Integer.class, confirmedBookingA)).isEqualTo(1);
    }

    private long createHoldAndConfirm(String token, long showId, long seatId) throws Exception {
        MvcResult holdRes = mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showId\":" + showId + ",\"seatIds\":[" + seatId + "]}"))
                .andExpect(status().isCreated())
                .andReturn();
        long bookingId = jsonMapper.readTree(holdRes.getResponse().getContentAsString()).get("bookingId").asLong();

        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + bookingId + ",\"paymentMethod\":\"UPI\",\"simulateOutcome\":\"SUCCESS\"}"))
                .andExpect(status().isOk());
        return bookingId;
    }

    private long registerCustomer(String email) {
        String hash = new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, 12).encode("Password123");
        Long userId = APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, ?)",
                Long.class, "Rfi User", email, hash, "+9198" + Math.abs(email.hashCode() % 100000000)
        );
        APP_JDBC.update(
                "UPDATE public.users SET whatsapp_number = '+919876543210', whatsapp_opt_in = TRUE, whatsapp_opted_in_at = NOW(), whatsapp_consent_source = 'REGISTRATION' WHERE id = ?",
                userId
        );
        return userId;
    }

    private String loginMobile(String email) throws Exception {
        int octet = IP_SEQ.incrementAndGet();
        String ip = "10.31." + (octet / 250) + "." + (octet % 250 + 1);
        MvcResult res = mockMvc.perform(post("/api/v1/mobile/auth/login")
                        .with(req -> {
                            req.setRemoteAddr(ip);
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode node = jsonMapper.readTree(res.getResponse().getContentAsString());
        return node.get("accessToken").asString();
    }
}
