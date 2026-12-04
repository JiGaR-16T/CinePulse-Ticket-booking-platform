package com.cinepulse.db;

import org.junit.jupiter.api.Test;

import java.util.List;

import static com.cinepulse.db.SqlAssertions.assertThrowsSqlState;
import static org.assertj.core.api.Assertions.assertThat;

class GrantMatrixIT extends AbstractPostgresIT {

    private static final List<String> GROUP_A = List.of(
            "cities", "genres", "languages", "formats", "movies", "movie_genres",
            "movie_languages", "movie_formats", "movie_cast", "theaters", "screens",
            "screen_formats", "seat_categories", "seats", "shows", "show_seats",
            "coupons", "coupon_usage", "reviews"
    );
    private static final List<String> GROUP_B = List.of("bookings", "payments", "refunds", "notifications");
    private static final List<String> GROUP_C = List.of("users", "tickets");
    private static final List<String> GROUP_D = List.of("booking_seats", "booking_status_history", "audit_logs", "notification_delivery_attempts");
    private static final List<String> GROUP_E = List.of("roles");

    @Test
    void fiveTierGrantsMatchExactCountsAndRestrictions() {
        assertThat(GROUP_A).hasSize(19);
        assertThat(GROUP_B).hasSize(4);
        assertThat(GROUP_C).hasSize(2);
        assertThat(GROUP_D).hasSize(4);
        assertThat(GROUP_E).hasSize(1);
        assertThat(GROUP_A.size() + GROUP_B.size() + GROUP_C.size() + GROUP_D.size() + GROUP_E.size()).isEqualTo(30);

        for (String t : GROUP_A) {
            if ("show_seats".equals(t) || "coupons".equals(t)) {
                assertTablePriv("cinepulse_app", t, true, true, false, true);
                assertThat(hasAnyColPriv("cinepulse_app", t, "UPDATE")).as("%s column UPDATE", t).isTrue();
            } else {
                assertTablePriv("cinepulse_app", t, true, true, true, true);
            }
        }
        for (String t : GROUP_B) {
            assertTablePriv("cinepulse_app", t, true, true, true, false);
        }
        assertTablePriv("cinepulse_app", "users", true, false, false, false);
        assertTablePriv("cinepulse_app", "tickets", true, true, false, false);
        for (String t : GROUP_D) {
            assertTablePriv("cinepulse_app", t, true, true, false, false);
        }
        assertTablePriv("cinepulse_app", "roles", true, false, false, false);

        for (String col : List.of(
                "name", "password", "phone", "whatsapp_number", "whatsapp_opt_in",
                "whatsapp_opted_in_at", "whatsapp_consent_source", "ticket_mode",
                "fb_preference", "is_active", "authz_version", "updated_at"
        )) {
            assertThat(hasColPriv("cinepulse_app", "users", col, "UPDATE")).as("users.%s", col).isTrue();
        }
        for (String col : List.of("id", "role_id", "email", "created_at")) {
            assertThat(hasColPriv("cinepulse_app", "users", col, "UPDATE")).as("users.%s", col).isFalse();
        }

        for (String col : List.of("status", "scanned_at", "scanned_by_user_id", "voided_at")) {
            assertThat(hasColPriv("cinepulse_app", "tickets", col, "UPDATE")).as("tickets.%s", col).isTrue();
        }
        for (String col : List.of("id", "booking_id", "ticket_code", "qr_nonce", "key_version", "qr_token_hash", "delivery_mode", "issued_at")) {
            assertThat(hasColPriv("cinepulse_app", "tickets", col, "UPDATE")).as("tickets.%s", col).isFalse();
        }

        // Gap 2: show_seats.price is frozen after show creation; cinepulse_app may only UPDATE hold lifecycle columns
        for (String col : List.of("status", "held_by_user_id", "hold_expires_at", "version")) {
            assertThat(hasColPriv("cinepulse_app", "show_seats", col, "UPDATE")).as("show_seats.%s", col).isTrue();
        }
        for (String col : List.of("id", "show_id", "seat_id", "screen_id", "price")) {
            assertThat(hasColPriv("cinepulse_app", "show_seats", col, "UPDATE")).as("show_seats.%s", col).isFalse();
        }

        assertThat(hasSeqUsage("cinepulse_app", "users_id_seq")).isFalse();
        assertThat(hasSeqUsage("cinepulse_app", "roles_id_seq")).isFalse();
        for (String seq : List.of(
                "cities_id_seq", "genres_id_seq", "languages_id_seq", "formats_id_seq", "movies_id_seq",
                "movie_cast_id_seq", "theaters_id_seq", "screens_id_seq", "seat_categories_id_seq", "seats_id_seq",
                "shows_id_seq", "show_seats_id_seq", "coupons_id_seq", "bookings_id_seq", "payments_id_seq",
                "refunds_id_seq", "tickets_id_seq", "coupon_usage_id_seq", "booking_status_history_id_seq",
                "reviews_id_seq", "audit_logs_id_seq", "notifications_id_seq", "notification_delivery_attempts_id_seq"
        )) {
            assertThat(hasSeqUsage("cinepulse_app", seq)).as("sequence %s", seq).isTrue();
        }

        Integer publicGrants = MIGRATOR_JDBC.queryForObject(
                """
                SELECT count(*)
                FROM information_schema.table_privileges
                WHERE grantee = 'PUBLIC' AND table_schema = 'public'
                """,
                Integer.class
        );
        assertThat(publicGrants).isZero();

        Integer roleMgrGrants = MIGRATOR_JDBC.queryForObject(
                """
                SELECT count(*)
                FROM information_schema.table_privileges
                WHERE grantee = 'cinepulse_role_manager' AND table_schema = 'public'
                """,
                Integer.class
        );
        assertThat(roleMgrGrants).isZero();

        Boolean appCreate = MIGRATOR_JDBC.queryForObject(
                "SELECT has_schema_privilege('cinepulse_app', 'public', 'CREATE')",
                Boolean.class
        );
        assertThat(appCreate).isFalse();
    }

