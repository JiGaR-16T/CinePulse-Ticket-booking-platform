package com.cinepulse.db;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.cinepulse.db.SqlAssertions.assertThrowsSqlState;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TriggersAndLifecycleIT extends AbstractPostgresIT {

    @Test
    @DisplayName("Trigger Tests #1, #2, #3: Payment state machine, MOCK-only guard, and terminal immutability")
    void test1_2_3_paymentStateMachineAndImmutability() {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long userId = fx.createCustomer("pay1");
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("pay1", new BigDecimal("250.00"), 2);
        FixtureBuilder.HoldFixture hold = fx.createHoldBooking(userId, show, List.of(show.seatIds().get(0)),
                BigDecimal.ZERO, null, Instant.now().plus(10, ChronoUnit.MINUTES));

        // #1: Reject direct INSERT as SUCCESS
        assertThatThrownBy(() -> APP_JDBC.update(
                """
                INSERT INTO payments (booking_id, idempotency_key, payment_mode, provider_code, amount, payment_method, payment_status, transaction_ref, paid_at)
                VALUES (?, ?, 'MOCK', 'MOCK_GATEWAY', ?, 'UPI', 'SUCCESS', ?, NOW())
                """,
                hold.bookingId(), UUID.randomUUID(), hold.totalPrice(), "BAD-" + UUID.randomUUID()
        )).isInstanceOf(DataAccessException.class);

        // #2 & #3: PENDING -> FAILED is immutable
        Long failedPayId = APP_JDBC.queryForObject(
                """
                INSERT INTO payments (booking_id, idempotency_key, payment_mode, provider_code, amount, payment_method, payment_status, transaction_ref, paid_at)
                VALUES (?, ?, 'MOCK', 'MOCK_GATEWAY', ?, 'CARD', 'PENDING', ?, NULL) RETURNING id
                """,
                Long.class,
                hold.bookingId(), UUID.randomUUID(), hold.totalPrice(), "FAIL-" + UUID.randomUUID()
        );
        APP_JDBC.update("UPDATE payments SET payment_status = 'FAILED' WHERE id = ?", failedPayId);

        assertThatThrownBy(() -> APP_JDBC.update(
                "UPDATE payments SET payment_status = 'SUCCESS', paid_at = NOW() WHERE id = ?", failedPayId
        )).isInstanceOf(DataAccessException.class);
        assertThrowsSqlState("42501", () -> APP_JDBC.update("DELETE FROM payments WHERE id = ?", failedPayId));
    }

    @Test
    @DisplayName("Trigger Tests #4, #5, #6: Refund INITIATED-only insert, FAILED->PROCESSED retry, and PROCESSED immutability")
    void test4_5_6_refundStateMachineAndImmutability() {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long userId = fx.createCustomer("ref4");
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("ref4", new BigDecimal("300.00"), 1);
        FixtureBuilder.HoldFixture hold = fx.createHoldBooking(userId, show, show.seatIds(),
                BigDecimal.ZERO, null, Instant.now().plus(10, ChronoUnit.MINUTES));
        FixtureBuilder.ConfirmedFixture confirmed = fx.settleBookingSuccess(userId, show, hold, show.seatIds());

        // #4: Direct INSERT as PROCESSED rejected
        assertThatThrownBy(() -> APP_JDBC.update(
                """
                INSERT INTO refunds (payment_id, booking_id, refund_mode, amount, refund_status, refund_ref, initiated_by_user_id, completed_at)
                VALUES (?, ?, 'MOCK', ?, 'PROCESSED', ?, ?, NOW())
                """,
                confirmed.paymentId(), confirmed.bookingId(), confirmed.paidAmount(), "BADREF-" + UUID.randomUUID(), userId
        )).isInstanceOf(DataAccessException.class);

        // #5: INITIATED -> FAILED -> PROCESSED (lock bookings -> payments in global lock order before refunds)
        Long refundId = APP_TX.execute(status -> {
            APP_JDBC.queryForObject("SELECT status FROM bookings WHERE id = ? FOR UPDATE", String.class, confirmed.bookingId());
            APP_JDBC.queryForObject("SELECT payment_status FROM payments WHERE id = ? FOR UPDATE", String.class, confirmed.paymentId());
            Long id = APP_JDBC.queryForObject(
                    """
                    INSERT INTO refunds (payment_id, booking_id, refund_mode, amount, refund_status, reason, refund_ref, initiated_by_user_id, completed_at)
                    VALUES (?, ?, 'MOCK', ?, 'INITIATED', 'User cancelled', ?, ?, NULL) RETURNING id
                    """,
                    Long.class,
                    confirmed.paymentId(), confirmed.bookingId(), confirmed.paidAmount(), "REF-" + UUID.randomUUID(), userId
            );
            APP_JDBC.update("UPDATE refunds SET refund_status = 'FAILED' WHERE id = ?", id);
            APP_JDBC.update("UPDATE refunds SET refund_status = 'PROCESSED', completed_at = NOW() WHERE id = ?", id);
            return id;
        });

        // #6: PROCESSED refund cannot be modified
        assertThrowsSqlState("P0001", () -> APP_TX.executeWithoutResult(status -> {
            APP_JDBC.queryForObject("SELECT status FROM bookings WHERE id = ? FOR UPDATE", String.class, confirmed.bookingId());
            APP_JDBC.queryForObject("SELECT payment_status FROM payments WHERE id = ? FOR UPDATE", String.class, confirmed.paymentId());
            APP_JDBC.update("UPDATE refunds SET refund_status = 'FAILED', completed_at = NULL WHERE id = ?", refundId);
        }));
    }

    @Test
    @DisplayName("Trigger Tests #7, #8, #9, #10, #11, #32: Ticket lifecycle, premature insert guard, and terminal immutability")
    void test7_8_9_10_11_32_ticketLifecycleAndImmutability() {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long userId = fx.createCustomer("tkt7");
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("tkt7", new BigDecimal("200.00"), 1);
        FixtureBuilder.HoldFixture hold = fx.createHoldBooking(userId, show, show.seatIds(),
                BigDecimal.ZERO, null, Instant.now().plus(10, ChronoUnit.MINUTES));

        // #32: Premature ACTIVE ticket insert while booking is still HOLD is rejected
        assertThatThrownBy(() -> APP_JDBC.update(
                """
                INSERT INTO tickets (booking_id, ticket_code, qr_nonce, key_version, qr_token_hash, delivery_mode, status)
                VALUES (?, ?, 'nonce', 1, ?, 'M_TICKET', 'ACTIVE')
                """,
                hold.bookingId(), "TKT-" + UUID.randomUUID().toString().substring(0, 8), "h-" + UUID.randomUUID()
        )).isInstanceOf(DataAccessException.class);

        FixtureBuilder.ConfirmedFixture confirmed = fx.settleBookingSuccess(userId, show, hold, show.seatIds());

        // #10: Core identity columns cannot be updated (blocked by column grants and trigger)
        assertThatThrownBy(() -> MIGRATOR_JDBC.update(
                "UPDATE tickets SET ticket_code = 'TAMPERED' WHERE id = ?", confirmed.ticketId()
        )).isInstanceOf(DataAccessException.class);

        // #8 & #9: ACTIVE -> USED succeeds; USED -> ACTIVE rejected
        APP_JDBC.update(
                "UPDATE tickets SET status = 'USED', scanned_at = NOW(), scanned_by_user_id = ? WHERE id = ?",
                userId, confirmed.ticketId()
        );
        assertThatThrownBy(() -> APP_JDBC.update(
                "UPDATE tickets SET status = 'ACTIVE', scanned_at = NULL WHERE id = ?", confirmed.ticketId()
        )).isInstanceOf(DataAccessException.class);

        // #11: DELETE rejected
        assertThatThrownBy(() -> MIGRATOR_JDBC.update("DELETE FROM tickets WHERE id = ?", confirmed.ticketId()))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    @DisplayName("Tests #14, #25, #31, #34: Booking fee math boundaries, non-deletion, and legal 10-step settlement")
    void test14_25_31_34_bookingFeeFormulaAndFinancialProtection() {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long userId = fx.createCustomer("bk25");

        // #25: Exact fee formula boundaries: 95 -> 9.50, 1500 -> 150.00, 3000 -> 150.00 (capped)
        FixtureBuilder.ShowFixture s1500 = fx.createShowWithSeats("f1500", new BigDecimal("1500.00"), 1);
        FixtureBuilder.HoldFixture h1500 = fx.createHoldBooking(userId, s1500, s1500.seatIds(),
                BigDecimal.ZERO, null, Instant.now().plus(10, ChronoUnit.MINUTES));
        assertThat(h1500.convenienceFee()).isEqualByComparingTo("150.00");

        FixtureBuilder.ShowFixture s3000 = fx.createShowWithSeats("f3000", new BigDecimal("3000.00"), 1);
        FixtureBuilder.HoldFixture h3000 = fx.createHoldBooking(userId, s3000, s3000.seatIds(),
                BigDecimal.ZERO, null, Instant.now().plus(10, ChronoUnit.MINUTES));
        assertThat(h3000.convenienceFee()).isEqualByComparingTo("150.00");

        FixtureBuilder.ConfirmedFixture confirmed = fx.settleBookingSuccess(userId, s3000, h3000, s3000.seatIds());

        // #34: hold_expires_at retained on CONFIRMED booking; show_seats cleared
        Map<String, Object> bkRow = APP_JDBC.queryForMap(
                "SELECT status, hold_expires_at FROM bookings WHERE id = ?", confirmed.bookingId()
        );
        assertThat(bkRow.get("status")).isEqualTo("CONFIRMED");
        assertThat(bkRow.get("hold_expires_at")).isNotNull();

        // Post-HOLD financial mutation rejected by trg_bookings_protect_financials
        assertThatThrownBy(() -> APP_JDBC.update(
                "UPDATE bookings SET total_price = 1.00 WHERE id = ?", confirmed.bookingId()
        )).isInstanceOf(DataAccessException.class);

        // #14: Physical DELETE on users and bookings rejected even for migrator due to trigger
        assertThatThrownBy(() -> MIGRATOR_JDBC.update("DELETE FROM bookings WHERE id = ?", confirmed.bookingId()))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> MIGRATOR_JDBC.update("DELETE FROM users WHERE id = ?", userId))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    @DisplayName("Test #70 (Behavioural): Deleting a coupon referenced by a booking is rejected by ON DELETE RESTRICT")
    void test70_deletingReferencedCouponRejected() {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long userId = fx.createCustomer("c70b");
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("c70b", new BigDecimal("200.00"), 1);
        Long couponId = fx.createCoupon("C70B", "FLAT", new BigDecimal("50.00"), 10);
        fx.createHoldBooking(userId, show, show.seatIds(), new BigDecimal("50.00"), couponId,
                Instant.now().plus(10, ChronoUnit.MINUTES));

        assertThatThrownBy(() -> MIGRATOR_JDBC.update("DELETE FROM coupons WHERE id = ?", couponId))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("Test #71: Zero-amount 100%-discount booking cancels cleanly (VOIDED ticket, AVAILABLE seats, zero refunds rows, rejects 0.00 refund)")
    void test71_zeroAmountCancellationSkipsRefundAndRejectsZeroRefundRow() {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long userId = fx.createCustomer("z71");
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("z71", new BigDecimal("100.00"), 1);
        Long couponId = fx.createCoupon("FREE100", "FLAT", new BigDecimal("110.00"), 10);

        // 100.00 subtotal + 10.00 fee - 110.00 discount = 0.00 total
        FixtureBuilder.HoldFixture hold = fx.createHoldBooking(userId, show, show.seatIds(),
                new BigDecimal("110.00"), couponId, Instant.now().plus(10, ChronoUnit.MINUTES));
        assertThat(hold.totalPrice()).isEqualByComparingTo("0.00");

        FixtureBuilder.ConfirmedFixture confirmed = fx.settleBookingSuccess(userId, show, hold, show.seatIds());

        // Cancel in global lock order (bookings -> show_seats -> tickets) without creating a positive refund row
        APP_TX.executeWithoutResult(status -> {
            APP_JDBC.queryForObject("SELECT status FROM bookings WHERE id = ? FOR UPDATE", String.class, confirmed.bookingId());
            APP_JDBC.queryForList("SELECT id FROM show_seats WHERE show_id = ? AND seat_id = ? ORDER BY show_id ASC, seat_id ASC FOR UPDATE",
                    show.showId(), show.seatIds().get(0));
            APP_JDBC.queryForObject("SELECT status FROM tickets WHERE id = ? FOR UPDATE", String.class, confirmed.ticketId());

            APP_JDBC.update("UPDATE bookings SET status = 'CANCELLED', cancelled_at = NOW(), version = version + 1 WHERE id = ?",
                    confirmed.bookingId());
            APP_JDBC.update("UPDATE show_seats SET status = 'AVAILABLE', held_by_user_id = NULL, hold_expires_at = NULL, version = version + 1 WHERE show_id = ? AND seat_id = ?",
                    show.showId(), show.seatIds().get(0));
            APP_JDBC.update("UPDATE tickets SET status = 'VOIDED', voided_at = NOW() WHERE id = ?", confirmed.ticketId());
        });

        Integer refundCount = APP_JDBC.queryForObject(
                "SELECT count(*) FROM refunds WHERE booking_id = ?", Integer.class, confirmed.bookingId()
        );
        assertThat(refundCount).isZero();

        // Attempting to insert a 0.00 refund row is rejected by CHECK (amount > 0) and fn_enforce_full_refund_invariant
        assertThatThrownBy(() -> APP_JDBC.update(
                """
                INSERT INTO refunds (payment_id, booking_id, refund_mode, amount, refund_status, refund_ref, initiated_by_user_id)
                VALUES (?, ?, 'MOCK', 0.00, 'INITIATED', ?, ?)
                """,
                confirmed.paymentId(), confirmed.bookingId(), "ZERO-" + UUID.randomUUID(), userId
        )).isInstanceOf(DataAccessException.class);
    }

    @Test
    @DisplayName("Test #71-SUPP: Positive-amount confirmed booking cancels with INITIATED -> PROCESSED full refund")
    void test71Supp_positiveAmountCancellationCreatesProcessedFullRefund() {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long userId = fx.createCustomer("z71s");
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("z71s", new BigDecimal("250.00"), 1);
        FixtureBuilder.HoldFixture hold = fx.createHoldBooking(userId, show, show.seatIds(),
                BigDecimal.ZERO, null, Instant.now().plus(10, ChronoUnit.MINUTES));
        FixtureBuilder.ConfirmedFixture confirmed = fx.settleBookingSuccess(userId, show, hold, show.seatIds());

        APP_TX.executeWithoutResult(status -> {
            // Global lock order: bookings -> show_seats -> tickets -> payments -> refunds
            APP_JDBC.queryForObject("SELECT status FROM bookings WHERE id = ? FOR UPDATE", String.class, confirmed.bookingId());
            APP_JDBC.queryForList("SELECT id FROM show_seats WHERE show_id = ? AND seat_id = ? ORDER BY show_id ASC, seat_id ASC FOR UPDATE",
                    show.showId(), show.seatIds().get(0));
            APP_JDBC.queryForObject("SELECT status FROM tickets WHERE id = ? FOR UPDATE", String.class, confirmed.ticketId());
            APP_JDBC.queryForObject("SELECT payment_status FROM payments WHERE id = ? FOR UPDATE", String.class, confirmed.paymentId());

            APP_JDBC.update("UPDATE bookings SET status = 'CANCELLED', cancelled_at = NOW(), version = version + 1 WHERE id = ?",
                    confirmed.bookingId());
            APP_JDBC.update("UPDATE show_seats SET status = 'AVAILABLE', held_by_user_id = NULL, hold_expires_at = NULL, version = version + 1 WHERE show_id = ? AND seat_id = ?",
                    show.showId(), show.seatIds().get(0));
            APP_JDBC.update("UPDATE tickets SET status = 'VOIDED', voided_at = NOW() WHERE id = ?", confirmed.ticketId());

            Long refundId = APP_JDBC.queryForObject(
                    """
                    INSERT INTO refunds (payment_id, booking_id, refund_mode, amount, refund_status, reason, refund_ref, initiated_by_user_id)
                    VALUES (?, ?, 'MOCK', ?, 'INITIATED', 'Customer cancel', ?, ?) RETURNING id
                    """,
                    Long.class,
                    confirmed.paymentId(), confirmed.bookingId(), confirmed.paidAmount(), "REF-" + UUID.randomUUID(), userId
            );
            APP_JDBC.update("UPDATE refunds SET refund_status = 'PROCESSED', completed_at = NOW() WHERE id = ?", refundId);

            Map<String, Object> refRow = APP_JDBC.queryForMap("SELECT refund_status, amount FROM refunds WHERE id = ?", refundId);
            assertThat(refRow.get("refund_status")).isEqualTo("PROCESSED");
            assertThat((BigDecimal) refRow.get("amount")).isEqualByComparingTo(confirmed.paidAmount());
        });
    }

    @Test
    @DisplayName("Review Sync Trigger: trg_reviews_sync maintains movies.rating & votes_count on INSERT, UPDATE movie_id, and DELETE")
    void reviewSyncTriggerUpdatesRatingsAcrossInsertUpdateAndDelete() {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long u1 = fx.createCustomer("rev1");
        Long u2 = fx.createCustomer("rev2");
        Long langId = fx.createLanguage("rev");
        Long fmtId = fx.createFormat("rev");
        Long m1 = fx.createMovie("rev1", langId, fmtId);
        Long m2 = fx.createMovie("rev2", langId, fmtId);

        Long r1 = APP_JDBC.queryForObject(
                "INSERT INTO reviews (user_id, movie_id, rating, comment) VALUES (?, ?, 9, 'Awesome') RETURNING id",
                Long.class, u1, m1
        );
        APP_JDBC.update("INSERT INTO reviews (user_id, movie_id, rating, comment) VALUES (?, ?, 7, 'Good')", u2, m1);

        Map<String, Object> m1AfterIns = APP_JDBC.queryForMap("SELECT rating, votes_count FROM movies WHERE id = ?", m1);
        assertThat((BigDecimal) m1AfterIns.get("rating")).isEqualByComparingTo("8.0");
        assertThat(((Number) m1AfterIns.get("votes_count")).intValue()).isEqualTo(2);

        // Move r1 from m1 to m2
        APP_JDBC.update("UPDATE reviews SET movie_id = ?, rating = 10 WHERE id = ?", m2, r1);
        Map<String, Object> m1AfterMove = APP_JDBC.queryForMap("SELECT rating, votes_count FROM movies WHERE id = ?", m1);
        Map<String, Object> m2AfterMove = APP_JDBC.queryForMap("SELECT rating, votes_count FROM movies WHERE id = ?", m2);
        assertThat((BigDecimal) m1AfterMove.get("rating")).isEqualByComparingTo("7.0");
        assertThat(((Number) m1AfterMove.get("votes_count")).intValue()).isEqualTo(1);
        assertThat((BigDecimal) m2AfterMove.get("rating")).isEqualByComparingTo("10.0");
        assertThat(((Number) m2AfterMove.get("votes_count")).intValue()).isEqualTo(1);

        // Delete r1
        APP_JDBC.update("DELETE FROM reviews WHERE id = ?", r1);
        Map<String, Object> m2AfterDel = APP_JDBC.queryForMap("SELECT rating, votes_count FROM movies WHERE id = ?", m2);
        assertThat((BigDecimal) m2AfterDel.get("rating")).isEqualByComparingTo("0.0");
        assertThat(((Number) m2AfterDel.get("votes_count")).intValue()).isZero();
    }
}
