package com.cinepulse.db;

import com.zaxxer.hikari.HikariDataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ReferenceDataIT extends AbstractPostgresIT {

    @Test
    void rolesContainOnlyUserAndAdminAndUsersTableIsEmpty() {
        String isoDb = "cinepulse_ref_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        SUPERUSER_JDBC.execute("CREATE DATABASE " + isoDb);
        try {
            try (HikariDataSource isoPgDs = (HikariDataSource) buildProbeDataSourceForDatabase(
                    isoDb, POSTGRES.getUsername(), POSTGRES.getPassword())) {
                JdbcTemplate isoPgJdbc = new JdbcTemplate(isoPgDs);
                isoPgJdbc.execute("REVOKE ALL ON DATABASE " + isoDb + " FROM PUBLIC");
                isoPgJdbc.execute("REVOKE CREATE ON SCHEMA public FROM PUBLIC");
                isoPgJdbc.execute("CREATE EXTENSION IF NOT EXISTS pg_trgm SCHEMA public");
                isoPgJdbc.execute("CREATE EXTENSION IF NOT EXISTS btree_gist SCHEMA public");
                isoPgJdbc.execute("CREATE EXTENSION IF NOT EXISTS pgcrypto SCHEMA public");
                isoPgJdbc.execute("GRANT CONNECT ON DATABASE " + isoDb + " TO cinepulse_migrator, cinepulse_app, cinepulse_role_manager");
                isoPgJdbc.execute("GRANT USAGE ON SCHEMA public TO cinepulse_migrator, cinepulse_app, cinepulse_role_manager");
                isoPgJdbc.execute("GRANT CREATE ON SCHEMA public TO cinepulse_migrator");
                isoPgJdbc.execute("ALTER DEFAULT PRIVILEGES FOR ROLE cinepulse_migrator REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC");
                isoPgJdbc.execute("ALTER DEFAULT PRIVILEGES FOR ROLE cinepulse_migrator IN SCHEMA public REVOKE ALL ON TABLES FROM PUBLIC");
                isoPgJdbc.execute("ALTER DEFAULT PRIVILEGES FOR ROLE cinepulse_migrator IN SCHEMA public REVOKE ALL ON SEQUENCES FROM PUBLIC");
            }

            try (HikariDataSource isoMigratorDs = (HikariDataSource) buildProbeDataSourceForDatabase(
                    isoDb, "cinepulse_migrator", migratorPassword());
                 HikariDataSource isoAppDs = (HikariDataSource) buildProbeDataSourceForDatabase(
                         isoDb, "cinepulse_app", appPassword())) {

                Flyway.configure()
                        .dataSource(isoMigratorDs)
                        .locations("classpath:db/migration/common")
                        .load()
                        .migrate();

                JdbcTemplate isoAppJdbc = new JdbcTemplate(isoAppDs);
                List<String> roleNames = isoAppJdbc.queryForList("SELECT name FROM roles ORDER BY name", String.class);
                assertThat(roleNames).containsExactly("ADMIN", "USER");

                Integer usersCount = isoAppJdbc.queryForObject("SELECT count(*) FROM users", Integer.class);
                assertThat(usersCount).isZero();
            }
        } finally {
            SUPERUSER_JDBC.execute("DROP DATABASE IF EXISTS " + isoDb + " WITH (FORCE)");
        }
    }
}
