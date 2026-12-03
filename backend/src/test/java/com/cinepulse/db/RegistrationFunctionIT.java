package com.cinepulse.db;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.BadSqlGrammarException;

import java.util.Map;
import java.util.UUID;

import static com.cinepulse.db.SqlAssertions.assertThrowsSqlState;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RegistrationFunctionIT extends AbstractPostgresIT {

    @Test
    @DisplayName("Tests #57 & #58: cinepulse_app cannot directly INSERT into users or use users_id_seq")
    void test57_58_directUserInsertAndSequenceUsageDenied() {
        assertThrowsSqlState("42501", () -> APP_JDBC.update(
                "INSERT INTO users (role_id, name, email, password) VALUES (1, 'Bypass', 'b57@cinepulse.local', ?)",
                FixtureBuilder.VALID_BCRYPT_12_HASH
        ));

        assertThrowsSqlState("42501", () -> APP_JDBC.update(
                "INSERT INTO users (role_id, name, email, password) SELECT id, 'AdminBypass', 'b58@cinepulse.local', ? FROM roles WHERE name = 'ADMIN'",
                FixtureBuilder.VALID_BCRYPT_12_HASH
        ));

        assertThrowsSqlState("42501", () -> APP_JDBC.queryForObject("SELECT nextval('users_id_seq')", Long.class));
    }

    @Test
    @DisplayName("Tests #59 & #60: fn_register_customer rejects caller-supplied role or id arguments")
    void test59_60_callerCannotSupplyRoleOrId() {
        assertThatThrownBy(() -> APP_JDBC.queryForList(
                "SELECT * FROM fn_register_customer('X', 'x@cinepulse.local', ?, NULL, 'ADMIN')",
                FixtureBuilder.VALID_BCRYPT_12_HASH
        )).isInstanceOf(BadSqlGrammarException.class);

        assertThatThrownBy(() -> APP_JDBC.queryForList(
                "SELECT * FROM fn_register_customer(999, 'X', 'x@cinepulse.local', ?, NULL)",
                FixtureBuilder.VALID_BCRYPT_12_HASH
        )).isInstanceOf(BadSqlGrammarException.class);
    }

    @Test
    @DisplayName("Tests #61 & #64: fn_register_customer assigns canonical USER role and rejects duplicate emails")
    void test61_64_registersCanonicalUserAndEnforcesUniqueLowercaseEmail() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String email = "Aarav." + suffix + "@CinePulse.Local";

        Map<String, Object> row = APP_JDBC.queryForMap(
                "SELECT * FROM fn_register_customer('  Aarav Sharma  ', ?, ?, ' +919876543210 ')",
                email,
                FixtureBuilder.VALID_BCRYPT_12_HASH
        );

        Long userId = ((Number) row.get("user_id")).longValue();
        assertThat(userId).isPositive();
        assertThat(row.get("name")).isEqualTo("Aarav Sharma");
        assertThat(row.get("email")).isEqualTo(email.toLowerCase());
        assertThat(row.get("role_name")).isEqualTo("USER");
        assertThat(row.get("ticket_mode")).isEqualTo("M_TICKET");

        Map<String, Object> persisted = MIGRATOR_JDBC.queryForMap(
                "SELECT r.name AS role_name, u.whatsapp_opt_in, u.authz_version FROM users u JOIN roles r ON r.id = u.role_id WHERE u.id = ?",
                userId
        );
        assertThat(persisted.get("role_name")).isEqualTo("USER");
        assertThat(persisted.get("whatsapp_opt_in")).isEqualTo(false);
        assertThat(((Number) persisted.get("authz_version")).longValue()).isEqualTo(1L);

        assertThatThrownBy(() -> APP_JDBC.queryForMap(
                "SELECT * FROM fn_register_customer('Duplicate', ?, ?, NULL)",
                "  " + email.toUpperCase() + "  ",
                FixtureBuilder.VALID_BCRYPT_12_HASH
        )).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("Test #65: PUBLIC lacks EXECUTE on fn_register_customer and unauthorized roles are denied")
    void test65_publicAndRoleManagerCannotExecuteRegisterCustomer() {
        Integer publicGrants = MIGRATOR_JDBC.queryForObject(
                """
                SELECT count(*)
                FROM pg_proc p
                JOIN pg_namespace n ON n.oid = p.pronamespace
                CROSS JOIN LATERAL aclexplode(COALESCE(p.proacl, acldefault('f', p.proowner))) a
                WHERE n.nspname = 'public'
                  AND p.proname = 'fn_register_customer'
                  AND a.grantee = 0
                  AND a.privilege_type = 'EXECUTE'
                """,
                Integer.class
        );
        assertThat(publicGrants).isZero();

        assertThrowsSqlState("42501", () -> ROLE_MANAGER_JDBC.queryForList(
                "SELECT * FROM fn_register_customer('Blocked', 'blocked65@cinepulse.local', ?, NULL)",
                FixtureBuilder.VALID_BCRYPT_12_HASH
        ));
    }

    @Test
    @DisplayName("Test #108: fn_register_customer enforces exact BCrypt cost-12 hash regex")
    void test108_enforcesExactBcryptCost12Policy() {
        String s = UUID.randomUUID().toString().substring(0, 8);
        String valid2b = "$2b$12$R9h/cIPz0gi.URNNX3kh2OPST9/PgBkqquzi.Ss7KIUgO2t0jWMUW";
        String valid2y = "$2y$12$R9h/cIPz0gi.URNNX3kh2OPST9/PgBkqquzi.Ss7KIUgO2t0jWMUW";

        assertThat(APP_JDBC.queryForMap(
                "SELECT * FROM fn_register_customer('Cost12 2b', ?, ?, NULL)",
                "c2b-" + s + "@cinepulse.local",
                valid2b
        ).get("role_name")).isEqualTo("USER");

        assertThat(APP_JDBC.queryForMap(
                "SELECT * FROM fn_register_customer('Cost12 2y', ?, ?, NULL)",
                "c2y-" + s + "@cinepulse.local",
                valid2y
        ).get("role_name")).isEqualTo("USER");

        for (String badHash : new String[]{
                "$2a$10$R9h/cIPz0gi.URNNX3kh2OPST9/PgBkqquzi.Ss7KIUgO2t0jWMUW",
                "$2a$13$R9h/cIPz0gi.URNNX3kh2OPST9/PgBkqquzi.Ss7KIUgO2t0jWMUW",
                "plaintext-password",
                "malformed",
                ""
        }) {
            assertThatThrownBy(() -> APP_JDBC.queryForList(
                    "SELECT * FROM fn_register_customer('Bad Hash', ?, ?, NULL)",
                    "bad-" + UUID.randomUUID().toString().substring(0, 6) + "@cinepulse.local",
                    badHash
            )).isInstanceOf(DataAccessException.class);
        }

        assertThatThrownBy(() -> APP_JDBC.queryForList(
                "SELECT * FROM fn_register_customer('Null Hash', ?, NULL, NULL)",
                "null-" + s + "@cinepulse.local"
        )).isInstanceOf(DataAccessException.class);
    }
}
