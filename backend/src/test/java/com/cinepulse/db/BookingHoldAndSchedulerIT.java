package com.cinepulse.db;

import com.cinepulse.booking.HoldExpiryScheduler;
import com.cinepulse.common.RedisKeys;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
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

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class BookingHoldAndSchedulerIT extends AbstractSpringFoundationIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private HoldExpiryScheduler holdExpiryScheduler;

    private FixtureBuilder fx;
    private String tag;
    private Long userAId;
    private String userAToken;
    private Long userBId;
    private String userBToken;

    @BeforeEach
    void setupUsers() throws Exception {
        fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        tag = UUID.randomUUID().toString().substring(0, 8);
        String emailA = "hold_a_" + tag + "@cinepulse.local";
        String emailB = "hold_b_" + tag + "@cinepulse.local";
        userAId = registerCustomer(emailA);
        userBId = registerCustomer(emailB);
        userAToken = loginMobile(emailA, 1);
        userBToken = loginMobile(emailB, 2);
        stringRedisTemplate.delete(RedisKeys.rateLimitHold(userAId));
        stringRedisTemplate.delete(RedisKeys.rateLimitHold(userBId));
    }

    @Test
    void happyPathSingleAndTenSeatHoldWithCapLayoutAndQueryCountGuard() throws Exception {
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("hp_" + tag, new BigDecimal("250.00"), 12);

        // 1-seat hold: subtotal=250.00, 10% fee=25.00, total=275.00
        UUID key1 = UUID.randomUUID();
        MvcResult singleRes = mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", key1.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(holdJson(show.showId(), List.of(show.seatIds().get(0)))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.bookingReference").value(org.hamcrest.Matchers.matchesPattern("^CP-\\d{8}-[0-9A-Z]{6}$")))
                .andExpect(jsonPath("$.status").value("HOLD"))
                .andExpect(jsonPath("$.ticketSubtotal").value(250.00))
                .andExpect(jsonPath("$.convenienceFee").value(25.00))
                .andExpect(jsonPath("$.totalPrice").value(275.00))
                .andExpect(jsonPath("$.seats.length()").value(1))
                .andReturn();

        JsonNode singleJson = jsonMapper.readTree(singleRes.getResponse().getContentAsString());
        long booking1Id = singleJson.get("bookingId").asLong();
        Instant created1 = Instant.parse(singleJson.get("createdAt").asString());
        Instant expires1 = Instant.parse(singleJson.get("holdExpiresAt").asString());
        Instant server1 = Instant.parse(singleJson.get("serverTime").asString());
        assertThat(server1).isAfterOrEqualTo(created1).isBefore(expires1);
        assertThat(ChronoUnit.SECONDS.between(created1, expires1)).isBetween(595L, 605L);

        // Verify PostgreSQL tables & append-only status history
        Map<String, Object> bkRow = APP_JDBC.queryForMap(
                "SELECT status, ticket_subtotal, convenience_fee, total_price FROM public.bookings WHERE id = ?",
                booking1Id
        );
        assertThat(bkRow.get("status")).isEqualTo("HOLD");
        assertThat((BigDecimal) bkRow.get("ticket_subtotal")).isEqualByComparingTo("250.00");
        assertThat((BigDecimal) bkRow.get("convenience_fee")).isEqualByComparingTo("25.00");
        assertThat((BigDecimal) bkRow.get("total_price")).isEqualByComparingTo("275.00");

        Map<String, Object> seatRow = APP_JDBC.queryForMap(
                "SELECT status, held_by_user_id, hold_expires_at FROM public.show_seats WHERE show_id = ? AND seat_id = ?",
                show.showId(), show.seatIds().get(0)
        );
        assertThat(seatRow.get("status")).isEqualTo("HOLD");
        assertThat(((Number) seatRow.get("held_by_user_id")).longValue()).isEqualTo(userAId);
        assertThat(seatRow.get("hold_expires_at")).isNotNull();

        List<Map<String, Object>> history = APP_JDBC.queryForList(
                "SELECT old_status, new_status FROM public.booking_status_history WHERE booking_id = ?",
                booking1Id
        );
        assertThat(history).hasSize(1);
        assertThat(history.get(0).get("old_status")).isNull();
        assertThat(history.get(0).get("new_status")).isEqualTo("HOLD");

        // Verify Redis key + value + TTL
        String redisKey1 = RedisKeys.holdSeat(show.showId(), show.seatIds().get(0));
        assertThat(stringRedisTemplate.opsForValue().get(redisKey1))
                .isEqualTo(RedisKeys.holdValue(userAId, key1));
        Long ttl1 = stringRedisTemplate.getExpire(redisKey1, TimeUnit.SECONDS);
        assertThat(ttl1).isNotNull().isBetween(500L, 600L);

        // Seat layout shows HELD_BY_ME for owner vs HOLD for other caller
        mockMvc.perform(get("/api/v1/shows/" + show.showId() + "/seat-layout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.seats[0].effectiveStatus").value("HELD_BY_ME"));

        mockMvc.perform(get("/api/v1/shows/" + show.showId() + "/seat-layout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userBToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.seats[0].effectiveStatus").value("HOLD"));

        // 10-seat hold (₹2500 subtotal -> 10% capped at ₹150.00 fee, total ₹2650.00) + Hibernate Statistics N+1 guard
        List<Long> tenSeats = new ArrayList<>(show.seatIds().subList(1, 11));
        Collections.reverse(tenSeats); // reverse order must still lock cleanly ascending!

        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        try {
            stats.clear();
            mockMvc.perform(post("/api/v1/bookings/hold")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + userBToken)
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(holdJson(show.showId(), tenSeats)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.ticketSubtotal").value(2500.00))
                    .andExpect(jsonPath("$.convenienceFee").value(150.00))
                    .andExpect(jsonPath("$.totalPrice").value(2650.00))
                    .andExpect(jsonPath("$.seats.length()").value(10));

            assertThat(stats.getPrepareStatementCount())
                    .as("10-seat hold must execute bounded Hibernate SQL statements (no per-seat N+1)")
                    .isLessThanOrEqualTo(10L);
        } finally {
            stats.setStatisticsEnabled(false);
        }
    }

    @Test
    void validationAndBookableShowFailures() throws Exception {
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("val_" + tag, new BigDecimal("200.00"), 12);
        FixtureBuilder.ShowFixture otherShow = fx.createShowWithSeats("val2_" + tag, new BigDecimal("200.00"), 2);

        // Missing & invalid Idempotency-Key -> 400
        mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(holdJson(show.showId(), List.of(show.seatIds().get(0)))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_IDEMPOTENCY_KEY"));

        mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", "bad-uuid")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(holdJson(show.showId(), List.of(show.seatIds().get(0)))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_IDEMPOTENCY_KEY"));

        // Empty / duplicate / >10 / wrong-show seats -> 400
        mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(holdJson(show.showId(), List.of())))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(holdJson(show.showId(), List.of(show.seatIds().get(0), show.seatIds().get(0)))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("DUPLICATE_SEAT_SELECTION"));

        mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(holdJson(show.showId(), show.seatIds().subList(0, 11))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SEAT_LIMIT_EXCEEDED"));

        mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(holdJson(show.showId(), List.of(otherShow.seatIds().get(0)))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SEAT_SELECTION"));

        // Non-existent show -> 404
        mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(holdJson(99999999L, List.of(show.seatIds().get(0)))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SHOW_NOT_FOUND"));

        // Cancelled & past shows -> 409
        SUPERUSER_JDBC.update("UPDATE public.shows SET status = 'CANCELLED' WHERE id = ?", show.showId());
        mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(holdJson(show.showId(), List.of(show.seatIds().get(0)))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SHOW_CANCELLED"));

        SUPERUSER_JDBC.update(
                "UPDATE public.shows SET start_at = NOW() - INTERVAL '30 minutes', end_at = NOW() + INTERVAL '90 minutes', cleaning_end_at = NOW() + INTERVAL '110 minutes' WHERE id = ?",
                otherShow.showId()
        );
        mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(holdJson(otherShow.showId(), List.of(otherShow.seatIds().get(0)))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SHOW_ALREADY_STARTED"));
    }

    @Test
    void idempotencyReplayAndConflictAcrossUserShowCancelledAndExpired() throws Exception {
        FixtureBuilder.ShowFixture show1 = fx.createShowWithSeats("idem1_" + tag, new BigDecimal("200.00"), 3);
        FixtureBuilder.ShowFixture show2 = fx.createShowWithSeats("idem2_" + tag, new BigDecimal("200.00"), 2);

        UUID key = UUID.randomUUID();
        MvcResult first = mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", key.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(holdJson(show1.showId(), List.of(show1.seatIds().get(0)))))
                .andExpect(status().isCreated())
                .andReturn();
        String firstBody = first.getResponse().getContentAsString();
        long bookingId = jsonMapper.readTree(firstBody).get("bookingId").asLong();

        // Active replay -> 200 OK identical JSON
        MvcResult replay = mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", key.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(holdJson(show1.showId(), List.of(show1.seatIds().get(0)))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode firstTree = jsonMapper.readTree(firstBody);
        JsonNode replayTree = jsonMapper.readTree(replay.getResponse().getContentAsString());
        assertThat(Instant.parse(replayTree.get("serverTime").asString()))
                .isAfterOrEqualTo(Instant.parse(firstTree.get("serverTime").asString()));
        var firstComparable = ((tools.jackson.databind.node.ObjectNode) firstTree).deepCopy();
        firstComparable.remove("serverTime");
        var replayComparable = ((tools.jackson.databind.node.ObjectNode) replayTree).deepCopy();
        replayComparable.remove("serverTime");
        assertThat(replayComparable).isEqualTo(firstComparable);

        // Reuse by different user -> 409 IDEMPOTENCY_KEY_REUSED
        mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userBToken)
                        .header("Idempotency-Key", key.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(holdJson(show1.showId(), List.of(show1.seatIds().get(1)))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));

        // Reuse by same user on different show -> 409 IDEMPOTENCY_KEY_REUSED
        mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", key.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(holdJson(show2.showId(), List.of(show2.seatIds().get(0)))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));

        // Cancel hold, then retry same key -> 409 HOLD_NO_LONGER_ACTIVE
        mockMvc.perform(put("/api/v1/bookings/" + bookingId + "/cancel-hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", key.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(holdJson(show1.showId(), List.of(show1.seatIds().get(0)))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("HOLD_NO_LONGER_ACTIVE"));
    }

    @Test
    void partialRedisFailureAndFlushedRedisRestartFallback() throws Exception {
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("edge23_" + tag, new BigDecimal("200.00"), 4);

        // Edge 2: seat[1] already held in Redis by external token -> [0, 1, 2] fails 409 and cleans [0]
        String foreignKey1 = RedisKeys.holdSeat(show.showId(), show.seatIds().get(1));
        stringRedisTemplate.opsForValue().set(foreignKey1, "99999:" + UUID.randomUUID(), Duration.ofSeconds(600));

        mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(holdJson(show.showId(), List.of(show.seatIds().get(0), show.seatIds().get(1), show.seatIds().get(2)))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SEAT_UNAVAILABLE"));

        assertThat(stringRedisTemplate.hasKey(RedisKeys.holdSeat(show.showId(), show.seatIds().get(0)))).isFalse();
        assertThat(stringRedisTemplate.opsForValue().get(foreignKey1)).startsWith("99999:");
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.bookings WHERE show_id = ?", Integer.class, show.showId()
        )).isZero();

        // Edge 3: Customer A holds seat[0], then Redis loses keys; Customer B still gets 409 from PG FOR UPDATE
        mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(holdJson(show.showId(), List.of(show.seatIds().get(0)))))
                .andExpect(status().isCreated());

        stringRedisTemplate.delete(RedisKeys.holdSeat(show.showId(), show.seatIds().get(0)));

        mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userBToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(holdJson(show.showId(), List.of(show.seatIds().get(0)))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SEAT_UNAVAILABLE"));

        // Losing PG call must clean up B's temporary Redis key
        assertThat(stringRedisTemplate.hasKey(RedisKeys.holdSeat(show.showId(), show.seatIds().get(0)))).isFalse();
    }

    @Test
    void staleHoldReclaimReleasesAllOldSeatsAndHandlesConcurrentCompetition() throws Exception {
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("stale_" + tag, new BigDecimal("210.00"), 3);

        // Edge 4: User A owns expired multi-seat HOLD on [0, 1]; leave stale Redis key on [1]
        Instant expiredAt = Instant.now().minus(2, ChronoUnit.MINUTES);
        FixtureBuilder.HoldFixture staleHold = fx.createHoldBooking(
                userAId, show, List.of(show.seatIds().get(0), show.seatIds().get(1)),
                BigDecimal.ZERO, null, expiredAt
        );
        String staleRedisSeat1 = RedisKeys.holdSeat(show.showId(), show.seatIds().get(1));
        stringRedisTemplate.opsForValue().set(
                staleRedisSeat1, RedisKeys.holdValue(userAId, staleHold.idempotencyKey()), Duration.ofSeconds(300)
        );

        // User B requests only seat[0] -> must reclaim seat[0], expire stale booking, release seat[1] in PG & Redis
        UUID userBKey = UUID.randomUUID();
        mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userBToken)
                        .header("Idempotency-Key", userBKey.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(holdJson(show.showId(), List.of(show.seatIds().get(0)))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.seats[0].seatId").value(show.seatIds().get(0)));

        assertThat(APP_JDBC.queryForObject(
                "SELECT status FROM public.bookings WHERE id = ?", String.class, staleHold.bookingId()
        )).isEqualTo("EXPIRED");
        assertThat(APP_JDBC.queryForObject(
                "SELECT status FROM public.show_seats WHERE show_id = ? AND seat_id = ?",
                String.class, show.showId(), show.seatIds().get(1)
        )).isEqualTo("AVAILABLE");
        assertThat(stringRedisTemplate.hasKey(staleRedisSeat1)).isFalse();

        // Test #101 counterpart: 2 customers + scheduler race concurrently on an expired HOLD seat
        FixtureBuilder.HoldFixture expiredRaceHold = fx.createHoldBooking(
                userAId, show, List.of(show.seatIds().get(2)),
                BigDecimal.ZERO, null, Instant.now().minus(1, ChronoUnit.MINUTES)
        );
        String emailC = "hold_c_" + tag + "@cinepulse.local";
        String emailD = "hold_d_" + tag + "@cinepulse.local";
        registerCustomer(emailC);
        registerCustomer(emailD);
        String tokenC = loginMobile(emailC, 3);
        String tokenD = loginMobile(emailD, 4);

        CyclicBarrier barrier = new CyclicBarrier(3);
        try (ExecutorService pool = Executors.newFixedThreadPool(3)) {
            Future<Integer> cFuture = pool.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return postHoldStatus(tokenC, UUID.randomUUID(), show.showId(), List.of(show.seatIds().get(2)));
            });
            Future<Integer> dFuture = pool.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return postHoldStatus(tokenD, UUID.randomUUID(), show.showId(), List.of(show.seatIds().get(2)));
            });
            Future<Integer> sweepFuture = pool.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return invokeSchedulerRunOnce();
            });

            int cStatus = cFuture.get(15, TimeUnit.SECONDS);
            int dStatus = dFuture.get(15, TimeUnit.SECONDS);
            sweepFuture.get(15, TimeUnit.SECONDS);

            assertThat(cStatus).isIn(201, 409);
            assertThat(dStatus).isIn(201, 409);
            int createdCount = (cStatus == 201 ? 1 : 0) + (dStatus == 201 ? 1 : 0);
            assertThat(createdCount).isLessThanOrEqualTo(1);
            assertThat(APP_JDBC.queryForObject(
                    "SELECT status FROM public.bookings WHERE id = ?", String.class, expiredRaceHold.bookingId()
            )).isEqualTo("EXPIRED");
        }
    }

    @Test
    void cancelHoldMatrixAndConcurrentSweeperRace() throws Exception {
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("canc_" + tag, new BigDecimal("190.00"), 25);

        // Active hold cancel + non-owner 403 + repeat 409
        MvcResult createRes = mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(holdJson(show.showId(), List.of(show.seatIds().get(0), show.seatIds().get(1)))))
                .andExpect(status().isCreated())
                .andReturn();
        long bookingId = jsonMapper.readTree(createRes.getResponse().getContentAsString()).get("bookingId").asLong();

        mockMvc.perform(put("/api/v1/bookings/" + bookingId + "/cancel-hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userBToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("BOOKING_FORBIDDEN"));

        mockMvc.perform(put("/api/v1/bookings/" + bookingId + "/cancel-hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingId").value(bookingId))
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        assertThat(APP_JDBC.queryForObject(
                "SELECT status FROM public.show_seats WHERE show_id = ? AND seat_id = ?",
                String.class, show.showId(), show.seatIds().get(0)
        )).isEqualTo("AVAILABLE");
        assertThat(stringRedisTemplate.hasKey(RedisKeys.holdSeat(show.showId(), show.seatIds().get(0)))).isFalse();

        // Repeat cancel -> 409
        mockMvc.perform(put("/api/v1/bookings/" + bookingId + "/cancel-hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_NOT_IN_HOLD"));

        // Expired-but-unswept HOLD owner cancel -> allowed cleanly
        FixtureBuilder.HoldFixture expiredUnswept = fx.createHoldBooking(
                userAId, show, List.of(show.seatIds().get(2)),
                BigDecimal.ZERO, null, Instant.now().minus(30, ChronoUnit.SECONDS)
        );
        mockMvc.perform(put("/api/v1/bookings/" + expiredUnswept.bookingId() + "/cancel-hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        // Test #100 counterpart: 20 expired holds swept concurrently by 2 scheduler threads + 1 cancel-hold
        List<Long> raceBookingIds = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            FixtureBuilder.HoldFixture h = fx.createHoldBooking(
                    userAId, show, List.of(show.seatIds().get(3 + i)),
                    BigDecimal.ZERO, null, Instant.now().minus(2, ChronoUnit.MINUTES)
            );
            raceBookingIds.add(h.bookingId());
        }
        Long contestedId = raceBookingIds.get(0);

        CyclicBarrier barrier = new CyclicBarrier(3);
        try (ExecutorService pool = Executors.newFixedThreadPool(3)) {
            Future<Integer> s1 = pool.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return invokeSchedulerRunOnce();
            });
            Future<Integer> s2 = pool.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return invokeSchedulerRunOnce();
            });
            Future<Integer> cancelF = pool.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return mockMvc.perform(put("/api/v1/bookings/" + contestedId + "/cancel-hold")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                        .andReturn().getResponse().getStatus();
            });

            s1.get(15, TimeUnit.SECONDS);
            s2.get(15, TimeUnit.SECONDS);
            int cancelStatus = cancelF.get(15, TimeUnit.SECONDS);
            assertThat(cancelStatus).isIn(200, 409);

            for (Long bId : raceBookingIds) {
                Integer transitionCount = APP_JDBC.queryForObject(
                        "SELECT COUNT(*) FROM public.booking_status_history WHERE booking_id = ? AND old_status = 'HOLD'",
                        Integer.class, bId
                );
                assertThat(transitionCount).isEqualTo(1);
            }
        }
    }

    @Test
    void schedulerBatchSweeps150ExpiredHoldsAndNullSeatOrphans() throws Exception {
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("sweep150_" + tag, new BigDecimal("160.00"), 150);

        List<String> redisKeys = new ArrayList<>();
        for (int i = 0; i < 149; i++) {
            FixtureBuilder.HoldFixture h = fx.createHoldBooking(
                    userAId, show, List.of(show.seatIds().get(i)),
                    BigDecimal.ZERO, null, Instant.now().minus(5, ChronoUnit.MINUTES)
            );
            String k = RedisKeys.holdSeat(show.showId(), show.seatIds().get(i));
            stringRedisTemplate.opsForValue().set(k, RedisKeys.holdValue(userAId, h.idempotencyKey()), Duration.ofSeconds(300));
            redisKeys.add(k);
        }

        // 150th expired booking has zero seats (null show_id / seat_id from fn_release_expired_holds -> #103)
        Long orphanId = APP_JDBC.queryForObject(
                """
                INSERT INTO public.bookings (booking_reference, user_id, show_id, ticket_subtotal, convenience_fee, discount_amount, total_price, status, idempotency_key, hold_expires_at)
                VALUES (?, ?, ?, 0.00, 0.00, 0.00, 0.00, 'HOLD', ?, ?) RETURNING id
                """,
                Long.class,
                "CP-ORPH-" + tag.toUpperCase().substring(0, 6),
                userAId,
                show.showId(),
                UUID.randomUUID(),
                Timestamp.from(Instant.now().minus(5, ChronoUnit.MINUTES))
        );

        int swept = invokeSchedulerRunOnce();
        assertThat(swept).isGreaterThanOrEqualTo(150);

        assertThat(APP_JDBC.queryForObject(
                "SELECT status FROM public.bookings WHERE id = ?", String.class, orphanId
        )).isEqualTo("EXPIRED");
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.show_seats WHERE show_id = ? AND status = 'AVAILABLE'",
                Integer.class, show.showId()
        )).isEqualTo(150);
        for (String k : redisKeys) {
            assertThat(stringRedisTemplate.hasKey(k)).isFalse();
        }
    }

    @Test
    void twentyThreadConcurrencyWithRedisUpAndFlushedMidTestAndSimultaneousSameKey() throws Exception {
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("conc_" + tag, new BigDecimal("220.00"), 3);

        List<String> tokens = new ArrayList<>(20);
        for (int i = 0; i < 20; i++) {
            String em = "conc_" + i + "_" + tag + "@cinepulse.local";
            registerCustomer(em);
            tokens.add(loginMobile(em, 10 + i));
        }

        // Mode 1: 20 threads race on seat[0] with Redis UP -> 1 x 201, 19 x 409
        run20ThreadRaceAndAssertSingleWinner(show.showId(), show.seatIds().get(0), tokens, false);

        // Mode 2: 20 threads race on seat[1] while Redis keys are actively flushed mid-flight -> PG FOR UPDATE protects seat!
        run20ThreadRaceAndAssertSingleWinner(show.showId(), show.seatIds().get(1), tokens, true);

        // Simultaneous identical Idempotency-Key race on seat[2] with Redis key deleted concurrently -> zero 23505 / 500
        UUID sharedKey = UUID.randomUUID();
        String raceSeatKey = RedisKeys.holdSeat(show.showId(), show.seatIds().get(2));
        CyclicBarrier dupBarrier = new CyclicBarrier(2);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<Integer> f1 = pool.submit(() -> {
                dupBarrier.await(10, TimeUnit.SECONDS);
                return postHoldStatus(userAToken, sharedKey, show.showId(), List.of(show.seatIds().get(2)));
            });
            Future<Integer> f2 = pool.submit(() -> {
                dupBarrier.await(10, TimeUnit.SECONDS);
                stringRedisTemplate.delete(raceSeatKey);
                return postHoldStatus(userAToken, sharedKey, show.showId(), List.of(show.seatIds().get(2)));
            });
            int s1 = f1.get(15, TimeUnit.SECONDS);
            int s2 = f2.get(15, TimeUnit.SECONDS);
            assertThat(List.of(s1, s2)).allSatisfy(code -> assertThat(code).isIn(200, 201, 409));
            assertThat(Math.max(s1, s2)).isLessThan(500);
            assertThat(APP_JDBC.queryForObject(
                    "SELECT COUNT(*) FROM public.bookings WHERE idempotency_key = ?", Integer.class, sharedKey
            )).isEqualTo(1);
        }
    }

    @Test
    void holdRateLimitReturns429WithRetryAfterOn21stCall() throws Exception {
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("rl_" + tag, new BigDecimal("180.00"), 1);
        // Occupy seat once, then send 19 more conflicting hold requests (20 total within 1m) -> 21st hits 429
        mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(holdJson(show.showId(), List.of(show.seatIds().get(0)))))
                .andExpect(status().isCreated());

        for (int i = 2; i <= 20; i++) {
            int st = postHoldStatus(userAToken, UUID.randomUUID(), show.showId(), List.of(show.seatIds().get(0)));
            assertThat(st).isEqualTo(409);
        }

        mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(holdJson(show.showId(), List.of(show.seatIds().get(0)))))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));
    }

    private void run20ThreadRaceAndAssertSingleWinner(
            long showId,
            long seatId,
            List<String> tokens,
            boolean flushMidFlight
    ) throws Exception {
        CyclicBarrier barrier = new CyclicBarrier(flushMidFlight ? 21 : 20);
        String redisKey = RedisKeys.holdSeat(showId, seatId);
        try (ExecutorService pool = Executors.newFixedThreadPool(flushMidFlight ? 21 : 20)) {
            List<Callable<Integer>> tasks = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                final String bearer = tokens.get(i);
                tasks.add(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    return postHoldStatus(bearer, UUID.randomUUID(), showId, List.of(seatId));
                });
            }
            Future<?> flusher = null;
            if (flushMidFlight) {
                flusher = pool.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    for (int k = 0; k < 25; k++) {
                        stringRedisTemplate.delete(redisKey);
                        Thread.sleep(5);
                    }
                    return null;
                });
            }
            List<Future<Integer>> futures = new ArrayList<>();
            for (Callable<Integer> task : tasks) {
                futures.add(pool.submit(task));
            }
            int created = 0;
            int conflict = 0;
            for (Future<Integer> f : futures) {
                int code = f.get(20, TimeUnit.SECONDS);
                if (code == 201) {
                    created++;
                } else if (code == 409) {
                    conflict++;
                } else {
                    throw new AssertionError("Unexpected HTTP status during 20-thread concurrency race: " + code);
                }
            }
            if (flusher != null) {
                flusher.get(15, TimeUnit.SECONDS);
            }
            assertThat(created).isEqualTo(1);
            assertThat(conflict).isEqualTo(19);
            assertThat(APP_JDBC.queryForObject(
                    "SELECT COUNT(*) FROM public.booking_seats WHERE show_id = ? AND seat_id = ?",
                    Integer.class, showId, seatId
            )).isEqualTo(1);
        }
    }

    private int postHoldStatus(String bearerToken, UUID idemKey, long showId, List<Long> seatIds) throws Exception {
        return mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bearerToken)
                        .header("Idempotency-Key", idemKey.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(holdJson(showId, seatIds)))
                .andReturn()
                .getResponse()
                .getStatus();
    }

    private String holdJson(long showId, List<Long> seatIds) {
        return "{\"showId\":" + showId + ",\"seatIds\":" + jsonMapper.writeValueAsString(seatIds) + "}";
    }

    private int invokeSchedulerRunOnce() throws Exception {
        Method runOnce = HoldExpiryScheduler.class.getDeclaredMethod("runOnce");
        runOnce.setAccessible(true);
        return (int) runOnce.invoke(holdExpiryScheduler);
    }

    private long registerCustomer(String email) {
        String hash = new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, 12).encode("Password123");
        return APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, NULL)",
                Long.class,
                "Booking User",
                email,
                hash
        );
    }

    private String loginMobile(String email, int ipOctet) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/mobile/auth/login")
                        .with(req -> {
                            req.setRemoteAddr("10.2.0." + ipOctet);
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return jsonMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asString();
    }
}
