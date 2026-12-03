package com.cinepulse.db;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class HoldExpiryAndConcurrencyIT extends AbstractPostgresIT {

    @Test
    @DisplayName("Test #102: fn_release_expired_holds returns exact 5 separately typed columns via ResultSetMetaData")
    void test102_releaseExpiredHoldsReturnsFiveTypedColumns() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long userId = fx.createCustomer("e102");
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("e102", new BigDecimal("200.00"), 2);
        FixtureBuilder.HoldFixture hold = fx.createHoldBooking(userId, show, show.seatIds(),
                BigDecimal.ZERO, null, Instant.now().minus(1, ChronoUnit.MINUTES));

        try (Connection conn = APP_DS.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT booking_id, show_id, seat_id, user_id, idempotency_key FROM fn_release_expired_holds(100)"
             );
             ResultSet rs = ps.executeQuery()) {

            ResultSetMetaData meta = rs.getMetaData();
            assertThat(meta.getColumnCount()).isEqualTo(5);
            assertThat(meta.getColumnLabel(1)).isEqualTo("booking_id");
            assertThat(meta.getColumnType(1)).isEqualTo(Types.BIGINT);
            assertThat(meta.getColumnLabel(2)).isEqualTo("show_id");
            assertThat(meta.getColumnType(2)).isEqualTo(Types.BIGINT);
            assertThat(meta.getColumnLabel(3)).isEqualTo("seat_id");
            assertThat(meta.getColumnType(3)).isEqualTo(Types.BIGINT);
            assertThat(meta.getColumnLabel(4)).isEqualTo("user_id");
            assertThat(meta.getColumnType(4)).isEqualTo(Types.BIGINT);
            assertThat(meta.getColumnLabel(5)).isEqualTo("idempotency_key");
            assertThat(meta.getColumnType(5)).isEqualTo(Types.OTHER);

            int rowsForHold = 0;
            while (rs.next()) {
                if (rs.getLong("booking_id") == hold.bookingId()) {
                    rowsForHold++;
                    assertThat(rs.getObject("show_id", Long.class)).isEqualTo(show.showId());
                    assertThat(rs.getObject("user_id", Long.class)).isEqualTo(userId);
                    assertThat(rs.getObject("idempotency_key", UUID.class)).isEqualTo(hold.idempotencyKey());
                }
            }
            assertThat(rowsForHold).isEqualTo(2);
        }
    }

    @Test
    @DisplayName("Test #103: fn_release_expired_holds handles expired HOLD booking with zero held seats")
    void test103_expiredHoldWithZeroSeatsReturnsNullSeatColumns() {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long userId = fx.createCustomer("e103");
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("e103", new BigDecimal("150.00"), 1);

        Long orphanBookingId = APP_JDBC.queryForObject(
                """
                INSERT INTO bookings (booking_reference, user_id, show_id, ticket_subtotal, convenience_fee, discount_amount, total_price, status, idempotency_key, hold_expires_at)
                VALUES (?, ?, ?, 0.00, 0.00, 0.00, 0.00, 'HOLD', ?, ?) RETURNING id
                """,
                Long.class,
                "CP-ORPH-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase(),
                userId,
                show.showId(),
                UUID.randomUUID(),
                Timestamp.from(Instant.now().minus(5, ChronoUnit.MINUTES))
        );

        List<Map<String, Object>> released = APP_JDBC.queryForList(
                "SELECT booking_id, show_id, seat_id, user_id, idempotency_key FROM fn_release_expired_holds(100) WHERE booking_id = ?",
                orphanBookingId
        );
        assertThat(released).hasSize(1);
        assertThat(released.get(0).get("show_id")).isNull();
        assertThat(released.get(0).get("seat_id")).isNull();

        String status = APP_JDBC.queryForObject("SELECT status FROM bookings WHERE id = ?", String.class, orphanBookingId);
        assertThat(status).isEqualTo("EXPIRED");
    }

    @Test
    @DisplayName("Test #99: Concurrent payment confirmation vs fn_release_expired_holds obeys global lock order without deadlock")
    void test99_concurrentPaymentVsExpiredHoldSweeperNoDeadlock() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long userId = fx.createCustomer("c99");
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("c99", new BigDecimal("220.00"), 1);
        FixtureBuilder.HoldFixture hold = fx.createHoldBooking(userId, show, show.seatIds(),
                BigDecimal.ZERO, null, Instant.now().minus(1, ChronoUnit.SECONDS));

        CyclicBarrier barrier = new CyclicBarrier(2);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<String> payFuture = pool.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                try (Connection conn = APP_DS.getConnection()) {
                    conn.setAutoCommit(false);
                    try (PreparedStatement lockBk = conn.prepareStatement("SELECT status FROM bookings WHERE id = ? FOR UPDATE")) {
                        lockBk.setLong(1, hold.bookingId());
                        try (ResultSet rs = lockBk.executeQuery()) {
                            rs.next();
                            if (!"HOLD".equals(rs.getString("status"))) {
                                conn.rollback();
                                return "LOST_TO_SWEEPER";
                            }
                        }
                    }
                    try (PreparedStatement lockSeat = conn.prepareStatement(
                            "SELECT id FROM show_seats WHERE show_id = ? AND seat_id = ? ORDER BY show_id ASC, seat_id ASC FOR UPDATE")) {
                        lockSeat.setLong(1, show.showId());
                        lockSeat.setLong(2, show.seatIds().get(0));
                        lockSeat.executeQuery().close();
                    }
                    Long payId = null;
                    try (PreparedStatement insPay = conn.prepareStatement(
                            "INSERT INTO payments (booking_id, idempotency_key, payment_mode, provider_code, amount, payment_method, payment_status, transaction_ref, paid_at) VALUES (?, ?, 'MOCK', 'MOCK_GATEWAY', ?, 'UPI', 'PENDING', ?, NULL) RETURNING id")) {
                        insPay.setLong(1, hold.bookingId());
                        insPay.setObject(2, UUID.randomUUID());
                        insPay.setBigDecimal(3, hold.totalPrice());
                        insPay.setString(4, "SIM-99-" + UUID.randomUUID().toString().substring(0, 8));
                        try (ResultSet prs = insPay.executeQuery()) {
                            prs.next();
                            payId = prs.getLong(1);
                        }
                    }
                    try (PreparedStatement upPay = conn.prepareStatement("UPDATE payments SET payment_status = 'SUCCESS', paid_at = NOW() WHERE id = ?")) {
                        upPay.setLong(1, payId);
                        upPay.executeUpdate();
                    }
                    try (PreparedStatement upBk = conn.prepareStatement("UPDATE bookings SET status = 'CONFIRMED', confirmed_at = NOW() WHERE id = ?")) {
                        upBk.setLong(1, hold.bookingId());
                        upBk.executeUpdate();
                    }
                    try (PreparedStatement upSeat = conn.prepareStatement(
                            "UPDATE show_seats SET status = 'BOOKED', held_by_user_id = NULL, hold_expires_at = NULL WHERE show_id = ? AND seat_id = ?")) {
                        upSeat.setLong(1, show.showId());
                        upSeat.setLong(2, show.seatIds().get(0));
                        upSeat.executeUpdate();
                    }
                    conn.commit();
                    return "CONFIRMED";
                }
            });

            Future<Integer> sweepFuture = pool.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return APP_JDBC.queryForList(
                        "SELECT * FROM fn_release_expired_holds(100) WHERE booking_id = ?",
                        hold.bookingId()
                ).size();
            });

            String payOutcome = payFuture.get(15, TimeUnit.SECONDS);
            int sweptRows = sweepFuture.get(15, TimeUnit.SECONDS);

            String finalBkStatus = APP_JDBC.queryForObject("SELECT status FROM bookings WHERE id = ?", String.class, hold.bookingId());
            String finalSeatStatus = APP_JDBC.queryForObject("SELECT status FROM show_seats WHERE show_id = ? AND seat_id = ?",
                    String.class, show.showId(), show.seatIds().get(0));

            if ("CONFIRMED".equals(payOutcome)) {
                assertThat(sweptRows).isZero();
                assertThat(finalBkStatus).isEqualTo("CONFIRMED");
                assertThat(finalSeatStatus).isEqualTo("BOOKED");
            } else {
                assertThat(sweptRows).isEqualTo(1);
                assertThat(finalBkStatus).isEqualTo("EXPIRED");
                assertThat(finalSeatStatus).isEqualTo("AVAILABLE");
            }
        }
    }

    @Test
    @DisplayName("Test #100: Cancel hold racing with two concurrent SKIP LOCKED sweeper instances yields consistent history")
    void test100_cancelHoldVsTwoConcurrentSweepers() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long userId = fx.createCustomer("c100");
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("c100", new BigDecimal("180.00"), 10);

        List<Long> bookingIds = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            FixtureBuilder.HoldFixture h = fx.createHoldBooking(userId, show, List.of(show.seatIds().get(i)),
                    BigDecimal.ZERO, null, Instant.now().minus(2, ChronoUnit.MINUTES));
            bookingIds.add(h.bookingId());
        }
        Long targetCancelBookingId = bookingIds.get(0);

        CyclicBarrier barrier = new CyclicBarrier(3);
        try (ExecutorService pool = Executors.newFixedThreadPool(3)) {
            Future<Integer> s1 = pool.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return APP_JDBC.queryForList("SELECT * FROM fn_release_expired_holds(50)").size();
            });
            Future<Integer> s2 = pool.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return APP_JDBC.queryForList("SELECT * FROM fn_release_expired_holds(50)").size();
            });
            Future<Boolean> cancelFuture = pool.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                try (Connection conn = APP_DS.getConnection()) {
                    conn.setAutoCommit(false);
                    try (PreparedStatement ps = conn.prepareStatement("SELECT status FROM bookings WHERE id = ? FOR UPDATE")) {
                        ps.setLong(1, targetCancelBookingId);
                        try (ResultSet rs = ps.executeQuery()) {
                            rs.next();
                            if (!"HOLD".equals(rs.getString("status"))) {
                                conn.rollback();
                                return false;
                            }
                        }
                    }
                    try (PreparedStatement ps = conn.prepareStatement(
                            "SELECT id FROM show_seats WHERE show_id = ? AND seat_id = ? ORDER BY show_id ASC, seat_id ASC FOR UPDATE")) {
                        ps.setLong(1, show.showId());
                        ps.setLong(2, show.seatIds().get(0));
                        ps.executeQuery().close();
                    }
                    try (PreparedStatement ps = conn.prepareStatement("UPDATE bookings SET status = 'CANCELLED', cancelled_at = NOW() WHERE id = ?")) {
                        ps.setLong(1, targetCancelBookingId);
                        ps.executeUpdate();
                    }
                    try (PreparedStatement ps = conn.prepareStatement(
                            "UPDATE show_seats SET status = 'AVAILABLE', held_by_user_id = NULL, hold_expires_at = NULL WHERE show_id = ? AND seat_id = ?")) {
                        ps.setLong(1, show.showId());
                        ps.setLong(2, show.seatIds().get(0));
                        ps.executeUpdate();
                    }
                    try (PreparedStatement ps = conn.prepareStatement(
                            "INSERT INTO booking_status_history (booking_id, old_status, new_status, reason) VALUES (?, 'HOLD', 'CANCELLED', 'Cancel hold')")) {
                        ps.setLong(1, targetCancelBookingId);
                        ps.executeUpdate();
                    }
                    conn.commit();
                    return true;
                }
            });

            s1.get(15, TimeUnit.SECONDS);
            s2.get(15, TimeUnit.SECONDS);
            cancelFuture.get(15, TimeUnit.SECONDS);

            for (Long bkId : bookingIds) {
                Integer histRows = APP_JDBC.queryForObject(
                        "SELECT count(*) FROM booking_status_history WHERE booking_id = ? AND old_status = 'HOLD'",
                        Integer.class, bkId
                );
                assertThat(histRows).as("exactly 1 leave-HOLD history row for booking %s", bkId).isEqualTo(1);
            }
        }
    }

    @Test
    @DisplayName("Test #101: Two parallel hold requests racing to reclaim an expired HOLD seat serialize via global lock order")
    void test101_twoConcurrentHoldsReclaimingExpiredSeatSerializeCleanly() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long oldUser = fx.createCustomer("old101");
        Long userA = fx.createCustomer("a101");
        Long userB = fx.createCustomer("b101");
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("c101", new BigDecimal("210.00"), 1);
        Long seatId = show.seatIds().get(0);

        FixtureBuilder.HoldFixture expiredHold = fx.createHoldBooking(oldUser, show, List.of(seatId),
                BigDecimal.ZERO, null, Instant.now().minus(2, ChronoUnit.MINUTES));

        CyclicBarrier barrier = new CyclicBarrier(2);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<Boolean> fA = pool.submit(reclaimAndHold(barrier, userA, show.showId(), seatId, expiredHold.bookingId()));
            Future<Boolean> fB = pool.submit(reclaimAndHold(barrier, userB, show.showId(), seatId, expiredHold.bookingId()));

            boolean winA = fA.get(15, TimeUnit.SECONDS);
            boolean winB = fB.get(15, TimeUnit.SECONDS);

            assertThat(winA ^ winB).isTrue();
            String oldStatus = APP_JDBC.queryForObject("SELECT status FROM bookings WHERE id = ?", String.class, expiredHold.bookingId());
            assertThat(oldStatus).isEqualTo("EXPIRED");
        }
    }

    @Test
    @DisplayName("10-Thread Concurrent Seat Hold Race: Exactly 1 winner and 9 losers without deadlock")
    void tenThreadConcurrentSeatHoldRaceSingleWinner() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("race10", new BigDecimal("200.00"), 1);
        Long seatId = show.seatIds().get(0);

        int threads = 10;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger winners = new AtomicInteger();

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                Long uid = fx.createCustomer("r" + i);
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(10, TimeUnit.SECONDS);
                    try (Connection conn = APP_DS.getConnection()) {
                        conn.setAutoCommit(false);
                        try (PreparedStatement ps = conn.prepareStatement(
                                "SELECT status FROM show_seats WHERE show_id = ? AND seat_id = ? FOR UPDATE")) {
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
                        Timestamp expires = Timestamp.from(Instant.now().plus(10, ChronoUnit.MINUTES));
                        try (PreparedStatement ps = conn.prepareStatement(
                                "UPDATE show_seats SET status = 'HOLD', held_by_user_id = ?, hold_expires_at = ?, version = version + 1 WHERE show_id = ? AND seat_id = ?")) {
                            ps.setLong(1, uid);
                            ps.setTimestamp(2, expires);
                            ps.setLong(3, show.showId());
                            ps.setLong(4, seatId);
                            ps.executeUpdate();
                        }
                        long newBkId;
                        try (PreparedStatement insBk = conn.prepareStatement(
                                "INSERT INTO bookings (booking_reference, user_id, show_id, ticket_subtotal, convenience_fee, discount_amount, total_price, status, idempotency_key, hold_expires_at) VALUES (?, ?, ?, 200.00, 20.00, 0.00, 220.00, 'HOLD', ?, ?) RETURNING id")) {
                            insBk.setString(1, "CP-R10-" + UUID.randomUUID().toString().substring(0, 8));
                            insBk.setLong(2, uid);
                            insBk.setLong(3, show.showId());
                            insBk.setObject(4, UUID.randomUUID());
                            insBk.setTimestamp(5, expires);
                            try (ResultSet brs = insBk.executeQuery()) {
                                brs.next();
                                newBkId = brs.getLong(1);
                            }
                        }
                        try (PreparedStatement insBs = conn.prepareStatement(
                                "INSERT INTO booking_seats (booking_id, show_id, seat_id, seat_price, seat_number_snapshot, seat_category_snapshot) VALUES (?, ?, ?, 200.00, 'A1', 'NORMAL')")) {
                            insBs.setLong(1, newBkId);
                            insBs.setLong(2, show.showId());
                            insBs.setLong(3, seatId);
                            insBs.executeUpdate();
                        }
                        conn.commit();
                        winners.incrementAndGet();
                    }
                    return null;
                }));
            }

            ready.await(10, TimeUnit.SECONDS);
            start.countDown();
            for (Future<?> f : futures) {
                f.get(15, TimeUnit.SECONDS);
            }
            assertThat(winners.get()).isEqualTo(1);
        }
    }

    private Callable<Boolean> reclaimAndHold(CyclicBarrier barrier, Long newUserId, Long showId, Long seatId, Long expiredBookingId) {
        return () -> {
            barrier.await(10, TimeUnit.SECONDS);
            try (Connection conn = APP_DS.getConnection()) {
                conn.setAutoCommit(false);
                // Global lock order: lock candidate expired booking first
                try (PreparedStatement lockOld = conn.prepareStatement("SELECT status, hold_expires_at FROM bookings WHERE id = ? FOR UPDATE")) {
                    lockOld.setLong(1, expiredBookingId);
                    try (ResultSet rs = lockOld.executeQuery()) {
                        rs.next();
                        if ("HOLD".equals(rs.getString("status")) && rs.getTimestamp("hold_expires_at").toInstant().isBefore(Instant.now())) {
                            try (PreparedStatement expOld = conn.prepareStatement("UPDATE bookings SET status = 'EXPIRED', version = version + 1 WHERE id = ?")) {
                                expOld.setLong(1, expiredBookingId);
                                expOld.executeUpdate();
                            }
                            try (PreparedStatement relSeat = conn.prepareStatement(
                                    "UPDATE show_seats SET status = 'AVAILABLE', held_by_user_id = NULL, hold_expires_at = NULL WHERE show_id = ? AND seat_id = ?")) {
                                relSeat.setLong(1, showId);
                                relSeat.setLong(2, seatId);
                                relSeat.executeUpdate();
                            }
                        }
                    }
                }

                // Lock show_seats ascending & claim only if AVAILABLE
                try (PreparedStatement lockSeat = conn.prepareStatement(
                        "SELECT status FROM show_seats WHERE show_id = ? AND seat_id = ? FOR UPDATE")) {
                    lockSeat.setLong(1, showId);
                    lockSeat.setLong(2, seatId);
                    try (ResultSet rs = lockSeat.executeQuery()) {
                        rs.next();
                        if (!"AVAILABLE".equals(rs.getString("status"))) {
                            conn.rollback();
                            return false;
                        }
                    }
                }
                Timestamp expires = Timestamp.from(Instant.now().plus(10, ChronoUnit.MINUTES));
                try (PreparedStatement holdSeat = conn.prepareStatement(
                        "UPDATE show_seats SET status = 'HOLD', held_by_user_id = ?, hold_expires_at = ?, version = version + 1 WHERE show_id = ? AND seat_id = ?")) {
                    holdSeat.setLong(1, newUserId);
                    holdSeat.setTimestamp(2, expires);
                    holdSeat.setLong(3, showId);
                    holdSeat.setLong(4, seatId);
                    holdSeat.executeUpdate();
                }
                long newBkId;
                try (PreparedStatement insBk = conn.prepareStatement(
                        "INSERT INTO bookings (booking_reference, user_id, show_id, ticket_subtotal, convenience_fee, discount_amount, total_price, status, idempotency_key, hold_expires_at) VALUES (?, ?, ?, 210.00, 21.00, 0.00, 231.00, 'HOLD', ?, ?) RETURNING id")) {
                    insBk.setString(1, "CP-101-" + UUID.randomUUID().toString().substring(0, 8));
                    insBk.setLong(2, newUserId);
                    insBk.setLong(3, showId);
                    insBk.setObject(4, UUID.randomUUID());
                    insBk.setTimestamp(5, expires);
                    try (ResultSet brs = insBk.executeQuery()) {
                        brs.next();
                        newBkId = brs.getLong(1);
                    }
                }
                try (PreparedStatement insBs = conn.prepareStatement(
                        "INSERT INTO booking_seats (booking_id, show_id, seat_id, seat_price, seat_number_snapshot, seat_category_snapshot) VALUES (?, ?, ?, 210.00, 'A1', 'NORMAL')")) {
                    insBs.setLong(1, newBkId);
                    insBs.setLong(2, showId);
                    insBs.setLong(3, seatId);
                    insBs.executeUpdate();
                }
                conn.commit();
                return true;
            }
        };
    }
}
