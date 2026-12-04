package com.cinepulse.db;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class DataSourceSeparationIT extends AbstractSpringFoundationIT {

    @Autowired
    private JdbcTemplate primaryJdbcTemplate;

    @Autowired
    @Qualifier("roleManagerJdbcTemplate")
    private JdbcTemplate roleManagerJdbcTemplate;

    @Autowired
    private Map<String, DataSource> allDataSources;

    @Test
    void dataSourcesUseDistinctLeastPrivilegePrincipalsAndTimeouts() {
        String appUser = primaryJdbcTemplate.queryForObject("SELECT current_user", String.class);
        String roleMgrUser = roleManagerJdbcTemplate.queryForObject("SELECT current_user", String.class);

        assertThat(appUser).isEqualTo("cinepulse_app");
        assertThat(roleMgrUser).isEqualTo("cinepulse_role_manager");

        String statementTimeout = primaryJdbcTemplate.queryForObject("SHOW statement_timeout", String.class);
        String lockTimeout = primaryJdbcTemplate.queryForObject("SHOW lock_timeout", String.class);
        assertThat(statementTimeout).isEqualTo("5s");
        assertThat(lockTimeout).isEqualTo("5s");

        List<String> migrationOwners = SUPERUSER_JDBC.queryForList(
                "SELECT DISTINCT installed_by FROM flyway_schema_history",
                String.class
        );
        assertThat(migrationOwners).containsExactly("cinepulse_migrator");

        assertThat(allDataSources.keySet()).containsExactlyInAnyOrder("dataSource", "roleManagerDataSource");
        for (DataSource ds : allDataSources.values()) {
            String user = new JdbcTemplate(ds).queryForObject("SELECT current_user", String.class);
            assertThat(user).isNotEqualTo("cinepulse_migrator");
        }
    }

    @Test
    void primaryAppCannotMutateAuditLogsAndRoleManagerCannotReadUsers() {
        SqlAssertions.assertThrowsSqlState("42501", () ->
                primaryJdbcTemplate.update("UPDATE public.audit_logs SET action = 'TAMPERED' WHERE 1 = 0")
        );
        SqlAssertions.assertThrowsSqlState("42501", () ->
                primaryJdbcTemplate.update("DELETE FROM public.audit_logs WHERE 1 = 0")
        );
        SqlAssertions.assertThrowsSqlState("42501", () ->
                roleManagerJdbcTemplate.queryForObject("SELECT COUNT(*) FROM public.users", Long.class)
        );
    }
}
