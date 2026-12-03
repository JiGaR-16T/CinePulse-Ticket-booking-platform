package com.cinepulse.db;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Structural bootstrap & least-privilege tests from spec Section 13 (#1-#56) executable after Prompt #3.
 *
 * <p>Deferred to Prompt #4 (functions, triggers & function ACLs):
 * tests #7-#14 (runtime DML triggers on tickets/bookings/users), #45-#54 (fn_admin_change_user_role ACLs & execution).
 * Deferred to Prompts #5+ (application services, REST controllers & seed runner):
 * tests #15-#35, #39-#42, and #56 (service-level payment/refund/QR/WhatsApp/admin flows).
 */
class InitScriptIT extends AbstractPostgresIT {

    @Test
    void test1_2_3_requiredExtensionsExistInPublicAndPasswordEncryptionIsScramSha256() {
        List<String> extensions = MIGRATOR_JDBC.queryForList(
                """
                SELECT e.extname
                FROM pg_extension e
                JOIN pg_namespace n ON n.oid = e.extnamespace
                WHERE e.extname IN ('pg_trgm', 'btree_gist', 'pgcrypto')
                  AND n.nspname = 'public'
                ORDER BY e.extname
                """,
                String.class
        );
        assertThat(extensions).containsExactly("btree_gist", "pg_trgm", "pgcrypto");

        String encryption = MIGRATOR_JDBC.queryForObject("SHOW password_encryption", String.class);
        assertThat(encryption).isEqualTo("scram-sha-256");

        Integer publicConnectCount = MIGRATOR_JDBC.queryForObject(
                """
                SELECT CASE
                         WHEN datacl IS NULL THEN -1
                         ELSE (SELECT count(*) FROM aclexplode(datacl) WHERE grantee = 0 AND privilege_type = 'CONNECT')
                       END
                FROM pg_database
                WHERE datname = 'cinepulse_db'
                """,
                Integer.class
        );
        assertThat(publicConnectCount).isZero();
    }

    @Test
    void test43_44_55_threeUnprivilegedRolesAndLeastPrivilegeBoundaries() {
        List<Map<String, Object>> roles = MIGRATOR_JDBC.queryForList(
                """
                SELECT rolname, rolsuper, rolcreatedb, rolcreaterole, rolreplication, rolbypassrls, rolcanlogin
                FROM pg_roles
                WHERE rolname IN ('cinepulse_migrator', 'cinepulse_app', 'cinepulse_role_manager')
                ORDER BY rolname
                """
        );
        assertThat(roles).hasSize(3);
        for (Map<String, Object> r : roles) {
            assertThat(r.get("rolsuper")).isEqualTo(false);
            assertThat(r.get("rolcreatedb")).isEqualTo(false);
            assertThat(r.get("rolcreaterole")).isEqualTo(false);
            assertThat(r.get("rolreplication")).isEqualTo(false);
            assertThat(r.get("rolbypassrls")).isEqualTo(false);
            assertThat(r.get("rolcanlogin")).isEqualTo(true);
        }

        Boolean roleMgrCreate = MIGRATOR_JDBC.queryForObject(
                "SELECT has_schema_privilege('cinepulse_role_manager', 'public', 'CREATE')",
                Boolean.class
        );
        assertThat(roleMgrCreate).isFalse();

        Integer roleMgrSeqCount = MIGRATOR_JDBC.queryForObject(
                """
                SELECT count(*)
                FROM information_schema.sequences
                WHERE sequence_schema = 'public'
                  AND has_sequence_privilege('cinepulse_role_manager', 'public.' || sequence_name, 'USAGE')
                """,
                Integer.class
        );
        assertThat(roleMgrSeqCount).isZero();
    }
}