    @Test
    void test57_cinepulseAppCannotInsertDirectlyIntoUsers() {
        assertThrowsSqlState("42501", () -> APP_JDBC.update(
                "INSERT INTO users (role_id, name, email, password) VALUES (1, 'Hack', 'hack57@cinepulse.local', 'hash')"
        ));
    }

    @Test
    void test58_cinepulseAppCannotInsertAdminIntoUsersOrUseUsersIdSeq() {
        assertThrowsSqlState("42501", () -> APP_JDBC.update(
                "INSERT INTO users (role_id, name, email, password) SELECT id, 'AdminHack', 'hack58@cinepulse.local', 'hash' FROM roles WHERE name = 'ADMIN'"
        ));

        assertThrowsSqlState("42501", () -> APP_JDBC.queryForObject("SELECT nextval('users_id_seq')", Long.class));
    }

    @Test
    void test36_37_38_cinepulseAppCannotMutateRolesOrUsersIdentityColumnsOrDeleteUsers() {
        assertThrowsSqlState("42501", () -> APP_JDBC.update("INSERT INTO roles (name) VALUES ('SUPERUSER')"));
        assertThrowsSqlState("42501", () -> APP_JDBC.update("UPDATE roles SET description = 'x'"));
        assertThrowsSqlState("42501", () -> APP_JDBC.update("DELETE FROM roles"));

        assertThrowsSqlState("42501", () -> APP_JDBC.update("UPDATE users SET role_id = 2"));
        assertThrowsSqlState("42501", () -> APP_JDBC.update("UPDATE users SET email = 'x@cinepulse.local'"));
        assertThrowsSqlState("42501", () -> APP_JDBC.update("DELETE FROM users"));
    }

    @Test
    void test12_13_groupDAppendOnlyRejectsUpdateAndDelete() {
        for (String table : GROUP_D) {
            assertThrowsSqlState("42501", () -> APP_JDBC.update("DELETE FROM " + table));
        }
        assertThrowsSqlState("42501", () -> APP_JDBC.update("UPDATE booking_seats SET seat_price = 0"));
        assertThrowsSqlState("42501", () -> APP_JDBC.update("UPDATE booking_status_history SET reason = 'x'"));
        assertThrowsSqlState("42501", () -> APP_JDBC.update("UPDATE audit_logs SET details = 'x'"));
        assertThrowsSqlState("42501", () -> APP_JDBC.update("UPDATE notification_delivery_attempts SET http_status = 200"));
    }

    private void assertTablePriv(String role, String table, boolean sel, boolean ins, boolean upd, boolean del) {
        assertThat(hasTablePriv(role, table, "SELECT")).as("%s SELECT", table).isEqualTo(sel);
        assertThat(hasTablePriv(role, table, "INSERT")).as("%s INSERT", table).isEqualTo(ins);
        assertThat(hasTablePriv(role, table, "UPDATE")).as("%s UPDATE", table).isEqualTo(upd);
        assertThat(hasTablePriv(role, table, "DELETE")).as("%s DELETE", table).isEqualTo(del);
    }

    private boolean hasTablePriv(String role, String table, String priv) {
        Boolean res = MIGRATOR_JDBC.queryForObject(
                "SELECT has_table_privilege(?, ?, ?)",
                Boolean.class,
                role,
                "public." + table,
                priv
        );
        return Boolean.TRUE.equals(res);
    }

    private boolean hasColPriv(String role, String table, String col, String priv) {
        Boolean res = MIGRATOR_JDBC.queryForObject(
                "SELECT has_column_privilege(?, ?, ?, ?)",
                Boolean.class,
                role,
                "public." + table,
                col,
                priv
        );
        return Boolean.TRUE.equals(res);
    }

    private boolean hasAnyColPriv(String role, String table, String priv) {
        Boolean res = MIGRATOR_JDBC.queryForObject(
                "SELECT has_any_column_privilege(?, ?, ?)",
                Boolean.class,
                role,
                "public." + table,
                priv
        );
        return Boolean.TRUE.equals(res);
    }

    private boolean hasSeqUsage(String role, String seq) {
        Boolean res = MIGRATOR_JDBC.queryForObject(
                "SELECT has_sequence_privilege(?, ?, 'USAGE')",
                Boolean.class,
                role,
                "public." + seq
        );
        return Boolean.TRUE.equals(res);
    }
}
