package com.cinepulse.db;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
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

import static com.cinepulse.db.SqlAssertions.assertThrowsSqlState;
import static com.cinepulse.db.SqlAssertions.assertThrowsSqlStateContaining;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class Section88IntegrityIT extends AbstractPostgresIT {

    @Test
    @DisplayName("Test #110: Booking lifecycle matrix enforces legal transitions, hold_expires_at immutability, and terminal states")
    void test110_bookingLifecycleFullMatrix() {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long userId = fx.createCustomer("110");
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("110", new BigDecimal("200.00"), 4);

        // Non-HOLD INSERT rejected
        assertThatThrownBy(() -> APP_JDBC.update(
                """
                INSERT INTO bookings (booking_reference, user_id, show_id, ticket_subtotal, convenience_fee, discount_amount, total_price, status, idempotency_key, confirmed_at)
                VALUES (?, ?, ?, 200.00, 20.00, 0.00, 220.00, 'CONFIRMED', ?, NOW())
                """,
                "CP-110-BAD", userId, show.showId(), UUID.randomUUID()
        )).isInstanceOf(DataAccessException.class);

        // HOLD -> EXPIRED, HOLD -> FAILED, HOLD -> CANCELLED are legal (global lock order: bookings -> show_seats)
        FixtureBuilder.HoldFixture hExpired = fx.createHoldBooking(userId, show, List.of(show.seatIds().get(0)),
                BigDecimal.ZERO, null, Instant.now().plus(10, ChronoUnit.MINUTES));
        APP_TX.executeWithoutResult(s -> {
            APP_JDBC.update("UPDATE bookings SET status = 'EXPIRED' WHERE id = ?", hExpired.bookingId());
            APP_JDBC.update("UPDATE show_seats SET status = 'AVAILABLE', held_by_user_id = NULL, hold_expires_at = NULL WHERE show_id = ? AND seat_id = ?",
                    show.showId(), show.seatIds().get(0));
        });

        // Terminal EXPIRED -> CONFIRMED or EXPIRED -> HOLD rejected
        assertThatThrownBy(() -> APP_JDBC.update(
                "UPDATE bookings SET status = 'CONFIRMED', confirmed_at = NOW() WHERE id = ?", hExpired.bookingId()
        )).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> APP_JDBC.update(
                "UPDATE bookings SET status = 'HOLD' WHERE id = ?", hExpired.bookingId()
        )).isInstanceOf(DataAccessException.class);

        // HOLD -> FAILED
        FixtureBuilder.HoldFixture hFailed = fx.createHoldBooking(userId, show, List.of(show.seatIds().get(1)),
                BigDecimal.ZERO, null, Instant.now().plus(10, ChronoUnit.MINUTES));
        APP_TX.executeWithoutResult(s -> {
            APP_JDBC.update("UPDATE bookings SET status = 'FAILED' WHERE id = ?", hFailed.bookingId());
            APP_JDBC.update("UPDATE show_seats SET status = 'AVAILABLE', held_by_user_id = NULL, hold_expires_at = NULL WHERE show_id = ? AND seat_id = ?",
                    show.showId(), show.seatIds().get(1));
        });
        assertThatThrownBy(() -> APP_JDBC.update(
                "UPDATE bookings SET status = 'HOLD' WHERE id = ?", hFailed.bookingId()
        )).isInstanceOf(DataAccessException.class);

        // HOLD -> CANCELLED, and changing hold_expires_at on HOLD rejected
        FixtureBuilder.HoldFixture hCancelled = fx.createHoldBooking(userId, show, List.of(show.seatIds().get(2)),
                BigDecimal.ZERO, null, Instant.now().plus(10, ChronoUnit.MINUTES));
        assertThatThrownBy(() -> APP_JDBC.update(
                "UPDATE bookings SET hold_expires_at = NOW() + INTERVAL '20 minutes' WHERE id = ?", hCancelled.bookingId()
        )).isInstanceOf(DataAccessException.class);

        APP_TX.executeWithoutResult(s -> {
            APP_JDBC.update("UPDATE bookings SET status = 'CANCELLED', cancelled_at = NOW() WHERE id = ?", hCancelled.bookingId());
            APP_JDBC.update("UPDATE show_seats SET status = 'AVAILABLE', held_by_user_id = NULL, hold_expires_at = NULL WHERE show_id = ? AND seat_id = ?",
                    show.showId(), show.seatIds().get(2));
        });
        assertThatThrownBy(() -> APP_JDBC.update(
                "UPDATE bookings SET status = 'CONFIRMED', confirmed_at = NOW() WHERE id = ?", hCancelled.bookingId()
        )).isInstanceOf(DataAccessException.class);

        // CONFIRMED -> CANCELLED is legal; CONFIRMED -> HOLD is illegal
        FixtureBuilder.HoldFixture hConf = fx.createHoldBooking(userId, show, List.of(show.seatIds().get(3)),
                BigDecimal.ZERO, null, Instant.now().plus(10, ChronoUnit.MINUTES));
        FixtureBuilder.ConfirmedFixture confirmed = fx.settleBookingSuccess(userId, show, hConf, List.of(show.seatIds().get(3)));
        assertThatThrownBy(() -> APP_JDBC.update(
                "UPDATE bookings SET status = 'HOLD' WHERE id = ?", confirmed.bookingId()
        )).isInstanceOf(DataAccessException.class);
    }

    @Test
    @DisplayName("Test #111: HOLD -> CONFIRMED requires a settled SUCCESS payment with matching amount")
    void test111_bookingConfirmationRequiresSuccessPayment() {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long userId = fx.createCustomer("111");
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("111", new BigDecimal("250.00"), 3);

        // 1. No payment
        FixtureBuilder.HoldFixture hNoPay = fx.createHoldBooking(userId, show, List.of(show.seatIds().get(0)),
                BigDecimal.ZERO, null, Instant.now().plus(10, ChronoUnit.MINUTES));
        assertThatThrownBy(() -> APP_TX.executeWithoutResult(s -> {
            APP_JDBC.update("UPDATE bookings SET status = 'CONFIRMED', confirmed_at = NOW() WHERE id = ?", hNoPay.bookingId());
            APP_JDBC.update("UPDATE show_seats SET status = 'BOOKED', held_by_user_id = NULL, hold_expires_at = NULL WHERE show_id = ? AND seat_id = ?",
                    show.showId(), show.seatIds().get(0));
        })).isInstanceOf(DataAccessException.class);

        // 2. PENDING payment
        FixtureBuilder.HoldFixture hPend = fx.createHoldBooking(userId, show, List.of(show.seatIds().get(1)),
                BigDecimal.ZERO, null, Instant.now().plus(10, ChronoUnit.MINUTES));
        Long payId = APP_JDBC.queryForObject(
                "INSERT INTO payments (booking_id, idempotency_key, payment_mode, provider_code, amount, payment_method, payment_status, transaction_ref, paid_at) VALUES (?, ?, 'MOCK', 'MOCK_GATEWAY', ?, 'UPI', 'PENDING', ?, NULL) RETURNING id",
                Long.class, hPend.bookingId(), UUID.randomUUID(), hPend.totalPrice(), "P111-" + UUID.randomUUID()
        );
        assertThatThrownBy(() -> APP_TX.executeWithoutResult(s -> {
            APP_JDBC.update("UPDATE bookings SET status = 'CONFIRMED', confirmed_at = NOW() WHERE id = ?", hPend.bookingId());
            APP_JDBC.update("UPDATE show_seats SET status = 'BOOKED', held_by_user_id = NULL, hold_expires_at = NULL WHERE show_id = ? AND seat_id = ?",
                    show.showId(), show.seatIds().get(1));
        })).isInstanceOf(DataAccessException.class);

        // 3. FAILED payment
        APP_JDBC.update("UPDATE payments SET payment_status = 'FAILED' WHERE id = ?", payId);
        assertThatThrownBy(() -> APP_TX.executeWithoutResult(s -> {
            APP_JDBC.update("UPDATE bookings SET status = 'CONFIRMED', confirmed_at = NOW() WHERE id = ?", hPend.bookingId());
            APP_JDBC.update("UPDATE show_seats SET status = 'BOOKED', held_by_user_id = NULL, hold_expires_at = NULL WHERE show_id = ? AND seat_id = ?",
                    show.showId(), show.seatIds().get(1));
        })).isInstanceOf(DataAccessException.class);

        // 4. Valid SUCCESS payment -> accepted
        FixtureBuilder.HoldFixture hOk = fx.createHoldBooking(userId, show, List.of(show.seatIds().get(2)),
                BigDecimal.ZERO, null, Instant.now().plus(10, ChronoUnit.MINUTES));
        FixtureBuilder.ConfirmedFixture ok = fx.settleBookingSuccess(userId, show, hOk, List.of(show.seatIds().get(2)));
        assertThat(APP_JDBC.queryForObject("SELECT status FROM bookings WHERE id = ?", String.class, ok.bookingId()))
                .isEqualTo("CONFIRMED");
    }

    @Test
    @DisplayName("Test #112 (C2 + C3): Same-update financial mutation on HOLD->CONFIRMED/CANCELLED/FAILED/EXPIRED rejected by financial guard")
    void test112_sameUpdateFinancialImmutabilityGuard() {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long userId = fx.createCustomer("112");
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("112", new BigDecimal("200.00"), 4);
        Long couponId = fx.createCoupon("C112", "FLAT", new BigDecimal("20.00"), 10);

        // Booking with a valid settled SUCCESS payment matching total_price (220.00)
        FixtureBuilder.HoldFixture holdConf = fx.createHoldBooking(userId, show, List.of(show.seatIds().get(0)),
                BigDecimal.ZERO, null, Instant.now().plus(10, ChronoUnit.MINUTES));
        Long payId = APP_JDBC.queryForObject(
                "INSERT INTO payments (booking_id, idempotency_key, payment_mode, provider_code, amount, payment_method, payment_status, transaction_ref, paid_at) VALUES (?, ?, 'MOCK', 'MOCK_GATEWAY', ?, 'UPI', 'PENDING', ?, NULL) RETURNING id",
                Long.class, holdConf.bookingId(), UUID.randomUUID(), holdConf.totalPrice(), "P112-" + UUID.randomUUID()
        );
        APP_JDBC.update("UPDATE payments SET payment_status = 'SUCCESS', paid_at = NOW() WHERE id = ?", payId);

        // Financial-only update while remaining HOLD stays legal (e.g. applying coupon pre-confirmation)
        FixtureBuilder.HoldFixture holdOnly = fx.createHoldBooking(userId, show, List.of(show.seatIds().get(1)),
                BigDecimal.ZERO, null, Instant.now().plus(10, ChronoUnit.MINUTES));
        APP_JDBC.update(
                "UPDATE bookings SET coupon_id = ?, discount_amount = 20.00, total_price = 200.00 WHERE id = ? AND status = 'HOLD'",
                couponId, holdOnly.bookingId()
        );

        // Same-update total_price tamper on HOLD -> CONFIRMED MUST be rejected by financial guard (not payment guard!)
        assertThatThrownBy(() -> APP_JDBC.update(
                "UPDATE bookings SET status = 'CONFIRMED', confirmed_at = NOW(), discount_amount = 219.00, total_price = 1.00 WHERE id = ?",
                holdConf.bookingId()
        )).isInstanceOf(DataAccessException.class)
          .satisfies(ex -> {
              assertThat(ex.getMessage()).contains("Immutability violation");
              assertThat(ex.getMessage()).doesNotContain("Payment-before-confirmation");
          });

        // Same-update tampering of ticket_subtotal, convenience_fee, discount_amount, and coupon_id on HOLD -> CONFIRMED
        assertThatThrownBy(() -> APP_JDBC.update(
                "UPDATE bookings SET status = 'CONFIRMED', confirmed_at = NOW(), coupon_id = ? WHERE id = ?",
                couponId, holdConf.bookingId()
        )).isInstanceOf(DataAccessException.class)
          .hasMessageContaining("Immutability violation");

        assertThatThrownBy(() -> APP_JDBC.update(
                "UPDATE bookings SET status = 'CONFIRMED', confirmed_at = NOW(), ticket_subtotal = 100.00, convenience_fee = 10.00, total_price = 110.00 WHERE id = ?",
                holdConf.bookingId()
        )).isInstanceOf(DataAccessException.class)
          .hasMessageContaining("Immutability violation");

        // Same-update financial mutation rejected on HOLD -> CANCELLED, FAILED, EXPIRED
        for (String targetStatus : List.of("CANCELLED", "FAILED", "EXPIRED")) {
            String sql = "CANCELLED".equals(targetStatus)
                    ? "UPDATE bookings SET status = 'CANCELLED', cancelled_at = NOW(), discount_amount = 10.00, total_price = 190.00 WHERE id = ?"
                    : "UPDATE bookings SET status = '" + targetStatus + "', discount_amount = 10.00, total_price = 190.00 WHERE id = ?";
            assertThatThrownBy(() -> APP_TX.executeWithoutResult(s -> {
                APP_JDBC.update(sql, holdOnly.bookingId());
                APP_JDBC.update("UPDATE show_seats SET status = 'AVAILABLE', held_by_user_id = NULL, hold_expires_at = NULL WHERE show_id = ? AND seat_id = ?",
                        show.showId(), show.seatIds().get(1));
            })).as("same-update tamper on HOLD -> %s", targetStatus)
              .isInstanceOf(DataAccessException.class)
              .hasMessageContaining("Immutability violation");
        }
    }

    @Test
    @DisplayName("Test #113: Seat lifecycle & deferred ownership/BOOKED coupling reject invalid jumps and mismatches at COMMIT")
    void test113_seatLifecycleAndDeferredCoupling() {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long userA = fx.createCustomer("113a");
        Long userB = fx.createCustomer("113b");
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("113", new BigDecimal("200.00"), 4);

        // 1. Direct AVAILABLE -> BOOKED illegal
        assertThatThrownBy(() -> APP_JDBC.update(
                "UPDATE show_seats SET status = 'BOOKED' WHERE show_id = ? AND seat_id = ?",
                show.showId(), show.seatIds().get(0)
        )).isInstanceOf(DataAccessException.class);

        // 2. HOLD seat whose held_by_user_id differs from booking owner fails at COMMIT (SQLSTATE P0001)
        assertThrowsSqlStateContaining("P0001", "Seat coupling violation", () -> APP_TX.executeWithoutResult(s -> {
            Timestamp exp = Timestamp.from(Instant.now().plus(10, ChronoUnit.MINUTES));
            APP_JDBC.update("UPDATE show_seats SET status = 'HOLD', held_by_user_id = ?, hold_expires_at = ? WHERE show_id = ? AND seat_id = ?",
                    userB, exp, show.showId(), show.seatIds().get(0));
            Long bkId = APP_JDBC.queryForObject(
                    "INSERT INTO bookings (booking_reference, user_id, show_id, ticket_subtotal, convenience_fee, discount_amount, total_price, status, idempotency_key, hold_expires_at) VALUES (?, ?, ?, 200.00, 20.00, 0.00, 220.00, 'HOLD', ?, ?) RETURNING id",
                    Long.class, "CP-113-MIS", userA, show.showId(), UUID.randomUUID(), exp
            );
            APP_JDBC.update("INSERT INTO booking_seats (booking_id, show_id, seat_id, seat_price, seat_number_snapshot, seat_category_snapshot) VALUES (?, ?, ?, 200.00, 'A1', 'NORMAL')",
                    bkId, show.showId(), show.seatIds().get(0));
        }));

        // 3. CONFIRMED booking leaving seat in HOLD fails at COMMIT (SQLSTATE P0001)
        FixtureBuilder.HoldFixture hold1 = fx.createHoldBooking(userA, show, List.of(show.seatIds().get(1)),
                BigDecimal.ZERO, null, Instant.now().plus(10, ChronoUnit.MINUTES));
        assertThrowsSqlStateContaining("P0001", "Seat coupling violation", () -> APP_TX.executeWithoutResult(s -> {
            APP_JDBC.queryForObject("SELECT status FROM bookings WHERE id = ? FOR UPDATE", String.class, hold1.bookingId());
            Long payId = APP_JDBC.queryForObject(
                    "INSERT INTO payments (booking_id, idempotency_key, payment_mode, provider_code, amount, payment_method, payment_status, transaction_ref, paid_at) VALUES (?, ?, 'MOCK', 'MOCK_GATEWAY', ?, 'UPI', 'PENDING', ?, NULL) RETURNING id",
                    Long.class, hold1.bookingId(), UUID.randomUUID(), hold1.totalPrice(), "P113-" + UUID.randomUUID()
            );
            APP_JDBC.update("UPDATE payments SET payment_status = 'SUCCESS', paid_at = NOW() WHERE id = ?", payId);
            APP_JDBC.update("UPDATE bookings SET status = 'CONFIRMED', confirmed_at = NOW() WHERE id = ?", hold1.bookingId());
        }));

        // 4. Two active HOLD bookings linked to the same HOLD seat fails at COMMIT (SQLSTATE P0001)
        fx.createHoldBooking(userA, show, List.of(show.seatIds().get(2)),
                BigDecimal.ZERO, null, Instant.now().plus(10, ChronoUnit.MINUTES));
        assertThrowsSqlStateContaining("P0001", "Seat coupling violation", () -> APP_TX.executeWithoutResult(s -> {
            Long bk2 = APP_JDBC.queryForObject(
                    "INSERT INTO bookings (booking_reference, user_id, show_id, ticket_subtotal, convenience_fee, discount_amount, total_price, status, idempotency_key, hold_expires_at) VALUES (?, ?, ?, 200.00, 20.00, 0.00, 220.00, 'HOLD', ?, ?) RETURNING id",
                    Long.class, "CP-113-DUP", userA, show.showId(), UUID.randomUUID(), Timestamp.from(Instant.now().plus(10, ChronoUnit.MINUTES))
            );
            APP_JDBC.update("INSERT INTO booking_seats (booking_id, show_id, seat_id, seat_price, seat_number_snapshot, seat_category_snapshot) VALUES (?, ?, ?, 200.00, 'A3', 'NORMAL')",
                    bk2, show.showId(), show.seatIds().get(2));
        }));
    }

    @Test
    @DisplayName("Test #114: Multi-thread load mixing holds, confirmations, and expiries preserves 1:1 seat-booking invariants")
    void test114_multiThreadMixedSeatLifecycleNoDeadlockNoCorruption() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("114", new BigDecimal("200.00"), 4);

        // Pre-seed 2 expired holds on seats 0 and 1
        Long expUser = fx.createCustomer("114exp");
        fx.createHoldBooking(expUser, show, List.of(show.seatIds().get(0)), BigDecimal.ZERO, null, Instant.now().minus(1, ChronoUnit.MINUTES));
        fx.createHoldBooking(expUser, show, List.of(show.seatIds().get(1)), BigDecimal.ZERO, null, Instant.now().minus(1, ChronoUnit.MINUTES));

        int workerCount = 6;
        CyclicBarrier barrier = new CyclicBarrier(workerCount);
        try (ExecutorService pool = Executors.newFixedThreadPool(workerCount)) {
            List<Future<?>> futures = new ArrayList<>();
            // 2 sweeper threads
            for (int s = 0; s < 2; s++) {
                futures.add(pool.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    APP_JDBC.queryForList("SELECT * FROM fn_release_expired_holds(50)");
                    return null;
                }));
            }
            // 4 hold-and-confirm threads targeting seats 2 and 3
            for (int w = 0; w < 4; w++) {
                Long seatId = show.seatIds().get(2 + (w % 2));
                Long uid = fx.createCustomer("114w" + w);
                futures.add(pool.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    try (Connection conn = APP_DS.getConnection()) {
                        conn.setAutoCommit(false);
                        try (PreparedStatement ps = conn.prepareStatement("SELECT status FROM show_seats WHERE show_id = ? AND seat_id = ? FOR UPDATE")) {
                            ps.setLong(1, show.showId());
                            ps.setLong(2, seatId);
                            try (ResultSet rs = ps.executeQuery()) {
                                rs.next();
                                if (!"AVAILABLE".equals(rs.getString("status"))) {
                                    conn.rollback();
                                    return null;
                                }
                            }
                        }
                        Timestamp exp = Timestamp.from(Instant.now().plus(10, ChronoUnit.MINUTES));
                        try (PreparedStatement ps = conn.prepareStatement("UPDATE show_seats SET status = 'HOLD', held_by_user_id = ?, hold_expires_at = ?, version = version + 1 WHERE show_id = ? AND seat_id = ?")) {
                            ps.setLong(1, uid);
                            ps.setTimestamp(2, exp);
                            ps.setLong(3, show.showId());
                            ps.setLong(4, seatId);
                            ps.executeUpdate();
                        }
                        long bkId;
                        try (PreparedStatement ps = conn.prepareStatement("INSERT INTO bookings (booking_reference, user_id, show_id, ticket_subtotal, convenience_fee, discount_amount, total_price, status, idempotency_key, hold_expires_at) VALUES (?, ?, ?, 200.00, 20.00, 0.00, 220.00, 'HOLD', ?, ?) RETURNING id")) {
                            ps.setString(1, "CP-114-" + UUID.randomUUID().toString().substring(0, 8));
                            ps.setLong(2, uid);
                            ps.setLong(3, show.showId());
                            ps.setObject(4, UUID.randomUUID());
                            ps.setTimestamp(5, exp);
                            try (ResultSet rs = ps.executeQuery()) {
                                rs.next();
                                bkId = rs.getLong(1);
                            }
                        }
                        try (PreparedStatement ps = conn.prepareStatement("INSERT INTO booking_seats (booking_id, show_id, seat_id, seat_price, seat_number_snapshot, seat_category_snapshot) VALUES (?, ?, ?, 200.00, 'A1', 'NORMAL')")) {
                            ps.setLong(1, bkId);
                            ps.setLong(2, show.showId());
                            ps.setLong(3, seatId);
                            ps.executeUpdate();
                        }
                        long payId;
                        try (PreparedStatement ps = conn.prepareStatement("INSERT INTO payments (booking_id, idempotency_key, payment_mode, provider_code, amount, payment_method, payment_status, transaction_ref, paid_at) VALUES (?, ?, 'MOCK', 'MOCK_GATEWAY', 220.00, 'UPI', 'PENDING', ?, NULL) RETURNING id")) {
                            ps.setLong(1, bkId);
                            ps.setObject(2, UUID.randomUUID());
                            ps.setString(3, "SIM114-" + UUID.randomUUID().toString().substring(0, 8));
                            try (ResultSet rs = ps.executeQuery()) {
                                rs.next();
                                payId = rs.getLong(1);
                            }
                        }
                        try (PreparedStatement ps = conn.prepareStatement("UPDATE payments SET payment_status = 'SUCCESS', paid_at = NOW() WHERE id = ?")) {
                            ps.setLong(1, payId);
                            ps.executeUpdate();
                        }
                        try (PreparedStatement ps = conn.prepareStatement("UPDATE bookings SET status = 'CONFIRMED', confirmed_at = NOW() WHERE id = ?")) {
                            ps.setLong(1, bkId);
                            ps.executeUpdate();
                        }
                        try (PreparedStatement ps = conn.prepareStatement("UPDATE show_seats SET status = 'BOOKED', held_by_user_id = NULL, hold_expires_at = NULL WHERE show_id = ? AND seat_id = ?")) {
                            ps.setLong(1, show.showId());
                            ps.setLong(2, seatId);
                            ps.executeUpdate();
                        }
                        conn.commit();
                    }
                    return null;
                }));
            }
            for (Future<?> f : futures) {
                f.get(20, TimeUnit.SECONDS);
            }
        }

        // Verify zero orphaned BOOKED/HOLD seats and consistent coupling
        Integer inconsistent = MIGRATOR_JDBC.queryForObject(
                """
                SELECT count(*)
                FROM show_seats ss
                WHERE ss.show_id = ?
                  AND (
                    (ss.status = 'BOOKED' AND (SELECT count(*) FROM booking_seats bs JOIN bookings b ON b.id = bs.booking_id WHERE bs.show_id = ss.show_id AND bs.seat_id = ss.seat_id AND b.status = 'CONFIRMED') <> 1)
                    OR
                    (ss.status = 'AVAILABLE' AND (SELECT count(*) FROM booking_seats bs JOIN bookings b ON b.id = bs.booking_id WHERE bs.show_id = ss.show_id AND bs.seat_id = ss.seat_id AND b.status IN ('HOLD','CONFIRMED')) <> 0)
                  )
                """,
                Integer.class, show.showId()
        );
        assertThat(inconsistent).isZero();
    }

    @Test
    @DisplayName("Test #115: Parallel coupon consumption enforces usage_limit and max_uses_per_user atomically")
    void test115_concurrentCouponGlobalAndPerUserLimits() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);

        // Part A: usage_limit = 1 with 8 concurrent consumers -> exactly 1 winner
        Long globalCoupon = fx.createCoupon("G115", "FLAT", new BigDecimal("20.00"), 1, 1);
        FixtureBuilder.ShowFixture showA = fx.createShowWithSeats("115a", new BigDecimal("200.00"), 8);
        List<FixtureBuilder.HoldFixture> holdsA = new ArrayList<>();
        List<Long> usersA = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            Long uid = fx.createCustomer("115a" + i);
            usersA.add(uid);
            holdsA.add(fx.createHoldBooking(uid, showA, List.of(showA.seatIds().get(i)),
                    new BigDecimal("20.00"), globalCoupon, Instant.now().plus(10, ChronoUnit.MINUTES)));
        }

        CyclicBarrier barrierA = new CyclicBarrier(8);
        AtomicInteger winnersA = new AtomicInteger();
        try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                final int idx = i;
                results.add(pool.submit(consumeCouponAndConfirm(barrierA, usersA.get(idx), showA.showId(),
                        showA.seatIds().get(idx), holdsA.get(idx), globalCoupon)));
            }
            for (Future<Boolean> f : results) {
                if (f.get(15, TimeUnit.SECONDS)) winnersA.incrementAndGet();
            }
        }
        assertThat(winnersA.get()).isEqualTo(1);
        assertThat(APP_JDBC.queryForObject("SELECT used_count FROM coupons WHERE id = ?", Integer.class, globalCoupon)).isEqualTo(1);

        // Part B: max_uses_per_user = 1 with same user consuming across 2 concurrent bookings -> exactly 1 winner
        Long perUserCoupon = fx.createCoupon("U115", "FLAT", new BigDecimal("20.00"), 10, 1);
        FixtureBuilder.ShowFixture showB = fx.createShowWithSeats("115b", new BigDecimal("200.00"), 2);
        Long sameUser = fx.createCustomer("115b");
        FixtureBuilder.HoldFixture h1 = fx.createHoldBooking(sameUser, showB, List.of(showB.seatIds().get(0)),
                new BigDecimal("20.00"), perUserCoupon, Instant.now().plus(10, ChronoUnit.MINUTES));
        FixtureBuilder.HoldFixture h2 = fx.createHoldBooking(sameUser, showB, List.of(showB.seatIds().get(1)),
                new BigDecimal("20.00"), perUserCoupon, Instant.now().plus(10, ChronoUnit.MINUTES));

        CyclicBarrier barrierB = new CyclicBarrier(2);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<Boolean> f1 = pool.submit(consumeCouponAndConfirm(barrierB, sameUser, showB.showId(), showB.seatIds().get(0), h1, perUserCoupon));
            Future<Boolean> f2 = pool.submit(consumeCouponAndConfirm(barrierB, sameUser, showB.showId(), showB.seatIds().get(1), h2, perUserCoupon));
            boolean w1 = f1.get(15, TimeUnit.SECONDS);
            boolean w2 = f2.get(15, TimeUnit.SECONDS);
            assertThat(w1 ^ w2).isTrue();
        }
        assertThat(APP_JDBC.queryForObject("SELECT used_count FROM coupons WHERE id = ?", Integer.class, perUserCoupon)).isEqualTo(1);
    }

    @Test
    @DisplayName("Test #116: Coupon ledger parity (used_count == COUNT(coupon_usage)) and coupon_id == bookings.coupon_id")
    void test116_couponLedgerAndBookingParity() {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long u1 = fx.createCustomer("116a");
        Long u2 = fx.createCustomer("116b");
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("116", new BigDecimal("200.00"), 3);
        Long couponA = fx.createCoupon("C116A", "FLAT", new BigDecimal("20.00"), 5, 1);
        Long couponB = fx.createCoupon("C116B", "FLAT", new BigDecimal("20.00"), 5, 1);

        // 1. Confirmed booking with couponA
        FixtureBuilder.HoldFixture hOk = fx.createHoldBooking(u1, show, List.of(show.seatIds().get(0)),
                new BigDecimal("20.00"), couponA, Instant.now().plus(10, ChronoUnit.MINUTES));
        fx.settleBookingSuccess(u1, show, hOk, List.of(show.seatIds().get(0)), couponA);

        // 2. Failed booking with couponA (does not consume coupon; global lock order bookings -> show_seats)
        FixtureBuilder.HoldFixture hFail = fx.createHoldBooking(u2, show, List.of(show.seatIds().get(1)),
                new BigDecimal("20.00"), couponA, Instant.now().plus(10, ChronoUnit.MINUTES));
        APP_TX.executeWithoutResult(s -> {
            APP_JDBC.update("UPDATE bookings SET status = 'FAILED' WHERE id = ?", hFail.bookingId());
            APP_JDBC.update("UPDATE show_seats SET status = 'AVAILABLE', held_by_user_id = NULL, hold_expires_at = NULL WHERE show_id = ? AND seat_id = ?",
                    show.showId(), show.seatIds().get(1));
        });

        // Verify parity
        assertThat(APP_JDBC.queryForObject("SELECT used_count FROM coupons WHERE id = ?", Integer.class, couponA)).isEqualTo(1);
        assertThat(APP_JDBC.queryForObject("SELECT count(*) FROM coupon_usage WHERE coupon_id = ?", Integer.class, couponA)).isEqualTo(1);

        // 3. Inserting coupon_usage for a HOLD booking fails at COMMIT (SQLSTATE P0001)
        FixtureBuilder.HoldFixture hHold = fx.createHoldBooking(u2, show, List.of(show.seatIds().get(2)),
                new BigDecimal("20.00"), couponA, Instant.now().plus(10, ChronoUnit.MINUTES));
        assertThrowsSqlStateContaining("P0001", "Coupon usage violation", () -> APP_TX.executeWithoutResult(s -> {
            APP_JDBC.queryForObject("SELECT status FROM bookings WHERE id = ? FOR UPDATE", String.class, hHold.bookingId());
            APP_JDBC.queryForObject("SELECT id FROM coupons WHERE id = ? FOR UPDATE", Long.class, couponA);
            APP_JDBC.update("UPDATE coupons SET used_count = used_count + 1 WHERE id = ?", couponA);
            APP_JDBC.update("INSERT INTO coupon_usage (coupon_id, user_id, booking_id, discount_applied) VALUES (?, ?, ?, 20.00)",
                    couponA, u2, hHold.bookingId());
        }));

        // 4. Inserting coupon_usage with mismatched coupon_id (couponB != couponA on booking) fails at COMMIT (SQLSTATE P0001)
        assertThrowsSqlStateContaining("P0001", "Coupon usage mismatch", () -> APP_TX.executeWithoutResult(s -> {
            APP_JDBC.queryForObject("SELECT status FROM bookings WHERE id = ? FOR UPDATE", String.class, hHold.bookingId());
            APP_JDBC.queryForList("SELECT id FROM show_seats WHERE show_id = ? AND seat_id = ? ORDER BY show_id ASC, seat_id ASC FOR UPDATE",
                    show.showId(), show.seatIds().get(2));
            APP_JDBC.queryForObject("SELECT id FROM coupons WHERE id = ? FOR UPDATE", Long.class, couponB);

            Long payId = APP_JDBC.queryForObject(
                    "INSERT INTO payments (booking_id, idempotency_key, payment_mode, provider_code, amount, payment_method, payment_status, transaction_ref, paid_at) VALUES (?, ?, 'MOCK', 'MOCK_GATEWAY', ?, 'UPI', 'PENDING', ?, NULL) RETURNING id",
                    Long.class, hHold.bookingId(), UUID.randomUUID(), hHold.totalPrice(), "P116-" + UUID.randomUUID()
            );
            APP_JDBC.update("UPDATE payments SET payment_status = 'SUCCESS', paid_at = NOW() WHERE id = ?", payId);
            APP_JDBC.update("UPDATE coupons SET used_count = used_count + 1 WHERE id = ?", couponB);
            APP_JDBC.update("INSERT INTO coupon_usage (coupon_id, user_id, booking_id, discount_applied) VALUES (?, ?, ?, 20.00)",
                    couponB, u2, hHold.bookingId());
            APP_JDBC.update("UPDATE bookings SET status = 'CONFIRMED', confirmed_at = NOW() WHERE id = ?", hHold.bookingId());
            APP_JDBC.update("UPDATE show_seats SET status = 'BOOKED', held_by_user_id = NULL, hold_expires_at = NULL WHERE show_id = ? AND seat_id = ?",
                    show.showId(), show.seatIds().get(2));
        }));
    }

    @Test
    @DisplayName("Test #117: K1 column-level UPDATE on show_seats and coupons blocks forbidden columns and illegal transitions")
    void test117_k1ColumnLevelUpdateBoundaries() {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("117", new BigDecimal("200.00"), 1);
        Long couponId = fx.createCoupon("C117", "FLAT", new BigDecimal("25.00"), 5, 1);

        // Allowed vs forbidden columns on show_seats (price is frozen after creation)
        for (String col : List.of("status", "held_by_user_id", "hold_expires_at", "version")) {
            assertThat(hasColPriv("show_seats", col)).as("show_seats.%s", col).isTrue();
        }
        for (String col : List.of("id", "show_id", "seat_id", "screen_id", "price")) {
            assertThat(hasColPriv("show_seats", col)).as("show_seats.%s", col).isFalse();
        }
        assertThrowsSqlState("42501", () -> APP_JDBC.update("UPDATE show_seats SET show_id = ? WHERE show_id = ?", show.showId(), show.showId()));
        assertThrowsSqlState("42501", () -> APP_JDBC.update("UPDATE show_seats SET price = 150.00 WHERE show_id = ?", show.showId()));
        assertThrowsSqlStateContaining("P0001", "Seat lifecycle violation", () ->
                MIGRATOR_JDBC.update("UPDATE show_seats SET price = 150.00 WHERE show_id = ?", show.showId()));

        // Allowed vs forbidden columns on coupons
        for (String col : List.of("code", "description", "discount_type", "discount_value", "max_discount",
                "min_order_amount", "valid_from", "valid_until", "usage_limit", "used_count", "max_uses_per_user", "is_active")) {
            assertThat(hasColPriv("coupons", col)).as("coupons.%s", col).isTrue();
        }
        assertThat(hasColPriv("coupons", "id")).isFalse();
        assertThrowsSqlState("42501", () -> APP_JDBC.update("UPDATE coupons SET id = id WHERE id = ?", couponId));

        // Trigger still blocks illegal jump on allowed column (e.g., used_count + 2 or decrement)
        assertThatThrownBy(() -> APP_JDBC.update("UPDATE coupons SET used_count = 2 WHERE id = ?", couponId))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    @DisplayName("EXPIRY_ATOMICITY: fn_release_expired_holds and partial-expiry commit rejection / rollback safety")
    void expiryAtomicityAndHalfReleaseRejected() {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long userId = fx.createCustomer("expA");
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("expA", new BigDecimal("200.00"), 2);

        FixtureBuilder.HoldFixture hold1 = fx.createHoldBooking(userId, show, List.of(show.seatIds().get(0)),
                BigDecimal.ZERO, null, Instant.now().minus(1, ChronoUnit.MINUTES));
        APP_JDBC.queryForList("SELECT * FROM fn_release_expired_holds(100)");

        Integer staleHoldSeats = APP_JDBC.queryForObject(
                """
                SELECT count(*)
                FROM show_seats ss
                JOIN booking_seats bs ON bs.show_id = ss.show_id AND bs.seat_id = ss.seat_id
                JOIN bookings b ON b.id = bs.booking_id
                WHERE b.id = ? AND b.status = 'EXPIRED' AND ss.status = 'HOLD'
                """,
                Integer.class, hold1.bookingId()
        );
        assertThat(staleHoldSeats).isZero();

        // Committing only bookings -> EXPIRED without releasing show_seats fails at COMMIT
        FixtureBuilder.HoldFixture hold2 = fx.createHoldBooking(userId, show, List.of(show.seatIds().get(1)),
                BigDecimal.ZERO, null, Instant.now().minus(1, ChronoUnit.MINUTES));
        assertThatThrownBy(() -> APP_JDBC.update("UPDATE bookings SET status = 'EXPIRED' WHERE id = ?", hold2.bookingId()))
                .isInstanceOf(DataAccessException.class);
        assertThat(APP_JDBC.queryForObject("SELECT status FROM bookings WHERE id = ?", String.class, hold2.bookingId()))
                .isEqualTo("HOLD");
    }

    @Test
    @DisplayName("SUCCESS_PATH_REPLAY: Spec 10-step payment settlement transaction commits cleanly")
    void successPathReplayTenStepTransactionCommits() {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long userId = fx.createCustomer("10step");
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("10step", new BigDecimal("300.00"), 1);
        Long couponId = fx.createCoupon("PLAY10", "FLAT", new BigDecimal("30.00"), 5, 1);
        FixtureBuilder.HoldFixture hold = fx.createHoldBooking(userId, show, show.seatIds(),
                BigDecimal.ZERO, null, Instant.now().plus(10, ChronoUnit.MINUTES));

        APP_TX.executeWithoutResult(status -> {
            // Step 1: Lock in global lock order (bookings -> show_seats -> coupons)
            APP_JDBC.queryForObject("SELECT status FROM bookings WHERE id = ? FOR UPDATE", String.class, hold.bookingId());
            APP_JDBC.queryForList("SELECT id FROM show_seats WHERE show_id = ? AND seat_id = ? ORDER BY show_id ASC, seat_id ASC FOR UPDATE",
                    show.showId(), show.seatIds().get(0));
            APP_JDBC.queryForObject("SELECT id FROM coupons WHERE id = ? FOR UPDATE", Long.class, couponId);

            // Step 2: Apply coupon discount while still HOLD (300 + 30 - 30 = 300)
            APP_JDBC.update("UPDATE bookings SET coupon_id = ?, discount_amount = 30.00, total_price = 300.00 WHERE id = ?",
                    couponId, hold.bookingId());

            // Step 3: Insert payment strictly as PENDING
            Long paymentId = APP_JDBC.queryForObject(
                    "INSERT INTO payments (booking_id, idempotency_key, payment_mode, provider_code, amount, payment_method, payment_status, transaction_ref, paid_at) VALUES (?, ?, 'MOCK', 'MOCK_GATEWAY', 300.00, 'UPI', 'PENDING', ?, NULL) RETURNING id",
                    Long.class, hold.bookingId(), UUID.randomUUID(), "SIM-10STEP-" + UUID.randomUUID().toString().substring(0, 8)
            );

            // Step 4: Settle payment PENDING -> SUCCESS
            APP_JDBC.update("UPDATE payments SET payment_status = 'SUCCESS', paid_at = NOW() WHERE id = ?", paymentId);

            // Step 5: Consume coupon atomically
            APP_JDBC.update("UPDATE coupons SET used_count = used_count + 1 WHERE id = ?", couponId);
            APP_JDBC.update("INSERT INTO coupon_usage (coupon_id, user_id, booking_id, discount_applied) VALUES (?, ?, ?, 30.00)",
                    couponId, userId, hold.bookingId());

            // Step 6: Transition booking HOLD -> CONFIRMED
            APP_JDBC.update("UPDATE bookings SET status = 'CONFIRMED', confirmed_at = NOW(), version = version + 1 WHERE id = ?",
                    hold.bookingId());

            // Step 7: Transition show_seats HOLD -> BOOKED clearing hold metadata
            APP_JDBC.update("UPDATE show_seats SET status = 'BOOKED', held_by_user_id = NULL, hold_expires_at = NULL, version = version + 1 WHERE show_id = ? AND seat_id = ?",
                    show.showId(), show.seatIds().get(0));

            // Step 8: Insert ACTIVE ticket
            APP_JDBC.update(
                    "INSERT INTO tickets (booking_id, ticket_code, qr_nonce, key_version, qr_token_hash, delivery_mode, status) VALUES (?, ?, ?, 1, ?, 'M_TICKET', 'ACTIVE')",
                    hold.bookingId(),
                    "TKT-10S-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase(),
                    "nonce10s",
                    "abcdef0123456789abcdef0123456789abcdef0123456789abcdef01" + UUID.randomUUID().toString().replace("-", "").substring(0, 8)
            );

            // Step 9: History + Outbox notifications
            APP_JDBC.update("INSERT INTO booking_status_history (booking_id, old_status, new_status, reason) VALUES (?, 'HOLD', 'CONFIRMED', '10-step replay')",
                    hold.bookingId());
            APP_JDBC.update(
                    "INSERT INTO notifications (user_id, booking_id, event_type, channel, delivery_mode, rendered_message, idempotency_key, status) VALUES (?, ?, 'BOOKING_CONFIRMED', 'IN_APP', 'MOCK', 'Confirmed', ?, 'DELIVERED')",
                    userId, hold.bookingId(), "BOOKING_CONFIRMED:" + hold.bookingId() + ":IN_APP"
            );
        });

        Map<String, Object> bk = APP_JDBC.queryForMap("SELECT status, total_price FROM bookings WHERE id = ?", hold.bookingId());
        assertThat(bk.get("status")).isEqualTo("CONFIRMED");
        assertThat((BigDecimal) bk.get("total_price")).isEqualByComparingTo("300.00");
        assertThat(APP_JDBC.queryForObject("SELECT status FROM tickets WHERE booking_id = ?", String.class, hold.bookingId()))
                .isEqualTo("ACTIVE");
    }

    private Callable<Boolean> consumeCouponAndConfirm(CyclicBarrier barrier, Long userId, Long showId, Long seatId,
                                                      FixtureBuilder.HoldFixture hold, Long couponId) {
        return () -> {
            barrier.await(10, TimeUnit.SECONDS);
            try (Connection conn = APP_DS.getConnection()) {
                conn.setAutoCommit(false);
                try {
                    try (PreparedStatement ps = conn.prepareStatement("SELECT status FROM bookings WHERE id = ? FOR UPDATE")) {
                        ps.setLong(1, hold.bookingId());
                        ps.executeQuery().close();
                    }
                    try (PreparedStatement ps = conn.prepareStatement("SELECT id FROM show_seats WHERE show_id = ? AND seat_id = ? FOR UPDATE")) {
                        ps.setLong(1, showId);
                        ps.setLong(2, seatId);
                        ps.executeQuery().close();
                    }
                    try (PreparedStatement ps = conn.prepareStatement("SELECT used_count, usage_limit FROM coupons WHERE id = ? FOR UPDATE")) {
                        ps.setLong(1, couponId);
                        try (ResultSet rs = ps.executeQuery()) {
                            rs.next();
                            if (rs.getInt("used_count") >= rs.getInt("usage_limit")) {
                                conn.rollback();
                                return false;
                            }
                        }
                    }
                    long payId;
                    try (PreparedStatement ps = conn.prepareStatement("INSERT INTO payments (booking_id, idempotency_key, payment_mode, provider_code, amount, payment_method, payment_status, transaction_ref, paid_at) VALUES (?, ?, 'MOCK', 'MOCK_GATEWAY', ?, 'UPI', 'PENDING', ?, NULL) RETURNING id")) {
                        ps.setLong(1, hold.bookingId());
                        ps.setObject(2, UUID.randomUUID());
                        ps.setBigDecimal(3, hold.totalPrice());
                        ps.setString(4, "SIM115-" + UUID.randomUUID().toString().substring(0, 8));
                        try (ResultSet rs = ps.executeQuery()) {
                            rs.next();
                            payId = rs.getLong(1);
                        }
                    }
                    try (PreparedStatement ps = conn.prepareStatement("UPDATE payments SET payment_status = 'SUCCESS', paid_at = NOW() WHERE id = ?")) {
                        ps.setLong(1, payId);
                        ps.executeUpdate();
                    }
                    try (PreparedStatement ps = conn.prepareStatement("UPDATE coupons SET used_count = used_count + 1 WHERE id = ?")) {
                        ps.setLong(1, couponId);
                        ps.executeUpdate();
                    }
                    try (PreparedStatement ps = conn.prepareStatement("INSERT INTO coupon_usage (coupon_id, user_id, booking_id, discount_applied) VALUES (?, ?, ?, 20.00)")) {
                        ps.setLong(1, couponId);
                        ps.setLong(2, userId);
                        ps.setLong(3, hold.bookingId());
                        ps.executeUpdate();
                    }
                    try (PreparedStatement ps = conn.prepareStatement("UPDATE bookings SET status = 'CONFIRMED', confirmed_at = NOW() WHERE id = ?")) {
                        ps.setLong(1, hold.bookingId());
                        ps.executeUpdate();
                    }
                    try (PreparedStatement ps = conn.prepareStatement("UPDATE show_seats SET status = 'BOOKED', held_by_user_id = NULL, hold_expires_at = NULL WHERE show_id = ? AND seat_id = ?")) {
                        ps.setLong(1, showId);
                        ps.setLong(2, seatId);
                        ps.executeUpdate();
                    }
                    conn.commit();
                    return true;
                } catch (Exception ex) {
                    conn.rollback();
                    return false;
                }
            }
        };
    }

    @Test
    @DisplayName("COUPLING_BRANCH_BOOKINGS: trg_bookings_verify_coupling validates bookings.NEW.id safely across valid & invalid transitions")
    void couplingBranchBookingsSafelyValidatesBookingsNewId() {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long userId = fx.createCustomer("cb-bk");
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("cb-bk", new BigDecimal("200.00"), 2);

        FixtureBuilder.HoldFixture holdValid = fx.createHoldBooking(userId, show, List.of(show.seatIds().get(0)),
                BigDecimal.ZERO, null, Instant.now().plus(10, ChronoUnit.MINUTES));
        // Valid transition updating bookings then show_seats commits cleanly
        APP_TX.executeWithoutResult(s -> {
            APP_JDBC.update("UPDATE bookings SET status = 'CANCELLED', cancelled_at = NOW() WHERE id = ?", holdValid.bookingId());
            APP_JDBC.update("UPDATE show_seats SET status = 'AVAILABLE', held_by_user_id = NULL, hold_expires_at = NULL WHERE show_id = ? AND seat_id = ?",
                    show.showId(), show.seatIds().get(0));
        });
        assertThat(APP_JDBC.queryForObject("SELECT status FROM bookings WHERE id = ?", String.class, holdValid.bookingId()))
                .isEqualTo("CANCELLED");

        // Invalid bookings-only transition (EXPIRED without releasing seat) fires trg_bookings_verify_coupling -> P0001
        FixtureBuilder.HoldFixture holdBad = fx.createHoldBooking(userId, show, List.of(show.seatIds().get(1)),
                BigDecimal.ZERO, null, Instant.now().plus(10, ChronoUnit.MINUTES));
        assertThrowsSqlStateContaining("P0001", "Seat coupling violation", () ->
                APP_JDBC.update("UPDATE bookings SET status = 'EXPIRED' WHERE id = ?", holdBad.bookingId()));
    }

    @Test
    @DisplayName("COUPLING_BRANCH_BOOKING_SEATS: trg_booking_seats_verify_coupling validates booking_seats.NEW.booking_id safely")
    void couplingBranchBookingSeatsSafelyValidatesBookingSeatsNewBookingId() {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long userId = fx.createCustomer("cb-bs");
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("cb-bs", new BigDecimal("200.00"), 2);

        // Valid single-booking HOLD insertion commits cleanly (exercises trg_booking_seats_verify_coupling)
        FixtureBuilder.HoldFixture hold = fx.createHoldBooking(userId, show, List.of(show.seatIds().get(0)),
                BigDecimal.ZERO, null, Instant.now().plus(10, ChronoUnit.MINUTES));
        assertThat(APP_JDBC.queryForObject("SELECT count(*) FROM booking_seats WHERE booking_id = ?", Integer.class, hold.bookingId()))
                .isEqualTo(1);

        // Invalid booking_seats row linking an AVAILABLE seat to a HOLD booking fails at COMMIT -> P0001
        assertThrowsSqlStateContaining("P0001", "Seat coupling violation", () -> APP_TX.executeWithoutResult(s -> {
            Long orphanBkId = APP_JDBC.queryForObject(
                    "INSERT INTO bookings (booking_reference, user_id, show_id, ticket_subtotal, convenience_fee, discount_amount, total_price, status, idempotency_key, hold_expires_at) VALUES (?, ?, ?, 200.00, 20.00, 0.00, 220.00, 'HOLD', ?, ?) RETURNING id",
                    Long.class, "CP-BS-BAD-" + UUID.randomUUID().toString().substring(0, 6), userId, show.showId(),
                    UUID.randomUUID(), Timestamp.from(Instant.now().plus(10, ChronoUnit.MINUTES))
            );
            APP_JDBC.update(
                    "INSERT INTO booking_seats (booking_id, show_id, seat_id, seat_price, seat_number_snapshot, seat_category_snapshot) VALUES (?, ?, ?, 200.00, 'A2', 'NORMAL')",
                    orphanBkId, show.showId(), show.seatIds().get(1)
            );
        }));
    }

    @Test
    @DisplayName("COUPLING_BRANCH_SHOW_SEATS: trg_show_seats_verify_coupling validates show_seats.NEW.(show_id, seat_id) safely")
    void couplingBranchShowSeatsSafelyValidatesShowSeatsWithoutBookingId() {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long userId = fx.createCustomer("cb-ss");
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("cb-ss", new BigDecimal("200.00"), 2);

        // Invalid show_seats-only release (HOLD -> AVAILABLE while booking stays HOLD) fires trg_show_seats_verify_coupling -> P0001
        FixtureBuilder.HoldFixture hold = fx.createHoldBooking(userId, show, List.of(show.seatIds().get(0)),
                BigDecimal.ZERO, null, Instant.now().plus(10, ChronoUnit.MINUTES));
        assertThrowsSqlStateContaining("P0001", "Seat coupling violation", () -> APP_JDBC.update(
                "UPDATE show_seats SET status = 'AVAILABLE', held_by_user_id = NULL, hold_expires_at = NULL WHERE show_id = ? AND seat_id = ?",
                show.showId(), show.seatIds().get(0)
        ));

        // Invalid show_seats-only promotion (HOLD -> BOOKED while booking stays HOLD) -> P0001
        assertThrowsSqlStateContaining("P0001", "Seat coupling violation", () -> APP_JDBC.update(
                "UPDATE show_seats SET status = 'BOOKED', held_by_user_id = NULL, hold_expires_at = NULL WHERE show_id = ? AND seat_id = ?",
                show.showId(), show.seatIds().get(0)
        ));
        assertThat(APP_JDBC.queryForObject("SELECT status FROM bookings WHERE id = ?", String.class, hold.bookingId()))
                .isEqualTo("HOLD");

        // Valid show_seats-only unlinked HOLD (no booking_seats row) fails at COMMIT -> P0001
        assertThrowsSqlStateContaining("P0001", "Seat coupling violation", () -> APP_TX.executeWithoutResult(s -> {
            APP_JDBC.update(
                    "UPDATE show_seats SET status = 'HOLD', held_by_user_id = ?, hold_expires_at = ? WHERE show_id = ? AND seat_id = ?",
                    userId, Timestamp.from(Instant.now().plus(10, ChronoUnit.MINUTES)), show.showId(), show.seatIds().get(1)
            );
        }));
    }

    @Test
    @DisplayName("GAP1A_SHOW_SEATS_INSERT: show_seats INSERT enforces initial AVAILABLE state with null hold metadata for both roles")
    void gap1a_showSeatsInsertGuardEnforcedForMigratorAndApp() {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long userId = fx.createCustomer("g1a");
        Long cityId = fx.createCity("g1a");
        Long langId = fx.createLanguage("g1a");
        Long fmtId = fx.createFormat("g1a");
        Long movieId = fx.createMovie("g1a", langId, fmtId);
        Long theaterId = fx.createTheater(cityId, "g1a", true);
        Long screenId = fx.createScreen(theaterId, fmtId, "g1a", 8);
        Long catId = fx.createSeatCategory("g1a", new BigDecimal("1.00"));
        List<Long> seatIds = fx.createSeats(screenId, catId, 8);

        Instant start = Instant.now().plus(2, ChronoUnit.DAYS);
        Instant end = start.plus(2, ChronoUnit.HOURS);
        Instant cleaningEnd = end.plus(20, ChronoUnit.MINUTES);
        Long showId = MIGRATOR_JDBC.queryForObject(
                """
                INSERT INTO shows (movie_id, screen_id, language_id, format_id, start_at, end_at, buffer_minutes, cleaning_end_at, base_price)
                VALUES (?, ?, ?, ?, ?, ?, 20, ?, 200.00)
                RETURNING id
                """,
                Long.class,
                movieId, screenId, langId, fmtId,
                Timestamp.from(start), Timestamp.from(end), Timestamp.from(cleaningEnd)
        );

        // Legal AVAILABLE INSERT with null hold metadata succeeds for both roles
        assertThat(MIGRATOR_JDBC.update(
                "INSERT INTO show_seats (show_id, seat_id, screen_id, price, status) VALUES (?, ?, ?, 200.00, 'AVAILABLE')",
                showId, seatIds.get(0), screenId
        )).isEqualTo(1);
        assertThat(APP_JDBC.update(
                "INSERT INTO show_seats (show_id, seat_id, screen_id, price, status) VALUES (?, ?, ?, 200.00, 'AVAILABLE')",
                showId, seatIds.get(1), screenId
        )).isEqualTo(1);

        Timestamp future = Timestamp.from(Instant.now().plus(10, ChronoUnit.MINUTES));

        // Direct HOLD INSERT rejected for both MIGRATOR and APP (even before coupling check)
        assertThrowsSqlStateContaining("P0001", "Seat lifecycle violation", () -> MIGRATOR_JDBC.update(
                "INSERT INTO show_seats (show_id, seat_id, screen_id, price, status, held_by_user_id, hold_expires_at) VALUES (?, ?, ?, 200.00, 'HOLD', ?, ?)",
                showId, seatIds.get(2), screenId, userId, future
        ));
        assertThrowsSqlStateContaining("P0001", "Seat lifecycle violation", () -> APP_JDBC.update(
                "INSERT INTO show_seats (show_id, seat_id, screen_id, price, status, held_by_user_id, hold_expires_at) VALUES (?, ?, ?, 200.00, 'HOLD', ?, ?)",
                showId, seatIds.get(3), screenId, userId, future
        ));

        // Direct BOOKED INSERT rejected for both MIGRATOR and APP
        assertThrowsSqlStateContaining("P0001", "Seat lifecycle violation", () -> MIGRATOR_JDBC.update(
                "INSERT INTO show_seats (show_id, seat_id, screen_id, price, status) VALUES (?, ?, ?, 200.00, 'BOOKED')",
                showId, seatIds.get(4), screenId
        ));
        assertThrowsSqlStateContaining("P0001", "Seat lifecycle violation", () -> APP_JDBC.update(
                "INSERT INTO show_seats (show_id, seat_id, screen_id, price, status) VALUES (?, ?, ?, 200.00, 'BOOKED')",
                showId, seatIds.get(5), screenId
        ));

        // Direct AVAILABLE INSERT with non-null hold metadata rejected by trigger (BEFORE CHECK) for both MIGRATOR and APP
        assertThrowsSqlStateContaining("P0001", "Seat lifecycle violation", () -> MIGRATOR_JDBC.update(
                "INSERT INTO show_seats (show_id, seat_id, screen_id, price, status, held_by_user_id, hold_expires_at) VALUES (?, ?, ?, 200.00, 'AVAILABLE', ?, ?)",
                showId, seatIds.get(6), screenId, userId, future
        ));
        assertThrowsSqlStateContaining("P0001", "Seat lifecycle violation", () -> APP_JDBC.update(
                "INSERT INTO show_seats (show_id, seat_id, screen_id, price, status, held_by_user_id, hold_expires_at) VALUES (?, ?, ?, 200.00, 'AVAILABLE', ?, ?)",
                showId, seatIds.get(7), screenId, userId, future
        ));
    }

    @Test
    @DisplayName("GAP1B_COUPONS_INSERT: coupons INSERT enforces used_count = 0 for both roles")
    void gap1b_couponsInsertGuardEnforcedForMigratorAndApp() {
        Instant now = Instant.now();
        Timestamp from = Timestamp.from(now.minus(1, ChronoUnit.DAYS));
        Timestamp until = Timestamp.from(now.plus(7, ChronoUnit.DAYS));

        // used_count = 0 succeeds for both roles
        assertThat(MIGRATOR_JDBC.update(
                """
                INSERT INTO coupons (code, description, discount_type, discount_value, valid_from, valid_until, usage_limit, used_count)
                VALUES (?, 'Valid zero-count coupon', 'FLAT', 25.00, ?, ?, 5, 0)
                """,
                "G1BMIG-" + UUID.randomUUID().toString().substring(0, 8), from, until
        )).isEqualTo(1);
        assertThat(APP_JDBC.update(
                """
                INSERT INTO coupons (code, description, discount_type, discount_value, valid_from, valid_until, usage_limit, used_count)
                VALUES (?, 'Valid zero-count coupon', 'FLAT', 25.00, ?, ?, 5, 0)
                """,
                "G1BAPP-" + UUID.randomUUID().toString().substring(0, 8), from, until
        )).isEqualTo(1);

        // used_count > 0 at INSERT rejected for both roles
        assertThrowsSqlStateContaining("P0001", "Coupon integrity violation", () -> MIGRATOR_JDBC.update(
                """
                INSERT INTO coupons (code, description, discount_type, discount_value, valid_from, valid_until, usage_limit, used_count)
                VALUES (?, 'Bypassed coupon', 'FLAT', 25.00, ?, ?, 5, 1)
                """,
                "G1BBADM-" + UUID.randomUUID().toString().substring(0, 8), from, until
        ));
        assertThrowsSqlStateContaining("P0001", "Coupon integrity violation", () -> APP_JDBC.update(
                """
                INSERT INTO coupons (code, description, discount_type, discount_value, valid_from, valid_until, usage_limit, used_count)
                VALUES (?, 'Bypassed coupon', 'FLAT', 25.00, ?, ?, 5, 1)
                """,
                "G1BBADA-" + UUID.randomUUID().toString().substring(0, 8), from, until
        ));
    }

    private boolean hasColPriv(String table, String col) {
        Boolean res = MIGRATOR_JDBC.queryForObject(
                "SELECT has_column_privilege('cinepulse_app', ?, ?, 'UPDATE')",
                Boolean.class,
                "public." + table,
                col
        );
        return Boolean.TRUE.equals(res);
    }
}
