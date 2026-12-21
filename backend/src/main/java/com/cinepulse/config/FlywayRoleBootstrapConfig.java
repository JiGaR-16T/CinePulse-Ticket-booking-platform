package com.cinepulse.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Statement;

/**
 * Ensures PostgreSQL roles referenced by V1__baseline.sql (cinepulse_app, cinepulse_role_manager)
 * exist before Flyway runs on managed cloud Postgres providers (e.g. Render) where init scripts
 * have not pre-created them.
 */
@Configuration
public class FlywayRoleBootstrapConfig {

    private static final Logger log = LoggerFactory.getLogger(FlywayRoleBootstrapConfig.class);

    @Bean
    public FlywayMigrationStrategy flywayMigrationStrategy() {
        return flyway -> {
            DataSource ds = flyway.getConfiguration().getDataSource();
            if (ds != null) {
                try (Connection conn = ds.getConnection(); Statement stmt = conn.createStatement()) {
                    stmt.execute("""
                            DO $$
                            BEGIN
                              IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'cinepulse_app') THEN
                                CREATE ROLE cinepulse_app NOLOGIN;
                              END IF;
                              IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'cinepulse_role_manager') THEN
                                CREATE ROLE cinepulse_role_manager NOLOGIN;
                              END IF;
                            END $$;
                            """);
                } catch (Exception ex) {
                    log.debug("Skipping pre-Flyway role bootstrap: {}", ex.getMessage());
                }
            }
            flyway.migrate();
        };
    }
}
