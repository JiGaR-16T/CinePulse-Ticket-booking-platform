package com.cinepulse.db;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConstraintCatalogIT extends AbstractPostgresIT {

    @Test
    void expectedConstraintsAndIndexesExistWithExpectedTypes() {
        String exclType = MIGRATOR_JDBC.queryForObject(
                "SELECT contype::text FROM pg_constraint WHERE conname = 'excl_shows_screen_no_overlap'",
                String.class
        );
        assertThat(exclType).isEqualTo("x");

        String couponCheckType = MIGRATOR_JDBC.queryForObject(
                "SELECT contype::text FROM pg_constraint WHERE conname = 'chk_coupons_used_le_limit'",
                String.class
        );
        assertThat(couponCheckType).isEqualTo("c");

        for (String name : new String[]{
                "uq_cities_name_state",
                "uq_show_seats",
                "chk_ss_hold_fields",
                "fk_bs_booking_show",
                "fk_cu_booking_user",
                "uq_nda_notif_attempt"
        }) {
            Integer count = MIGRATOR_JDBC.queryForObject(
                    "SELECT count(*) FROM pg_constraint WHERE conname = ?",
                    Integer.class,
                    name
            );
            assertThat(count).as("constraint %s", name).isEqualTo(1);
        }

        for (String indexName : new String[]{
                "idx_movies_title_trgm",
                "uq_one_success_payment_per_booking",
                "uq_refund_active_per_payment",
                "uq_al_dedup_key",
                "bookings_idempotency_key_key",
                "payments_idempotency_key_key",
                "tickets_qr_token_hash_key"
        }) {
            Integer count = MIGRATOR_JDBC.queryForObject(
                    "SELECT count(*) FROM pg_indexes WHERE schemaname = 'public' AND indexname = ?",
                    Integer.class,
                    indexName
            );
            assertThat(count).as("index %s", indexName).isEqualTo(1);
        }

        String couponDeleteRule = MIGRATOR_JDBC.queryForObject(
                """
                SELECT rc.delete_rule
                FROM information_schema.referential_constraints rc
                JOIN information_schema.key_column_usage kcu
                  ON rc.constraint_schema = kcu.constraint_schema
                 AND rc.constraint_name = kcu.constraint_name
                WHERE kcu.table_schema = 'public'
                  AND kcu.table_name = 'bookings'
                  AND kcu.column_name = 'coupon_id'
                """,
                String.class
        );
        assertThat(couponDeleteRule).isEqualTo("RESTRICT");
    }

    @Test
    void couponUsedCountExceedingUsageLimitIsRejected() {
        Instant now = Instant.now();
        // trg_coupons_protect_used_count (BEFORE INSERT) intercepts non-zero used_count before CHECK constraint (P0001 -> DataAccessException)
        assertThatThrownBy(() -> MIGRATOR_JDBC.update(
                """
                INSERT INTO coupons (code, description, discount_type, discount_value, valid_from, valid_until, usage_limit, used_count)
                VALUES (?, 'Invalid coupon', 'FLAT', 50.00, ?, ?, 5, 6)
                """,
                "OVERLIMIT-" + UUID.randomUUID().toString().substring(0, 8),
                Timestamp.from(now.minus(1, ChronoUnit.HOURS)),
                Timestamp.from(now.plus(5, ChronoUnit.DAYS))
        )).isInstanceOf(DataAccessException.class);
    }

    @Test
    void overlappingShowsOnSameScreenAndDuplicateShowSeatsAreRejected() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Long cityId = MIGRATOR_JDBC.queryForObject(
                "INSERT INTO cities (name, state) VALUES (?, 'MH') RETURNING id",
                Long.class,
                "City-" + suffix
        );
        Long langId = MIGRATOR_JDBC.queryForObject(
                "INSERT INTO languages (code, name) VALUES (?, ?) RETURNING id",
                Long.class,
                "L" + suffix.substring(0, 4),
                "Lang-" + suffix
        );
        Long fmtId = MIGRATOR_JDBC.queryForObject(
                "INSERT INTO formats (code, name) VALUES (?, ?) RETURNING id",
                Long.class,
                "F" + suffix.substring(0, 4),
                "Fmt-" + suffix
        );
        Long movieId = MIGRATOR_JDBC.queryForObject(
                "INSERT INTO movies (title, duration_minutes, release_date) VALUES (?, 120, ?) RETURNING id",
                Long.class,
                "Movie-" + suffix,
                LocalDate.now()
        );
        MIGRATOR_JDBC.update("INSERT INTO movie_languages (movie_id, language_id) VALUES (?, ?)", movieId, langId);
        MIGRATOR_JDBC.update("INSERT INTO movie_formats (movie_id, format_id) VALUES (?, ?)", movieId, fmtId);

        Long theaterId = MIGRATOR_JDBC.queryForObject(
                "INSERT INTO theaters (city_id, name, address) VALUES (?, ?, '123 Main St') RETURNING id",
                Long.class,
                cityId,
                "Theater-" + suffix
        );
        Long screenId = MIGRATOR_JDBC.queryForObject(
                "INSERT INTO screens (theater_id, name, total_seats) VALUES (?, ?, 1) RETURNING id",
                Long.class,
                theaterId,
                "Audi-" + suffix
        );
        MIGRATOR_JDBC.update("INSERT INTO screen_formats (screen_id, format_id) VALUES (?, ?)", screenId, fmtId);

        Long catId = MIGRATOR_JDBC.queryForObject(
                "INSERT INTO seat_categories (name, default_multiplier) VALUES (?, 1.00) RETURNING id",
                Long.class,
                "Cat-" + suffix
        );
        Long seatId = MIGRATOR_JDBC.queryForObject(
                "INSERT INTO seats (screen_id, seat_category_id, seat_number, seat_row, seat_col) VALUES (?, ?, 'A1', 'A', 1) RETURNING id",
                Long.class,
                screenId,
                catId
        );

        Instant start1 = Instant.now().plus(1, ChronoUnit.DAYS);
        Instant end1 = start1.plus(2, ChronoUnit.HOURS);
        Instant clean1 = end1.plus(20, ChronoUnit.MINUTES);

        Long showId = MIGRATOR_JDBC.queryForObject(
                """
                INSERT INTO shows (movie_id, screen_id, language_id, format_id, start_at, end_at, buffer_minutes, cleaning_end_at, base_price)
                VALUES (?, ?, ?, ?, ?, ?, 20, ?, 200.00) RETURNING id
                """,
                Long.class,
                movieId, screenId, langId, fmtId,
                Timestamp.from(start1), Timestamp.from(end1), Timestamp.from(clean1)
        );

        Instant overlapStart = start1.plus(1, ChronoUnit.HOURS);
        Instant overlapEnd = overlapStart.plus(2, ChronoUnit.HOURS);
        Instant overlapClean = overlapEnd.plus(20, ChronoUnit.MINUTES);
        assertThatThrownBy(() -> MIGRATOR_JDBC.update(
                """
                INSERT INTO shows (movie_id, screen_id, language_id, format_id, start_at, end_at, buffer_minutes, cleaning_end_at, base_price)
                VALUES (?, ?, ?, ?, ?, ?, 20, ?, 200.00)
                """,
                movieId, screenId, langId, fmtId,
                Timestamp.from(overlapStart), Timestamp.from(overlapEnd), Timestamp.from(overlapClean)
        )).isInstanceOf(DataIntegrityViolationException.class);

        MIGRATOR_JDBC.update(
                "INSERT INTO show_seats (show_id, seat_id, screen_id, price) VALUES (?, ?, ?, 200.00)",
                showId, seatId, screenId
        );
        assertThatThrownBy(() -> MIGRATOR_JDBC.update(
                "INSERT INTO show_seats (show_id, seat_id, screen_id, price) VALUES (?, ?, ?, 200.00)",
                showId, seatId, screenId
        )).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void test70_bookingsCouponIdOnDeleteRestrict() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Long userRoleId = MIGRATOR_JDBC.queryForObject("SELECT id FROM roles WHERE name = 'USER'", Long.class);
        Long userId = MIGRATOR_JDBC.queryForObject(
                "INSERT INTO users (role_id, name, email, password) VALUES (?, 'Test User', ?, '$2a$12$123456789012345678901u1234567890123456789012345678901') RETURNING id",
                Long.class,
                userRoleId,
                "c70-" + suffix + "@cinepulse.local"
        );
        Long cityId = MIGRATOR_JDBC.queryForObject(
                "INSERT INTO cities (name, state) VALUES (?, 'KA') RETURNING id",
                Long.class,
                "C70-" + suffix
        );
        Long langId = MIGRATOR_JDBC.queryForObject(
                "INSERT INTO languages (code, name) VALUES (?, ?) RETURNING id",
                Long.class,
                "K" + suffix.substring(0, 4),
                "KL-" + suffix
        );
        Long fmtId = MIGRATOR_JDBC.queryForObject(
                "INSERT INTO formats (code, name) VALUES (?, ?) RETURNING id",
                Long.class,
                "M" + suffix.substring(0, 4),
                "MF-" + suffix
        );
        Long movieId = MIGRATOR_JDBC.queryForObject(
                "INSERT INTO movies (title, duration_minutes, release_date) VALUES (?, 100, ?) RETURNING id",
                Long.class,
                "M70-" + suffix,
                LocalDate.now()
        );
        MIGRATOR_JDBC.update("INSERT INTO movie_languages (movie_id, language_id) VALUES (?, ?)", movieId, langId);
        MIGRATOR_JDBC.update("INSERT INTO movie_formats (movie_id, format_id) VALUES (?, ?)", movieId, fmtId);
        Long theaterId = MIGRATOR_JDBC.queryForObject(
                "INSERT INTO theaters (city_id, name, address) VALUES (?, ?, 'Addr') RETURNING id",
                Long.class,
                cityId,
                "T70-" + suffix
        );
        Long screenId = MIGRATOR_JDBC.queryForObject(
                "INSERT INTO screens (theater_id, name, total_seats) VALUES (?, ?, 0) RETURNING id",
                Long.class,
                theaterId,
                "S70-" + suffix
        );
        MIGRATOR_JDBC.update("INSERT INTO screen_formats (screen_id, format_id) VALUES (?, ?)", screenId, fmtId);

        Instant start = Instant.now().plus(2, ChronoUnit.DAYS);
        Instant end = start.plus(100, ChronoUnit.MINUTES);
        Long showId = MIGRATOR_JDBC.queryForObject(
                """
                INSERT INTO shows (movie_id, screen_id, language_id, format_id, start_at, end_at, buffer_minutes, cleaning_end_at, base_price)
                VALUES (?, ?, ?, ?, ?, ?, 20, ?, 100.00) RETURNING id
                """,
                Long.class,
                movieId, screenId, langId, fmtId,
                Timestamp.from(start), Timestamp.from(end), Timestamp.from(end.plus(20, ChronoUnit.MINUTES))
        );

        Long couponId = MIGRATOR_JDBC.queryForObject(
                """
                INSERT INTO coupons (code, description, discount_type, discount_value, valid_from, valid_until)
                VALUES (?, 'Restrict test', 'FLAT', 20.00, ?, ?) RETURNING id
                """,
                Long.class,
                "C70-" + suffix,
                Timestamp.from(start.minus(3, ChronoUnit.DAYS)),
                Timestamp.from(start.plus(5, ChronoUnit.DAYS))
        );

        MIGRATOR_JDBC.update(
                """
                INSERT INTO bookings (booking_reference, user_id, show_id, coupon_id, ticket_subtotal, convenience_fee, discount_amount, total_price, status, idempotency_key, hold_expires_at)
                VALUES (?, ?, ?, ?, 200.00, 20.00, 20.00, 200.00, 'HOLD', ?, ?)
                """,
                "CP-70-" + suffix,
                userId,
                showId,
                couponId,
                UUID.randomUUID(),
                Timestamp.from(Instant.now().plus(10, ChronoUnit.MINUTES))
        );

        assertThatThrownBy(() -> MIGRATOR_JDBC.update("DELETE FROM coupons WHERE id = ?", couponId))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
