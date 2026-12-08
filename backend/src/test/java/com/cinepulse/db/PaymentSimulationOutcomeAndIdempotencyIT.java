package com.cinepulse.db;

import com.cinepulse.common.RedisKeys;
import com.cinepulse.ticket.QrTokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class PaymentSimulationOutcomeAndIdempotencyIT extends AbstractSpringFoundationIT {

    private static final AtomicInteger IP_SEQ = new AtomicInteger(10);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private QrTokenService qrTokenService;

    private FixtureBuilder fx;
    private String tag;
    private Long userAId;
    private String userAToken;
    private Long userBId;
    private String userBToken;
    private String adminToken;

    @BeforeEach
    void setupActors() throws Exception {
        fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        tag = UUID.randomUUID().toString().replace("-", "").substring(0, 8);

        String emailA = "pay_ua_" + tag + "@cinepulse.local";
        String emailB = "pay_ub_" + tag + "@cinepulse.local";
        String adminEmail = "pay_adm_" + tag + "@cinepulse.local";

        userAId = registerCustomer(emailA);
        userBId = registerCustomer(emailB);
        long adminId = registerCustomer(adminEmail);
        Long adminRoleId = SUPERUSER_JDBC.queryForObject("SELECT id FROM public.roles WHERE name = 'ADMIN'", Long.class);
        SUPERUSER_JDBC.update(
                "UPDATE public.users SET role_id = ?, authz_version = authz_version + 1 WHERE id = ?",
                adminRoleId, adminId
        );

        userAToken = loginMobile(emailA);
        userBToken = loginMobile(emailB);
        adminToken = loginMobile(adminEmail);

        stringRedisTemplate.delete(RedisKeys.rateLimitHold(userAId));
        stringRedisTemplate.delete(RedisKeys.rateLimitHold(userBId));
    }

    @Test
    void outcomeMatrixProducesExactDatabaseAndDtoStateWithDeliveryModeFallbackAndRedisCleanup() throws Exception {
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("mat_" + tag, new BigDecimal("250.00"), 6);

        // 1. SUCCESS with default M_TICKET (from user.ticket_mode)
        long seatSuccess = show.seatIds().get(0);
        long bkSuccess = createHoldViaHttp(userAToken, show.showId(), List.of(seatSuccess));
        assertThat(stringRedisTemplate.hasKey(RedisKeys.holdSeat(show.showId(), seatSuccess))).isTrue();

        UUID successKey = UUID.randomUUID();
        MvcResult successRes = mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", successKey.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + bkSuccess + ",\"paymentMethod\":\"UPI\",\"simulateOutcome\":\"SUCCESS\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingId").value(bkSuccess))
                .andExpect(jsonPath("$.bookingStatus").value("CONFIRMED"))
                .andExpect(jsonPath("$.paymentStatus").value("SUCCESS"))
                .andExpect(jsonPath("$.paymentMode").value("MOCK"))
                .andExpect(jsonPath("$.providerCode").value("MOCK_GATEWAY"))
                .andExpect(jsonPath("$.amountPaid").value(275.00))
                .andExpect(jsonPath("$.transactionRef").value(org.hamcrest.Matchers.matchesPattern("^SIM-TXN-[0-9A-HJKMNP-TV-Z]{12}$")))
                .andExpect(jsonPath("$.paidAt").isNotEmpty())
                .andExpect(jsonPath("$.ticketCode").value(org.hamcrest.Matchers.matchesPattern("^TKT-[0-9A-HJKMNP-TV-Z]{16}$")))
                .andExpect(jsonPath("$.whatsappMode").value("MOCK"))
                .andExpect(jsonPath("$.notificationStatus").value("MOCK_GENERATED"))
                .andExpect(jsonPath("$.simulated").value(true))
                .andReturn();

        JsonNode successJson = jsonMapper.readTree(successRes.getResponse().getContentAsString());
        long paymentId = successJson.get("paymentId").asLong();

        // Redis seat lock cleaned post-commit
        assertThat(stringRedisTemplate.hasKey(RedisKeys.holdSeat(show.showId(), seatSuccess))).isFalse();

        // Verify payment row, booking, show_seats, ticket (with QR regeneration parity), history, and GET /payments/{id}
        Map<String, Object> payRow = APP_JDBC.queryForMap(
                "SELECT payment_status, payment_mode, provider_code, amount, paid_at FROM public.payments WHERE id = ?",
                paymentId
        );
        assertThat(payRow.get("payment_status")).isEqualTo("SUCCESS");
        assertThat(payRow.get("payment_mode")).isEqualTo("MOCK");
        assertThat(payRow.get("provider_code")).isEqualTo("MOCK_GATEWAY");
        assertThat((BigDecimal) payRow.get("amount")).isEqualByComparingTo("275.00");
        assertThat(payRow.get("paid_at")).isNotNull();

        Map<String, Object> bkRow = APP_JDBC.queryForMap(
                "SELECT status, confirmed_at, hold_expires_at FROM public.bookings WHERE id = ?", bkSuccess
        );
        assertThat(bkRow.get("status")).isEqualTo("CONFIRMED");
        assertThat(bkRow.get("confirmed_at")).isNotNull();
        assertThat(bkRow.get("hold_expires_at")).isNotNull();
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.booking_status_history WHERE booking_id = ? AND old_status = 'HOLD' AND new_status = 'CONFIRMED'",
                Integer.class, bkSuccess
        )).isEqualTo(1);

        Map<String, Object> ssRow = APP_JDBC.queryForMap(
                "SELECT status, held_by_user_id, hold_expires_at FROM public.show_seats WHERE show_id = ? AND seat_id = ?",
                show.showId(), seatSuccess
        );
        assertThat(ssRow.get("status")).isEqualTo("BOOKED");
        assertThat(ssRow.get("held_by_user_id")).isNull();
        assertThat(ssRow.get("hold_expires_at")).isNull();

        Map<String, Object> tktRow = APP_JDBC.queryForMap(
                "SELECT ticket_code, qr_nonce, key_version, qr_token_hash, delivery_mode, status FROM public.tickets WHERE booking_id = ?",
                bkSuccess
        );
        assertThat(tktRow.get("status")).isEqualTo("ACTIVE");
        assertThat(tktRow.get("delivery_mode")).isEqualTo("M_TICKET");
        String regenerated = qrTokenService.regenerate(
                (String) tktRow.get("ticket_code"),
                bkSuccess,
                (String) tktRow.get("qr_nonce"),
                ((Number) tktRow.get("key_version")).intValue()
        );
        assertThat(QrTokenService.sha256HexLower(regenerated)).isEqualTo(tktRow.get("qr_token_hash"));

        // GET /api/v1/payments/{id} authorization check (owner 200, ADMIN 200, non-owner 403, missing 404)
        mockMvc.perform(get("/api/v1/payments/" + paymentId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("SUCCESS"))
                .andExpect(jsonPath("$.paymentMode").value("MOCK"))
                .andExpect(jsonPath("$.providerCode").value("MOCK_GATEWAY"))
                .andExpect(jsonPath("$.paidAt").isNotEmpty());

        mockMvc.perform(get("/api/v1/payments/" + paymentId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionRef").value(successJson.get("transactionRef").asString()));

        mockMvc.perform(get("/api/v1/payments/" + paymentId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userBToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/payments/999999999")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isNotFound());

        // 2. FAILED, CANCELLED, TIMED_OUT outcomes (release seats, paidAt null, no ticket, no notifications)
        assertNonSuccessOutcome(show, show.seatIds().get(1), "CARD", "FAILED", "FAILED", "FAILED");
        assertNonSuccessOutcome(show, show.seatIds().get(2), "NET_BANKING", "CANCELLED", "CANCELLED", "CANCELLED");
        assertNonSuccessOutcome(show, show.seatIds().get(3), "WALLET", "TIMED_OUT", "TIMED_OUT", "EXPIRED");

        // 3. Explicit BOX_OFFICE_PICKUP deliveryMode + 100% coupon zero-amount booking -> 0.00 SUCCESS
        String zeroCode = ("Z100_" + tag).toUpperCase();
        Instant now = Instant.now();
        SUPERUSER_JDBC.update(
                """
                INSERT INTO public.coupons (code, description, discount_type, discount_value, valid_from, valid_until, usage_limit, used_count, max_uses_per_user, is_active)
                VALUES (?, 'Free', 'PERCENTAGE', 100.00, ?, ?, 5, 0, 1, TRUE)
                """,
                zeroCode, Timestamp.from(now.minus(1, ChronoUnit.HOURS)), Timestamp.from(now.plus(3, ChronoUnit.DAYS))
        );
        long seatZero = show.seatIds().get(4);
        long bkZero = createHoldViaHttp(userAToken, show.showId(), List.of(seatZero));

        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + bkZero + ",\"paymentMethod\":\"WALLET\",\"couponCode\":\""
                                + zeroCode + "\",\"deliveryMode\":\"BOX_OFFICE_PICKUP\",\"simulateOutcome\":\"SUCCESS\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("SUCCESS"))
                .andExpect(jsonPath("$.bookingStatus").value("CONFIRMED"))
                .andExpect(jsonPath("$.amountPaid").value(0.00))
                .andExpect(jsonPath("$.ticketCode").isNotEmpty());

        assertThat(APP_JDBC.queryForObject(
                "SELECT delivery_mode FROM public.tickets WHERE booking_id = ?", String.class, bkZero
        )).isEqualTo("BOX_OFFICE_PICKUP");
        assertThat(APP_JDBC.queryForObject(
                "SELECT amount FROM public.payments WHERE booking_id = ? AND payment_status = 'SUCCESS'",
                BigDecimal.class, bkZero
        )).isEqualByComparingTo("0.00");
        assertThat(APP_JDBC.queryForObject(
                "SELECT status FROM public.tickets WHERE booking_id = ?", String.class, bkZero
        )).isEqualTo("ACTIVE");
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.notifications WHERE booking_id = ?", Integer.class, bkZero
        )).isEqualTo(2);
    }

    @Test
    void idempotencyReplayConflictAnd20ConcurrentCallsProduceExactOneWinner() throws Exception {
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("idem_" + tag, new BigDecimal("200.00"), 3);
        long bk1 = createHoldViaHttp(userAToken, show.showId(), List.of(show.seatIds().get(0)));
        long bk2 = createHoldViaHttp(userAToken, show.showId(), List.of(show.seatIds().get(1)));
        long bkB = createHoldViaHttp(userBToken, show.showId(), List.of(show.seatIds().get(2)));

        UUID key1 = UUID.randomUUID();
        MvcResult first = mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", key1.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + bk1 + ",\"paymentMethod\":\"UPI\",\"simulateOutcome\":\"SUCCESS\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String firstBody = first.getResponse().getContentAsString();

        // Exact same Idempotency-Key replay returns identical 200 payload
        MvcResult replay = mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", key1.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + bk1 + ",\"paymentMethod\":\"UPI\",\"simulateOutcome\":\"SUCCESS\"}"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(jsonMapper.readTree(replay.getResponse().getContentAsString()))
                .isEqualTo(jsonMapper.readTree(firstBody));

        // Same key for different booking -> 409 IDEMPOTENCY_KEY_REUSED
        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", key1.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + bk2 + ",\"paymentMethod\":\"UPI\",\"simulateOutcome\":\"SUCCESS\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));

        // Same key for different user -> 409 IDEMPOTENCY_KEY_REUSED
        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userBToken)
                        .header("Idempotency-Key", key1.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + bkB + ",\"paymentMethod\":\"UPI\",\"simulateOutcome\":\"SUCCESS\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));

        // Different key on already CONFIRMED booking (Edge 7) -> 409
        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + bk1 + ",\"paymentMethod\":\"UPI\",\"simulateOutcome\":\"SUCCESS\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_ALREADY_CONFIRMED"));

        // 20 concurrent distinct-key simulate calls on bk2 -> 1 SUCCESS (200), 19 Conflict (409)
        int threads = 20;
        CyclicBarrier barrier = new CyclicBarrier(threads);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<Integer>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit((Callable<Integer>) () -> {
                barrier.await(15, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/v1/payments/simulate")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                                .header("Idempotency-Key", UUID.randomUUID().toString())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"bookingId\":" + bk2 + ",\"paymentMethod\":\"CARD\",\"simulateOutcome\":\"SUCCESS\"}"))
                        .andReturn().getResponse().getStatus();
            }));
        }
        pool.shutdown();
        assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();

        List<Integer> codes = new ArrayList<>();
        for (Future<Integer> f : futures) {
            codes.add(f.get());
        }
        assertThat(codes.stream().filter(c -> c == 200).count()).isEqualTo(1);
        assertThat(codes.stream().filter(c -> c == 409).count()).isEqualTo(19);
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.payments WHERE booking_id = ?", Integer.class, bk2
        )).isEqualTo(1);

        // Concurrent same-key calls on bkB produce exactly 1 payment row
        UUID sharedKey = UUID.randomUUID();
        CyclicBarrier sameBarrier = new CyclicBarrier(6);
        ExecutorService samePool = Executors.newFixedThreadPool(6);
        List<Future<Integer>> sameFutures = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            sameFutures.add(samePool.submit(() -> {
                sameBarrier.await(15, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/v1/payments/simulate")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + userBToken)
                                .header("Idempotency-Key", sharedKey.toString())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"bookingId\":" + bkB + ",\"paymentMethod\":\"UPI\",\"simulateOutcome\":\"SUCCESS\"}"))
                        .andReturn().getResponse().getStatus();
            }));
        }
        samePool.shutdown();
        assertThat(samePool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();

        for (Future<Integer> f : sameFutures) {
            assertThat(f.get()).isEqualTo(200);
        }
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.payments WHERE booking_id = ?", Integer.class, bkB
        )).isEqualTo(1);
    }

    @Test
    void edge8ExpiredHoldDuringPaymentPersistsExpiredReleasesSeatsCleansRedisAndReturns409() throws Exception {
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("exp_" + tag, new BigDecimal("200.00"), 2);
        long seatId = show.seatIds().get(0);
        Instant past = Instant.now().minus(1, ChronoUnit.MINUTES);
        FixtureBuilder.HoldFixture expiredHold = fx.createHoldBooking(
                userAId, show, List.of(seatId), BigDecimal.ZERO.setScale(2), null, past
        );
        long bkId = expiredHold.bookingId();
        stringRedisTemplate.opsForValue().set(
                RedisKeys.holdSeat(show.showId(), seatId),
                RedisKeys.holdValue(userAId, expiredHold.idempotencyKey()),
                java.time.Duration.ofSeconds(60)
        );

        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + bkId + ",\"paymentMethod\":\"UPI\",\"simulateOutcome\":\"SUCCESS\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("HOLD_EXPIRED"));

        assertThat(APP_JDBC.queryForObject(
                "SELECT status FROM public.bookings WHERE id = ?", String.class, bkId
        )).isEqualTo("EXPIRED");
        assertThat(APP_JDBC.queryForObject(
                "SELECT status FROM public.show_seats WHERE show_id = ? AND seat_id = ?",
                String.class, show.showId(), seatId
        )).isEqualTo("AVAILABLE");
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.payments WHERE booking_id = ?", Integer.class, bkId
        )).isZero();
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.notifications WHERE booking_id = ?", Integer.class, bkId
        )).isZero();
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.booking_status_history WHERE booking_id = ? AND old_status = 'HOLD' AND new_status = 'EXPIRED'",
                Integer.class, bkId
        )).isEqualTo(1);
        assertThat(stringRedisTemplate.hasKey(RedisKeys.holdSeat(show.showId(), seatId))).isFalse();

        // Client-supplied amount/discount tamper fields cannot alter the locked booking's charged amount
        long tamperHold = createHoldViaHttp(userAToken, show.showId(), List.of(show.seatIds().get(1)));
        MvcResult tamperRes = mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + tamperHold
                                + ",\"paymentMethod\":\"UPI\",\"simulateOutcome\":\"SUCCESS\","
                                + "\"amount\":1.00,\"amountPaid\":1.00,\"totalPrice\":0.00,\"discountAmount\":500.00}"))
                .andReturn();
        int tamperStatus = tamperRes.getResponse().getStatus();
        assertThat(tamperStatus).isIn(200, 400);
        if (tamperStatus == 200) {
            JsonNode tamperJson = jsonMapper.readTree(tamperRes.getResponse().getContentAsString());
            assertThat(tamperJson.get("amountPaid").decimalValue()).isEqualByComparingTo("220.00");
            assertThat(APP_JDBC.queryForObject(
                    "SELECT amount FROM public.payments WHERE booking_id = ?", BigDecimal.class, tamperHold
            )).isEqualByComparingTo("220.00");
        } else {
            assertThat(APP_JDBC.queryForObject(
                    "SELECT COUNT(*) FROM public.payments WHERE booking_id = ?", Integer.class, tamperHold
            )).isZero();
        }

        // Non-owner ownership check + invalid enums + unauthenticated check
        FixtureBuilder.ShowFixture show2 = fx.createShowWithSeats("own_" + tag, new BigDecimal("200.00"), 1);
        long otherHold = createHoldViaHttp(userAToken, show2.showId(), List.of(show2.seatIds().get(0)));
        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userBToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + otherHold + ",\"paymentMethod\":\"UPI\",\"simulateOutcome\":\"SUCCESS\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + otherHold + ",\"paymentMethod\":\"UPI\",\"simulateOutcome\":\"SUCCESS\"}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + otherHold + ",\"paymentMethod\":\"BITCOIN\",\"simulateOutcome\":\"SUCCESS\"}"))
                .andExpect(status().isBadRequest());
    }

    private void assertNonSuccessOutcome(
            FixtureBuilder.ShowFixture show,
            long seatId,
            String method,
            String outcome,
            String expectedPayStatus,
            String expectedBkStatus
    ) throws Exception {
        long bkId = createHoldViaHttp(userAToken, show.showId(), List.of(seatId));

        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + bkId + ",\"paymentMethod\":\"" + method
                                + "\",\"simulateOutcome\":\"" + outcome + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value(expectedPayStatus))
                .andExpect(jsonPath("$.bookingStatus").value(expectedBkStatus))
                .andExpect(jsonPath("$.paidAt").doesNotExist())
                .andExpect(jsonPath("$.ticketCode").doesNotExist())
                .andExpect(jsonPath("$.notificationStatus").doesNotExist());

        assertThat(APP_JDBC.queryForObject(
                "SELECT status FROM public.bookings WHERE id = ?", String.class, bkId
        )).isEqualTo(expectedBkStatus);
        if ("CANCELLED".equals(expectedBkStatus)) {
            assertThat(APP_JDBC.queryForObject(
                    "SELECT cancelled_at FROM public.bookings WHERE id = ?", Timestamp.class, bkId
            )).isNotNull();
        }
        Map<String, Object> payRow = APP_JDBC.queryForMap(
                "SELECT payment_status, paid_at FROM public.payments WHERE booking_id = ?", bkId
        );
        assertThat(payRow.get("payment_status")).isEqualTo(expectedPayStatus);
        assertThat(payRow.get("paid_at")).isNull();

        Map<String, Object> seatRow = APP_JDBC.queryForMap(
                "SELECT status, held_by_user_id, hold_expires_at FROM public.show_seats WHERE show_id = ? AND seat_id = ?",
                show.showId(), seatId
        );
        assertThat(seatRow.get("status")).isEqualTo("AVAILABLE");
        assertThat(seatRow.get("held_by_user_id")).isNull();
        assertThat(seatRow.get("hold_expires_at")).isNull();

        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.booking_status_history WHERE booking_id = ? AND old_status = 'HOLD' AND new_status = ?",
                Integer.class, bkId, expectedBkStatus
        )).isEqualTo(1);
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.tickets WHERE booking_id = ?", Integer.class, bkId
        )).isZero();
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.notifications WHERE booking_id = ?", Integer.class, bkId
        )).isZero();
        assertThat(stringRedisTemplate.hasKey(RedisKeys.holdSeat(show.showId(), seatId))).isFalse();
    }

    @Test
    void paymentWithoutWhatsappConsentReturns400WhatsappNumberRequired() throws Exception {
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("nowa_" + tag, new BigDecimal("200.00"), 2);
        SUPERUSER_JDBC.update(
                "UPDATE public.users SET whatsapp_opt_in = FALSE, whatsapp_number = NULL, whatsapp_opted_in_at = NULL, whatsapp_consent_source = NULL WHERE id = ?",
                userBId
        );
        long seatId = show.seatIds().get(0);
        long bkId = createHoldViaHttp(userBToken, show.showId(), List.of(seatId));

        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userBToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + bkId + ",\"paymentMethod\":\"UPI\",\"simulateOutcome\":\"SUCCESS\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("WHATSAPP_NUMBER_REQUIRED"));
    }

    private long createHoldViaHttp(String token, long showId, List<Long> seatIds) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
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
                Long.class, "PayUser", email, hash
        );
        APP_JDBC.update(
                "UPDATE public.users SET whatsapp_number = '+919876543210', whatsapp_opt_in = TRUE, whatsapp_opted_in_at = NOW(), whatsapp_consent_source = 'REGISTRATION' WHERE id = ?",
                userId
        );
        return userId;
    }

    private String loginMobile(String email) throws Exception {
        int octet = IP_SEQ.incrementAndGet();
        String ip = "10.22." + (octet / 250) + "." + (octet % 250 + 1);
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
