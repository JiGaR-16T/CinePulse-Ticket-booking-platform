package com.cinepulse.db;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.cinepulse.db.SqlAssertions.assertThrowsSqlState;
import static org.assertj.core.api.Assertions.assertThat;

class FunctionInventoryAndAclIT extends AbstractPostgresIT {

    private static final Set<String> EXPECTED_FUNCTIONS = Set.of(
            "fn_sync_movie_rating",
            "fn_protect_successful_payment",
            "fn_enforce_full_refund_invariant",
            "fn_protect_ticket_lifecycle",
            "fn_protect_booking_financials",
            "fn_protect_users_immutable_and_version",
            "fn_release_expired_holds",
            "fn_register_customer",
            "fn_admin_change_user_role",
            "fn_enforce_booking_lifecycle",
            "fn_enforce_show_seat_lifecycle",
            "fn_verify_seat_booking_coupling",
            "fn_protect_coupon_used_count",
            "fn_enforce_coupon_per_user_limit",
            "fn_verify_coupon_ledger",
            "fn_verify_coupon_usage_booking"
    );

    private static final Set<String> EXPECTED_TRIGGERS = Set.of(
            "trg_reviews_sync",
            "trg_payments_protect_success",
            "trg_refunds_enforce_full",
            "trg_tickets_protect_lifecycle",
            "trg_bookings_protect_financials",
            "trg_users_protect_version",
            "trg_bookings_enforce_lifecycle",
            "trg_show_seats_enforce_lifecycle",
            "trg_show_seats_verify_coupling",
            "trg_bookings_verify_coupling",
            "trg_booking_seats_verify_coupling",
            "trg_coupons_protect_used_count",
            "trg_coupon_usage_enforce_per_user",
            "trg_coupons_verify_ledger",
            "trg_coupon_usage_verify_ledger",
            "trg_coupon_usage_verify_booking",
            "trg_bookings_verify_coupon_usage"
    );

    @Test
    void inventoryHasExpectedFunctionsAndTriggersOwnedByMigrator() {
        List<String> functions = MIGRATOR_JDBC.queryForList(
                """
                SELECT p.proname
                FROM pg_proc p
                JOIN pg_namespace n ON n.oid = p.pronamespace
                WHERE n.nspname = 'public'
                  AND NOT EXISTS (
                    SELECT 1 FROM pg_depend d
                    WHERE d.objid = p.oid AND d.deptype = 'e'
                  )
                """,
                String.class
        );
        assertThat(functions).hasSize(16);
        assertThat(Set.copyOf(functions)).isEqualTo(EXPECTED_FUNCTIONS);

        List<String> triggers = MIGRATOR_JDBC.queryForList(
                """
                SELECT t.tgname
                FROM pg_trigger t
                JOIN pg_class c ON c.oid = t.tgrelid
                JOIN pg_namespace n ON n.oid = c.relnamespace
                WHERE n.nspname = 'public'
                  AND NOT t.tgisinternal
                """,
                String.class
        );
        assertThat(triggers).hasSize(17);
        assertThat(Set.copyOf(triggers)).isEqualTo(EXPECTED_TRIGGERS);
    }

    @Test
    @DisplayName("Test #83 & #46: pg_proc.proacl grants zero PUBLIC EXECUTE across all 9 functions and enforces Section 8.4 matrix")
    void test83_46_pgProcProaclMatchesSection84Matrix() {
        Integer publicExecuteCount = MIGRATOR_JDBC.queryForObject(
                """
                SELECT count(*)
                FROM pg_proc p
                JOIN pg_namespace n ON n.oid = p.pronamespace
                CROSS JOIN LATERAL aclexplode(COALESCE(p.proacl, acldefault('f', p.proowner))) a
                WHERE n.nspname = 'public'
                  AND NOT EXISTS (SELECT 1 FROM pg_depend d WHERE d.objid = p.oid AND d.deptype = 'e')
                  AND a.grantee = 0
                  AND a.privilege_type = 'EXECUTE'
                """,
                Integer.class
        );
        assertThat(publicExecuteCount).isZero();

        assertThat(hasFuncExec("cinepulse_app", "fn_register_customer(character varying, character varying, character varying, character varying)")).isTrue();
        assertThat(hasFuncExec("cinepulse_app", "fn_release_expired_holds(integer)")).isTrue();
        assertThat(hasFuncExec("cinepulse_app", "fn_admin_change_user_role(bigint, bigint, character varying, character varying)")).isFalse();

        assertThat(hasFuncExec("cinepulse_role_manager", "fn_admin_change_user_role(bigint, bigint, character varying, character varying)")).isTrue();
        assertThat(hasFuncExec("cinepulse_role_manager", "fn_register_customer(character varying, character varying, character varying, character varying)")).isFalse();
        assertThat(hasFuncExec("cinepulse_role_manager", "fn_release_expired_holds(integer)")).isFalse();

        for (String trigFn : List.of(
                "fn_sync_movie_rating()",
                "fn_protect_successful_payment()",
                "fn_enforce_full_refund_invariant()",
                "fn_protect_ticket_lifecycle()",
                "fn_protect_booking_financials()",
                "fn_protect_users_immutable_and_version()",
                "fn_enforce_booking_lifecycle()",
                "fn_enforce_show_seat_lifecycle()",
                "fn_verify_seat_booking_coupling()",
                "fn_protect_coupon_used_count()",
                "fn_enforce_coupon_per_user_limit()",
                "fn_verify_coupon_ledger()",
                "fn_verify_coupon_usage_booking()"
        )) {
            assertThat(hasFuncExec("cinepulse_app", trigFn)).as("app exec %s", trigFn).isFalse();
            assertThat(hasFuncExec("cinepulse_role_manager", trigFn)).as("role_mgr exec %s", trigFn).isFalse();
        }
    }

