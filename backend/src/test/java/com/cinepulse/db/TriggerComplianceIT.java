package com.cinepulse.db;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class TriggerComplianceIT extends AbstractDevSeedIT {

    @Test
    void allSeededScenariosExistInExpectedStatesAndPassIntegritySelfChecks() {
        // Verify scenarios (a)-(f) exist in exact final states with status history
        Map<String, String> expectedStatuses = Map.of(
                "CP-DEMO-CONF-A01", "CONFIRMED",
                "CP-DEMO-CONF-B02", "CONFIRMED",
                "CP-DEMO-FAIL-C01", "FAILED",
                "CP-DEMO-CANC-C02", "CANCELLED",
                "CP-DEMO-TOUT-C03", "EXPIRED",
                "CP-DEMO-VOID-D01", "CANCELLED",
                "CP-DEMO-ZERO-E01", "CONFIRMED",
                "CP-DEMO-EXPD-F01", "EXPIRED"
        );
        for (var entry : expectedStatuses.entrySet()) {
            String status = DEV_APP_JDBC.queryForObject(
                    "SELECT status FROM public.bookings WHERE booking_reference = ?",
                    String.class,
                    entry.getKey()
            );
            assertThat(status).as("Booking %s status", entry.getKey()).isEqualTo(entry.getValue());

            Integer historyCount = DEV_APP_JDBC.queryForObject(
                    """
                    SELECT COUNT(*)
                    FROM public.booking_status_history h
                    INNER JOIN public.bookings b ON b.id = h.booking_id
                    WHERE b.booking_reference = ?
                    """,
                    Integer.class,
                    entry.getKey()
            );
            assertThat(historyCount).as("History rows for %s", entry.getKey()).isGreaterThanOrEqualTo(2);
        }

        // Integrity self-check 1: BOOKED show_seats belong to exactly 1 CONFIRMED booking
        Integer badBookedSeats = DEV_APP_JDBC.queryForObject(
                """
                SELECT COUNT(*)
                FROM public.show_seats ss
                WHERE ss.status = 'BOOKED'
                  AND (
                      SELECT COUNT(*)
                      FROM public.booking_seats bs
                      INNER JOIN public.bookings b ON b.id = bs.booking_id AND b.show_id = bs.show_id
                      WHERE bs.show_id = ss.show_id AND bs.seat_id = ss.seat_id AND b.status = 'CONFIRMED'
                  ) <> 1
                """,
                Integer.class
        );
        assertThat(badBookedSeats).isZero();

        // Integrity self-check 2: AVAILABLE show_seats have zero HOLD or CONFIRMED bookings
        Integer badAvailableSeats = DEV_APP_JDBC.queryForObject(
                """
                SELECT COUNT(*)
                FROM public.show_seats ss
                WHERE ss.status = 'AVAILABLE'
                  AND EXISTS (
                      SELECT 1
                      FROM public.booking_seats bs
                      INNER JOIN public.bookings b ON b.id = bs.booking_id AND b.show_id = bs.show_id
                      WHERE bs.show_id = ss.show_id AND bs.seat_id = ss.seat_id AND b.status IN ('HOLD', 'CONFIRMED')
                  )
                """,
                Integer.class
        );
        assertThat(badAvailableSeats).isZero();

        // Integrity self-check 3: Coupon ledger parity coupons.used_count == COUNT(coupon_usage)
        Integer couponLedgerMismatches = DEV_APP_JDBC.queryForObject(
                """
                SELECT COUNT(*)
                FROM public.coupons c
                LEFT JOIN (
                    SELECT coupon_id, COUNT(*) AS actual_uses
                    FROM public.coupon_usage
                    GROUP BY coupon_id
                ) cu ON cu.coupon_id = c.id
                WHERE c.used_count <> COALESCE(cu.actual_uses, 0)
                """,
                Integer.class
        );
        assertThat(couponLedgerMismatches).isZero();

        // Integrity self-check 4: PROCESSED refund equals collected SUCCESS payment amount; zero refunds on Rs 0.00
        Integer refundAmountMismatches = DEV_APP_JDBC.queryForObject(
                """
                SELECT COUNT(*)
                FROM public.refunds r
                INNER JOIN public.payments p ON p.id = r.payment_id AND p.booking_id = r.booking_id
                WHERE r.amount <> p.amount
                   OR r.refund_mode <> 'MOCK'
                   OR (r.refund_status = 'PROCESSED' AND r.completed_at IS NULL)
                """,
                Integer.class
        );
        assertThat(refundAmountMismatches).isZero();

        BigDecimal voidRefund = DEV_APP_JDBC.queryForObject(
                """
                SELECT r.amount
                FROM public.refunds r
                INNER JOIN public.bookings b ON b.id = r.booking_id
                WHERE b.booking_reference = 'CP-DEMO-VOID-D01'
                """,
                BigDecimal.class
        );
        assertThat(voidRefund).isEqualByComparingTo(new BigDecimal("550.00"));

        // Integrity self-check 5: paid_at strictly set iff payment_status = 'SUCCESS'
        Integer badPaidAt = DEV_APP_JDBC.queryForObject(
                """
                SELECT COUNT(*)
                FROM public.payments
                WHERE (payment_status = 'SUCCESS' AND paid_at IS NULL)
                   OR (payment_status <> 'SUCCESS' AND paid_at IS NOT NULL)
                   OR payment_mode <> 'MOCK'
                   OR provider_code <> 'MOCK_GATEWAY'
                """,
                Integer.class
        );
        assertThat(badPaidAt).isZero();

        // Scenario (g) notification monitor sample rows exist cleanly
        Integer monitorSamples = DEV_APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.notifications WHERE idempotency_key LIKE 'DEMO-WA-SAMPLE-%'",
                Integer.class
        );
        assertThat(monitorSamples).isEqualTo(4);
    }
}
