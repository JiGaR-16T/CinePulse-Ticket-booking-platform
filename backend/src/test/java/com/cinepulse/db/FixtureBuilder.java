package com.cinepulse.db;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Legal-transition test fixture builder for Prompt #4 and Prompt #5 database tests.
 * Wraps multi-table transitions in atomic transactions so deferred Section 8.8 constraint
 * triggers pass cleanly at COMMIT.
 */
public final class FixtureBuilder {

    public static final String VALID_BCRYPT_12_HASH =
            "$2a$12$R9h/cIPz0gi.URNNX3kh2OPST9/PgBkqquzi.Ss7KIUgO2t0jWMUW";

    private final JdbcTemplate migratorJdbc;
    private final JdbcTemplate appJdbc;
    private final TransactionTemplate appTx;

    public FixtureBuilder(JdbcTemplate migratorJdbc, JdbcTemplate appJdbc) {
        this.migratorJdbc = migratorJdbc;
        this.appJdbc = appJdbc;
        DataSource ds = appJdbc.getDataSource();
        if (ds == null) {
            throw new IllegalStateException("appJdbc DataSource must not be null");
        }
        this.appTx = new TransactionTemplate(new JdbcTransactionManager(ds));
    }

    public Long createCustomer(String tag) {
        String email = "cust-" + tag + "-" + shortUuid() + "@cinepulse.local";
        Long userId = appJdbc.queryForObject(
                "SELECT user_id FROM fn_register_customer(?, ?, ?, ?)",
                Long.class,
                "Customer " + tag,
                email,
                VALID_BCRYPT_12_HASH,
                "+919876543210"
        );
        appJdbc.update(
                """
                UPDATE public.users
                SET whatsapp_number = '+919876543210',
                    whatsapp_opt_in = TRUE,
                    whatsapp_opted_in_at = NOW(),
                    whatsapp_consent_source = 'REGISTRATION'
                WHERE id = ?
                """,
                userId
        );
        return userId;
    }

    public Long createAdmin(String tag) {
        String email = "admin-" + tag + "-" + shortUuid() + "@cinepulse.local";
        Long adminRoleId = migratorJdbc.queryForObject("SELECT id FROM roles WHERE name = 'ADMIN'", Long.class);
        return migratorJdbc.queryForObject(
                """
                INSERT INTO users (role_id, name, email, password, is_active, authz_version)
                VALUES (?, ?, ?, ?, TRUE, 1)
                RETURNING id
                """,
                Long.class,
                adminRoleId,
                "Admin " + tag,
                email,
                VALID_BCRYPT_12_HASH
        );
    }

    public Long createCity(String tag) {
        return migratorJdbc.queryForObject(
                "INSERT INTO cities (name, state, is_popular) VALUES (?, 'MH', TRUE) RETURNING id",
                Long.class,
                "City-" + tag + "-" + shortUuid()
        );
    }

    public Long createLanguage(String tag) {
        String s = shortUuid();
        return migratorJdbc.queryForObject(
                "INSERT INTO languages (code, name) VALUES (?, ?) RETURNING id",
                Long.class,
                ("L" + s).substring(0, 8),
                "Lang-" + tag + "-" + s
        );
    }

    public Long createFormat(String tag) {
        String s = shortUuid();
        return migratorJdbc.queryForObject(
                "INSERT INTO formats (code, name) VALUES (?, ?) RETURNING id",
                Long.class,
                ("F" + s).substring(0, 8),
                "Fmt-" + tag + "-" + s
        );
    }

    public Long createMovie(String tag, Long languageId, Long formatId) {
        Long movieId = migratorJdbc.queryForObject(
                "INSERT INTO movies (title, duration_minutes, release_date) VALUES (?, 120, ?) RETURNING id",
                Long.class,
                "Movie-" + tag + "-" + shortUuid(),
                LocalDate.now()
        );
        migratorJdbc.update("INSERT INTO movie_languages (movie_id, language_id) VALUES (?, ?)", movieId, languageId);
        migratorJdbc.update("INSERT INTO movie_formats (movie_id, format_id) VALUES (?, ?)", movieId, formatId);
        return movieId;
    }

    public Long createTheater(Long cityId, String tag, boolean allowsCancellation) {
        return migratorJdbc.queryForObject(
                "INSERT INTO theaters (city_id, name, address, allows_cancellation) VALUES (?, ?, '100 Cinema Rd', ?) RETURNING id",
                Long.class,
                cityId,
                "Theater-" + tag + "-" + shortUuid(),
                allowsCancellation
        );
    }

    public Long createScreen(Long theaterId, Long formatId, String tag, int totalSeats) {
        Long screenId = migratorJdbc.queryForObject(
                "INSERT INTO screens (theater_id, name, total_seats) VALUES (?, ?, ?) RETURNING id",
                Long.class,
                theaterId,
                "Audi-" + tag + "-" + shortUuid(),
                totalSeats
        );
        migratorJdbc.update("INSERT INTO screen_formats (screen_id, format_id) VALUES (?, ?)", screenId, formatId);
        return screenId;
    }