    @Test
    @DisplayName("Test #84: ALTER DEFAULT PRIVILEGES locks down newly created functions by cinepulse_migrator")
    void test84_defaultPrivilegesLockDownNewFunctions() {
        String fnName = "fn_tmp_acl_probe_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        MIGRATOR_JDBC.execute("CREATE FUNCTION public." + fnName + "() RETURNS INT LANGUAGE sql AS 'SELECT 1'");
        try {
            Integer pubExec = MIGRATOR_JDBC.queryForObject(
                    """
                    SELECT count(*)
                    FROM pg_proc p
                    JOIN pg_namespace n ON n.oid = p.pronamespace
                    CROSS JOIN LATERAL aclexplode(COALESCE(p.proacl, acldefault('f', p.proowner))) a
                    WHERE n.nspname = 'public' AND p.proname = ? AND a.grantee = 0 AND a.privilege_type = 'EXECUTE'
                    """,
                    Integer.class,
                    fnName
            );
            assertThat(pubExec).isZero();
            assertThat(hasFuncExec("cinepulse_app", fnName + "()")).isFalse();
            assertThat(hasFuncExec("cinepulse_role_manager", fnName + "()")).isFalse();

            // Behavioural denial for runtime roles
            assertThrowsSqlState("42501", () -> APP_JDBC.queryForObject("SELECT public." + fnName + "()", Integer.class));
            assertThrowsSqlState("42501", () -> ROLE_MANAGER_JDBC.queryForObject("SELECT public." + fnName + "()", Integer.class));

            // Approved application & role-manager functions retain intended permissions
            assertThat(hasFuncExec("cinepulse_app", "fn_register_customer(character varying, character varying, character varying, character varying)")).isTrue();
            assertThat(hasFuncExec("cinepulse_app", "fn_release_expired_holds(integer)")).isTrue();
            assertThat(hasFuncExec("cinepulse_role_manager", "fn_admin_change_user_role(bigint, bigint, character varying, character varying)")).isTrue();
        } finally {
            MIGRATOR_JDBC.execute("DROP FUNCTION IF EXISTS public." + fnName + "()");
        }
    }

    @Test
    @DisplayName("Test #85: Trigger functions cannot be invoked directly by cinepulse_app while table triggers still fire")
    void test85_triggerFunctionsDeniedDirectCallYetFireViaDml() {
        assertThrowsSqlState("42501", () -> APP_JDBC.queryForObject("SELECT fn_protect_ticket_lifecycle()", String.class));
        assertThrowsSqlState("42501", () -> APP_JDBC.queryForObject("SELECT fn_sync_movie_rating()", String.class));

        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long userId = fx.createCustomer("t85");
        Long langId = fx.createLanguage("t85");
        Long fmtId = fx.createFormat("t85");
        Long movieId = fx.createMovie("t85", langId, fmtId);

        APP_JDBC.update("INSERT INTO reviews (user_id, movie_id, rating, comment) VALUES (?, ?, 8, 'Great')", userId, movieId);
        Integer votes = APP_JDBC.queryForObject("SELECT votes_count FROM movies WHERE id = ?", Integer.class, movieId);
        assertThat(votes).isEqualTo(1);
    }

    @Test
    @DisplayName("Test #86: Unprivileged LOGIN role has zero EXECUTE on any callable security function")
    void test86_unprivilegedLoginRoleDeniedAllCallableFunctions() {
        String probeRole = "cinepulse_probe_" + UUID.randomUUID().toString().replace("-", "").substring(0, 6);
        String probePw = "probe-secret-" + UUID.randomUUID();
        SUPERUSER_JDBC.execute("CREATE ROLE " + probeRole + " WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS PASSWORD '" + probePw + "'");
        SUPERUSER_JDBC.execute("GRANT CONNECT ON DATABASE cinepulse_db TO " + probeRole);
        SUPERUSER_JDBC.execute("GRANT USAGE ON SCHEMA public TO " + probeRole);

        try {
            JdbcTemplate probeJdbc = new JdbcTemplate(buildProbeDataSource(probeRole, probePw));
            assertThrowsSqlState("42501", () -> probeJdbc.queryForList(
                    "SELECT * FROM fn_register_customer('Probe', 'probe@cinepulse.local', ?, NULL)",
                    FixtureBuilder.VALID_BCRYPT_12_HASH
            ));

            assertThrowsSqlState("42501", () -> probeJdbc.queryForList(
                    "SELECT * FROM fn_admin_change_user_role(1, 2, 'USER', 'probe')"
            ));

            assertThrowsSqlState("42501", () -> probeJdbc.queryForList(
                    "SELECT * FROM fn_release_expired_holds(10)"
            ));
        } finally {
            SUPERUSER_JDBC.execute("REVOKE ALL ON SCHEMA public FROM " + probeRole);
            SUPERUSER_JDBC.execute("REVOKE ALL ON DATABASE cinepulse_db FROM " + probeRole);
            SUPERUSER_JDBC.execute("DROP ROLE IF EXISTS " + probeRole);
        }
    }

    private boolean hasFuncExec(String role, String signature) {
        Boolean res = MIGRATOR_JDBC.queryForObject(
                "SELECT has_function_privilege(?, ?, 'EXECUTE')",
                Boolean.class,
                role,
                "public." + signature
        );
        return Boolean.TRUE.equals(res);
    }
}
