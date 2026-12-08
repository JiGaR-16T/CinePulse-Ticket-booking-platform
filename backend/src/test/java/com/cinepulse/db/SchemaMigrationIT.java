package com.cinepulse.db;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;

class SchemaMigrationIT extends AbstractPostgresIT {

    private static final Set<String> EXPECTED_TABLES = Set.of(
            "roles", "users", "cities", "genres", "languages", "formats",
            "movies", "movie_genres", "movie_languages", "movie_formats", "movie_cast",
            "theaters", "screens", "screen_formats", "seat_categories", "seats",
            "shows", "show_seats", "coupons", "bookings", "booking_seats",
            "payments", "refunds", "tickets", "coupon_usage", "booking_status_history",
            "reviews", "audit_logs", "notifications", "notification_delivery_attempts",
            "user_watchlist", "user_preferences", "device_push_tokens"
    );

    @Test
    void flywayAppliesV1ToV3AndValidatePasses() {
        Flyway flyway = createFlyway();
        assertThatNoException().isThrownBy(flyway::validate);

        MigrationInfo[] applied = flyway.info().applied();
        assertThat(applied).hasSize(3);
        assertThat(applied[0].getVersion().getVersion()).isEqualTo("1");
        assertThat(applied[1].getVersion().getVersion()).isEqualTo("2");
        assertThat(applied[2].getVersion().getVersion()).isEqualTo("3");
    }

    @Test
    void secondMigrateIsNoOp() {
        MigrateResult secondRun = createFlyway().migrate();
        assertThat(secondRun.migrationsExecuted).isZero();
    }

    @Test
    void allDomainTablesExistInPublicSchema() {
        List<String> tables = MIGRATOR_JDBC.queryForList(
                """
                SELECT table_name
                FROM information_schema.tables
                WHERE table_schema = 'public'
                  AND table_type = 'BASE TABLE'
                  AND table_name <> 'flyway_schema_history'
                """,
                String.class
        );
        assertThat(tables).hasSize(33);
        assertThat(Set.copyOf(tables)).isEqualTo(EXPECTED_TABLES);
    }
}