    public Long createSeatCategory(String tag, BigDecimal multiplier) {
        return migratorJdbc.queryForObject(
                "INSERT INTO seat_categories (name, default_multiplier) VALUES (?, ?) RETURNING id",
                Long.class,
                "Cat-" + tag + "-" + shortUuid(),
                multiplier
        );
    }

    public List<Long> createSeats(Long screenId, Long categoryId, int count) {
        List<Long> seatIds = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            String num = "A" + i;
            Long seatId = migratorJdbc.queryForObject(
                    "INSERT INTO seats (screen_id, seat_category_id, seat_number, seat_row, seat_col) VALUES (?, ?, ?, 'A', ?) RETURNING id",
                    Long.class,
                    screenId, categoryId, num, i
            );
            seatIds.add(seatId);
        }
        return seatIds;
    }

    public ShowFixture createShowWithSeats(String tag, BigDecimal seatPrice, int seatCount) {
        Long cityId = createCity(tag);
        Long langId = createLanguage(tag);
        Long fmtId = createFormat(tag);
        Long movieId = createMovie(tag, langId, fmtId);
        Long theaterId = createTheater(cityId, tag, true);
        Long screenId = createScreen(theaterId, fmtId, tag, seatCount);
        Long catId = createSeatCategory(tag, new BigDecimal("1.00"));
        List<Long> seatIds = createSeats(screenId, catId, seatCount);

        Instant start = Instant.now().plus(2, ChronoUnit.DAYS);
        Instant end = start.plus(2, ChronoUnit.HOURS);
        Instant cleaningEnd = end.plus(20, ChronoUnit.MINUTES);

        Long showId = migratorJdbc.queryForObject(
                """
                INSERT INTO shows (movie_id, screen_id, language_id, format_id, start_at, end_at, buffer_minutes, cleaning_end_at, base_price)
                VALUES (?, ?, ?, ?, ?, ?, 20, ?, ?)
                RETURNING id
                """,
                Long.class,
                movieId, screenId, langId, fmtId,
                Timestamp.from(start), Timestamp.from(end), Timestamp.from(cleaningEnd),
                seatPrice
        );

        for (Long seatId : seatIds) {
            migratorJdbc.update(
                    "INSERT INTO show_seats (show_id, seat_id, screen_id, price, status) VALUES (?, ?, ?, ?, 'AVAILABLE')",
                    showId, seatId, screenId, seatPrice
            );
        }
        return new ShowFixture(movieId, showId, screenId, seatIds, seatPrice);
    }

    public Long createCoupon(String codePrefix, String discountType, BigDecimal discountValue, int usageLimit) {
        return createCoupon(codePrefix, discountType, discountValue, usageLimit, 1);
    }

    public Long createCoupon(String codePrefix, String discountType, BigDecimal discountValue,
                             int usageLimit, int maxUsesPerUser) {
        Instant now = Instant.now();
        return migratorJdbc.queryForObject(
                """
                INSERT INTO coupons (code, description, discount_type, discount_value, valid_from, valid_until, usage_limit, used_count, max_uses_per_user)
                VALUES (?, 'Test coupon', ?, ?, ?, ?, ?, 0, ?)
                RETURNING id
                """,
                Long.class,
                codePrefix + "-" + shortUuid(),
                discountType,
                discountValue,
                Timestamp.from(now.minus(1, ChronoUnit.DAYS)),
                Timestamp.from(now.plus(7, ChronoUnit.DAYS)),
                usageLimit,
                maxUsesPerUser
        );
    }

    public HoldFixture createHoldBooking(Long userId, ShowFixture show, List<Long> seatIds,
                                         BigDecimal discountAmount, Long couponId, Instant holdExpiresAt) {
        return appTx.execute(status -> {
            BigDecimal subtotal = show.seatPrice().multiply(BigDecimal.valueOf(seatIds.size())).setScale(2, RoundingMode.HALF_UP);
            BigDecimal fee = subtotal.multiply(new BigDecimal("0.10")).setScale(2, RoundingMode.HALF_UP)
                    .min(new BigDecimal("150.00"));
            BigDecimal total = subtotal.add(fee).subtract(discountAmount).max(new BigDecimal("0.00"));
            UUID idempKey = UUID.randomUUID();

            for (Long seatId : seatIds.stream().sorted().toList()) {
                int updated = appJdbc.update(
                        """
                        UPDATE show_seats
                        SET status = 'HOLD', held_by_user_id = ?, hold_expires_at = ?, version = version + 1
                        WHERE show_id = ? AND seat_id = ? AND status = 'AVAILABLE'
                        """,
                        userId, Timestamp.from(holdExpiresAt), show.showId(), seatId
                );
                if (updated != 1) {
                    throw new IllegalStateException("Failed to hold seat " + seatId + " on show " + show.showId());
                }
            }

            Long bookingId = appJdbc.queryForObject(
                    """
                    INSERT INTO bookings (booking_reference, user_id, show_id, coupon_id, ticket_subtotal, convenience_fee, discount_amount, total_price, status, idempotency_key, hold_expires_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'HOLD', ?, ?)
                    RETURNING id
                    """,
                    Long.class,
                    "CP-" + shortUuid().toUpperCase(),
                    userId,
                    show.showId(),
                    couponId,
                    subtotal,
                    fee,
                    discountAmount,
                    total,
                    idempKey,
                    Timestamp.from(holdExpiresAt)
            );

            for (Long seatId : seatIds) {
                appJdbc.update(
                        """
                        INSERT INTO booking_seats (booking_id, show_id, seat_id, seat_price, seat_number_snapshot, seat_category_snapshot)
                        VALUES (?, ?, ?, ?, 'A1', 'NORMAL')
                        """,
                        bookingId, show.showId(), seatId, show.seatPrice()
                );
            }

            appJdbc.update(
                    "INSERT INTO booking_status_history (booking_id, old_status, new_status, reason) VALUES (?, NULL, 'HOLD', 'Initial hold')",
                    bookingId
            );

            return new HoldFixture(bookingId, idempKey, subtotal, fee, discountAmount, total);
        });
    }

    public ConfirmedFixture settleBookingSuccess(Long userId, ShowFixture show, HoldFixture hold, List<Long> seatIds) {
        return settleBookingSuccess(userId, show, hold, seatIds, null);
    }

    public ConfirmedFixture settleBookingSuccess(Long userId, ShowFixture show, HoldFixture hold,
                                                 List<Long> seatIds, Long couponId) {
        return appTx.execute(status -> {
            // Global lock order: bookings -> show_seats (show_id, seat_id ASC) -> coupons
            appJdbc.queryForObject("SELECT status FROM bookings WHERE id = ? FOR UPDATE", String.class, hold.bookingId());
            for (Long seatId : seatIds.stream().sorted().toList()) {
                appJdbc.queryForObject(
                        "SELECT id FROM show_seats WHERE show_id = ? AND seat_id = ? FOR UPDATE",
                        Long.class,
                        show.showId(),
                        seatId
                );
            }
            if (couponId != null) {
                appJdbc.queryForObject("SELECT id FROM coupons WHERE id = ? FOR UPDATE", Long.class, couponId);
            }

            Long paymentId = appJdbc.queryForObject(
                    """
                    INSERT INTO payments (booking_id, idempotency_key, payment_mode, provider_code, amount, payment_method, payment_status, transaction_ref, paid_at)
                    VALUES (?, ?, 'MOCK', 'MOCK_GATEWAY', ?, 'UPI', 'PENDING', ?, NULL)
                    RETURNING id
                    """,
                    Long.class,
                    hold.bookingId(),
                    UUID.randomUUID(),
                    hold.totalPrice(),
                    "SIM-TXN-" + shortUuid()
            );

            appJdbc.update(
                    "UPDATE payments SET payment_status = 'SUCCESS', paid_at = NOW() WHERE id = ?",
                    paymentId
            );

            if (couponId != null) {
                appJdbc.update("UPDATE coupons SET used_count = used_count + 1 WHERE id = ?", couponId);
                appJdbc.update(
                        "INSERT INTO coupon_usage (coupon_id, user_id, booking_id, discount_applied) VALUES (?, ?, ?, ?)",
                        couponId, userId, hold.bookingId(), hold.discountAmount()
                );
            }

            appJdbc.update(
                    "UPDATE bookings SET status = 'CONFIRMED', confirmed_at = NOW(), version = version + 1 WHERE id = ?",
                    hold.bookingId()
            );

            for (Long seatId : seatIds.stream().sorted().toList()) {
                appJdbc.update(
                        """
                        UPDATE show_seats
                        SET status = 'BOOKED', held_by_user_id = NULL, hold_expires_at = NULL, version = version + 1
                        WHERE show_id = ? AND seat_id = ?
                        """,
                        show.showId(), seatId
                );
            }

            Long ticketId = appJdbc.queryForObject(
                    """
                    INSERT INTO tickets (booking_id, ticket_code, qr_nonce, key_version, qr_token_hash, delivery_mode, status)
                    VALUES (?, ?, ?, 1, ?, 'M_TICKET', 'ACTIVE')
                    RETURNING id
                    """,
                    Long.class,
                    hold.bookingId(),
                    "TKT-" + shortUuid().toUpperCase(),
                    "nonce-" + shortUuid(),
                    "0123456789abcdef0123456789abcdef0123456789abcdef01234567" + shortUuid()
            );

            appJdbc.update(
                    "INSERT INTO booking_status_history (booking_id, old_status, new_status, reason) VALUES (?, 'HOLD', 'CONFIRMED', 'Payment SUCCESS')",
                    hold.bookingId()
            );

            return new ConfirmedFixture(hold.bookingId(), paymentId, ticketId, hold.totalPrice());
        });
    }

    private static String shortUuid() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }

    public record ShowFixture(Long movieId, Long showId, Long screenId, List<Long> seatIds, BigDecimal seatPrice) {
    }

    public record HoldFixture(Long bookingId, UUID idempotencyKey, BigDecimal subtotal, BigDecimal convenienceFee,
                              BigDecimal discountAmount, BigDecimal totalPrice) {
    }

    public record ConfirmedFixture(Long bookingId, Long paymentId, Long ticketId, BigDecimal paidAmount) {
    }
}
