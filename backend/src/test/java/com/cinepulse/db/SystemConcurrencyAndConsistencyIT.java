package com.cinepulse.db;

import com.cinepulse.auth.JwtService;
import com.cinepulse.booking.HoldExpiryScheduler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * Prompt #23 Step 4 — System Concurrency & Consistency Suite:
 * 1) 200 concurrent hold attempts from 50 users over 20 seats across 2 shows (HTTP level).
 * 2) 50 concurrent payments/cancellations/expiry sweeps interleaved with post-run integrity audit.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SystemConcurrencyAndConsistencyIT extends AbstractSpringFoundationIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private HoldExpiryScheduler holdExpiryScheduler;

    @Test
    void twoHundredConcurrentHoldsFromFiftyUsersOverTwentySeatsAcrossTwoShowsReconcileExactly() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        FixtureBuilder.ShowFixture show1 = fx.createShowWithSeats("conc1", new BigDecimal("200.00"), 10);
        FixtureBuilder.ShowFixture show2 = fx.createShowWithSeats("conc2", new BigDecimal("220.00"), 10);

        List<String> tokens = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            Long uid = fx.createCustomer("c50-" + i);
            tokens.add(jwtService.issueAccessToken(uid, "USER", 1L));
        }

        int totalAttempts = 200;
        ExecutorService pool = Executors.newFixedThreadPool(totalAttempts);
        CountDownLatch ready = new CountDownLatch(totalAttempts);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger winners = new AtomicInteger(0);
        AtomicInteger conflicts = new AtomicInteger(0);
        AtomicInteger unexpected = new AtomicInteger(0);

        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < totalAttempts; i++) {
            final int idx = i;
            futures.add(pool.submit(() -> {
                FixtureBuilder.ShowFixture targetShow = (idx % 2 == 0) ? show1 : show2;
                Long seatId = targetShow.seatIds().get((idx / 2) % 10);
                String token = tokens.get(idx % 50);
                String body = jsonMapper.writeValueAsString(Map.of(
                        "showId", targetShow.showId(),
                        "seatIds", List.of(seatId)
                ));
                ready.countDown();
                start.await(15, TimeUnit.SECONDS);

                MvcResult res = mockMvc.perform(post("/api/v1/bookings/hold")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .header("Idempotency-Key", UUID.randomUUID().toString())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                        .andReturn();
                int st = res.getResponse().getStatus();
                if (st == 201) {
                    winners.incrementAndGet();
                } else if (st == 409) {
                    conflicts.incrementAndGet();
                } else {
                    unexpected.incrementAndGet();
                }
                return null;
            }));
        }

        assertThat(ready.await(20, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        for (Future<?> f : futures) {
            f.get(60, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertThat(unexpected.get()).isZero();
        assertThat(winners.get()).isEqualTo(20);
        assertThat(conflicts.get()).isEqualTo(180);

        // Verify every seat has exact 1 HOLD booking and zero double-bookings
        Integer heldCount = APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM show_seats WHERE show_id IN (?, ?) AND status = 'HOLD'",
                Integer.class,
                show1.showId(), show2.showId()
        );
        assertThat(heldCount).isEqualTo(20);

        Integer distinctSeatsInBookingSeats = APP_JDBC.queryForObject(
                """
                SELECT COUNT(DISTINCT (bs.show_id, bs.seat_id))
                FROM booking_seats bs
                JOIN bookings b ON b.id = bs.booking_id
                WHERE bs.show_id IN (?, ?) AND b.status = 'HOLD'
                """,
                Integer.class,
                show1.showId(), show2.showId()
        );
        assertThat(distinctSeatsInBookingSeats).isEqualTo(20);
    }

    @Test
    void fiftyConcurrentPaymentsCancellationsAndSweepsMaintainZeroIntegrityViolations() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("mix50", new BigDecimal("150.00"), 25);

        record HeldBooking(long bookingId, String token) {}
        List<HeldBooking> held = Collections.synchronizedList(new ArrayList<>());

        for (int i = 0; i < 25; i++) {
            Long uid = fx.createCustomer("m25-" + i);
            String token = jwtService.issueAccessToken(uid, "USER", 1L);
            MvcResult res = mockMvc.perform(post("/api/v1/bookings/hold")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(jsonMapper.writeValueAsString(Map.of(
                                    "showId", show.showId(),
                                    "seatIds", List.of(show.seatIds().get(i))
                            ))))
                    .andReturn();
            assertThat(res.getResponse().getStatus()).isEqualTo(201);
            long bookingId = jsonMapper.readTree(res.getResponse().getContentAsString()).get("bookingId").asLong();
            held.add(new HeldBooking(bookingId, token));
        }

        // Launch 50 concurrent operations: 25 payments + 20 cancel-holds + 5 expiry sweeps
        ExecutorService pool = Executors.newFixedThreadPool(16);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < 25; i++) {
            HeldBooking hb = held.get(i);
            futures.add(pool.submit(() -> {
                start.await(15, TimeUnit.SECONDS);
                mockMvc.perform(post("/api/v1/payments/simulate")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + hb.token())
                                .header("Idempotency-Key", UUID.randomUUID().toString())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(jsonMapper.writeValueAsString(Map.of(
                                        "bookingId", hb.bookingId(),
                                        "paymentMethod", "UPI",
                                        "simulateOutcome", "SUCCESS"
                                ))))
                        .andReturn();
                return null;
            }));
        }
        for (int i = 0; i < 20; i++) {
            HeldBooking hb = held.get(i);
            futures.add(pool.submit(() -> {
                start.await(15, TimeUnit.SECONDS);
                mockMvc.perform(put("/api/v1/bookings/{id}/cancel-hold", hb.bookingId())
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + hb.token()))
                        .andReturn();
                return null;
            }));
        }
        for (int i = 0; i < 5; i++) {
            futures.add(pool.submit(() -> {
                start.await(15, TimeUnit.SECONDS);
                holdExpiryScheduler.sweep();
                return null;
            }));
        }

        start.countDown();
        for (Future<?> f : futures) {
            f.get(60, TimeUnit.SECONDS);
        }
        pool.shutdown();

        // Integrity audit queries:
        // 1. Zero BOOKED seats without CONFIRMED booking
        Integer orphanBooked = APP_JDBC.queryForObject(
                """
                SELECT COUNT(*) FROM show_seats ss
                WHERE ss.show_id = ? AND ss.status = 'BOOKED'
                  AND NOT EXISTS (
                    SELECT 1 FROM booking_seats bs
                    JOIN bookings b ON b.id = bs.booking_id
                    WHERE bs.show_id = ss.show_id AND bs.seat_id = ss.seat_id AND b.status = 'CONFIRMED'
                  )
                """,
                Integer.class,
                show.showId()
        );
        assertThat(orphanBooked).isZero();

        // 2. Every CONFIRMED booking has exactly one SUCCESS payment and one ACTIVE ticket
        Integer mismatchedConfirmed = APP_JDBC.queryForObject(
                """
                SELECT COUNT(*) FROM bookings b
                WHERE b.show_id = ? AND b.status = 'CONFIRMED'
                  AND (
                    (SELECT COUNT(*) FROM payments p WHERE p.booking_id = b.id AND p.payment_status = 'SUCCESS') <> 1
                    OR (SELECT COUNT(*) FROM tickets t WHERE t.booking_id = b.id AND t.status = 'ACTIVE') <> 1
                  )
                """,
                Integer.class,
                show.showId()
        );
        assertThat(mismatchedConfirmed).isZero();

        // 3. Coupon ledger parity across DB
        Integer couponDrift = APP_JDBC.queryForObject(
                """
                SELECT COUNT(*) FROM coupons c
                WHERE c.used_count <> (SELECT COUNT(*) FROM coupon_usage cu WHERE cu.coupon_id = c.id)
                """,
                Integer.class
        );
        assertThat(couponDrift).isZero();
    }
}
