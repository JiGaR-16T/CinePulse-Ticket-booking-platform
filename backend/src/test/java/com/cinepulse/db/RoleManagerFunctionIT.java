package com.cinepulse.db;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.cinepulse.db.SqlAssertions.assertThrowsSqlState;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RoleManagerFunctionIT extends AbstractPostgresIT {

    @Test
    @DisplayName("Tests #45, #53, #54, #67: cinepulse_role_manager executes fn_admin_change_user_role only and logs audit_logs")
    void test45_53_54_67_roleManagerBoundaryAndAudit() {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long adminId = fx.createAdmin("rm67");
        Long userId = fx.createCustomer("rm67");

        assertThrowsSqlState("42501", () -> APP_JDBC.queryForList(
                "SELECT * FROM fn_admin_change_user_role(?, ?, 'ADMIN', 'Unauthorized app call')",
                adminId, userId
        ));

        assertThrowsSqlState("42501", () -> ROLE_MANAGER_JDBC.queryForList("SELECT * FROM users"));
        assertThrowsSqlState("42501", () -> ROLE_MANAGER_JDBC.update("UPDATE users SET role_id = 2 WHERE id = ?", userId));

        assertThatThrownBy(() -> ROLE_MANAGER_JDBC.queryForList(
                "SELECT * FROM fn_admin_change_user_role(?, ?, 'USER', 'Self demotion')",
                adminId, adminId
        )).isInstanceOf(DataAccessException.class);

        assertThatThrownBy(() -> ROLE_MANAGER_JDBC.queryForList(
                "SELECT * FROM fn_admin_change_user_role(?, ?, 'SUPERADMIN', 'Invalid role')",
                adminId, userId
        )).isInstanceOf(DataAccessException.class);

        Map<String, Object> result = ROLE_MANAGER_JDBC.queryForMap(
                "SELECT * FROM fn_admin_change_user_role(?, ?, 'ADMIN', 'Promote for Prompt 4 test')",
                adminId, userId
        );
        assertThat(((Number) result.get("updated_user_id")).longValue()).isEqualTo(userId);
        assertThat(result.get("previous_role")).isEqualTo("USER");
        assertThat(result.get("new_role")).isEqualTo("ADMIN");
        assertThat(((Number) result.get("authz_version")).longValue()).isEqualTo(2L);

        Integer auditCount = MIGRATOR_JDBC.queryForObject(
                "SELECT count(*) FROM audit_logs WHERE action = 'ADMIN_USER_ROLE_CHANGE' AND entity_id = ? AND actor_user_id = ?",
                Integer.class,
                userId, adminId
        );
        assertThat(auditCount).isEqualTo(1);
    }

    @Test
    @DisplayName("Test #104: Concurrent actor demotion race prevents unauthorized role change by demoted actor")
    void test104_concurrentActorDemotionRace() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long adminA = fx.createAdmin("104a");
        Long adminB = fx.createAdmin("104b");
        Long userC = fx.createCustomer("104c");

        CyclicBarrier barrier = new CyclicBarrier(2);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<Boolean> promoteC = pool.submit(attemptRoleChange(barrier, adminA, userC, "ADMIN", "A promotes C"));
            Future<Boolean> demoteA = pool.submit(attemptRoleChange(barrier, adminB, adminA, "USER", "B demotes A"));

            boolean cPromoted = promoteC.get(15, TimeUnit.SECONDS);
            boolean aDemoted = demoteA.get(15, TimeUnit.SECONDS);

            assertThat(aDemoted).isTrue();
            String roleA = MIGRATOR_JDBC.queryForObject(
                    "SELECT r.name FROM users u JOIN roles r ON r.id = u.role_id WHERE u.id = ?",
                    String.class, adminA
            );
            String roleC = MIGRATOR_JDBC.queryForObject(
                    "SELECT r.name FROM users u JOIN roles r ON r.id = u.role_id WHERE u.id = ?",
                    String.class, userC
            );
            assertThat(roleA).isEqualTo("USER");
            if (cPromoted) {
                assertThat(roleC).isEqualTo("ADMIN");
            } else {
                assertThat(roleC).isEqualTo("USER");
            }
            String roleB = MIGRATOR_JDBC.queryForObject(
                    "SELECT r.name FROM users u JOIN roles r ON r.id = u.role_id WHERE u.id = ?",
                    String.class, adminB
            );
            assertThat(roleB).isEqualTo("ADMIN");
        }
    }

    @Test
    @DisplayName("Test #105: Reciprocal concurrent admin demotions serialize without deadlock and keep one active admin")
    void test105_reciprocalConcurrentAdminDemotionsPreventDeadlockAndKeepLastAdmin() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long adminA = fx.createAdmin("105a");
        Long adminB = fx.createAdmin("105b");

        CyclicBarrier barrier = new CyclicBarrier(2);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<Boolean> aDemotesB = pool.submit(attemptRoleChange(barrier, adminA, adminB, "USER", "A demotes B"));
            Future<Boolean> bDemotesA = pool.submit(attemptRoleChange(barrier, adminB, adminA, "USER", "B demotes A"));

            boolean firstOk = aDemotesB.get(15, TimeUnit.SECONDS);
            boolean secondOk = bDemotesA.get(15, TimeUnit.SECONDS);

            assertThat(firstOk ^ secondOk).isTrue();

            List<String> roles = MIGRATOR_JDBC.queryForList(
                    "SELECT r.name FROM users u JOIN roles r ON r.id = u.role_id WHERE u.id IN (?, ?) ORDER BY r.name",
                    String.class,
                    adminA, adminB
            );
            assertThat(roles).containsExactly("ADMIN", "USER");
        }
    }

    @Test
    @DisplayName("Test #106: Two admins concurrently updating same target user serialize cleanly with monotonic authz_version")
    void test106_twoAdminsConcurrentlyTargetingSameUser() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long adminA = fx.createAdmin("106a");
        Long adminB = fx.createAdmin("106b");
        Long userC = fx.createCustomer("106c");

        CyclicBarrier barrier = new CyclicBarrier(2);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<Boolean> f1 = pool.submit(attemptRoleChange(barrier, adminA, userC, "ADMIN", "A sets ADMIN"));
            Future<Boolean> f2 = pool.submit(attemptRoleChange(barrier, adminB, userC, "USER", "B sets USER"));

            assertThat(f1.get(15, TimeUnit.SECONDS)).isTrue();
            assertThat(f2.get(15, TimeUnit.SECONDS)).isTrue();

            Long authzVersion = MIGRATOR_JDBC.queryForObject(
                    "SELECT authz_version FROM users WHERE id = ?",
                    Long.class,
                    userC
            );
            assertThat(authzVersion).isEqualTo(3L);

            Integer audits = MIGRATOR_JDBC.queryForObject(
                    "SELECT count(*) FROM audit_logs WHERE action = 'ADMIN_USER_ROLE_CHANGE' AND entity_id = ?",
                    Integer.class,
                    userC
            );
            assertThat(audits).isEqualTo(2);
        }
    }

    private Callable<Boolean> attemptRoleChange(CyclicBarrier barrier, Long actorId, Long targetId, String newRole, String reason) {
        return () -> {
            barrier.await(10, TimeUnit.SECONDS);
            try {
                ROLE_MANAGER_JDBC.queryForMap(
                        "SELECT * FROM fn_admin_change_user_role(?, ?, ?, ?)",
                        actorId, targetId, newRole, reason
                );
                return true;
            } catch (DataAccessException ex) {
                return false;
            }
        };
    }
}
