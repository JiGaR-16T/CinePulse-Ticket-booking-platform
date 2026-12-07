package com.cinepulse.db;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * Shared Testcontainers PostgreSQL 16 base for Prompt #3 schema, constraint, grant, and bootstrap tests.
 * Runs the real {@code infra/postgres/01-init-roles.sh} script at container startup and migrates
 * {@code classpath:db/migration/common} as {@code cinepulse_migrator}.
 */
public abstract class AbstractPostgresIT {

    private static final String POSTGRES_PASSWORD = generateRandomSecret();
    private static final String FLYWAY_PASSWORD = generateRandomSecret();
    private static final String APP_PASSWORD = generateRandomSecret();
    private static final String ROLE_MANAGER_PASSWORD = generateRandomSecret();

    protected static final PostgreSQLContainer POSTGRES;
    protected static final DataSource MIGRATOR_DS;
    protected static final DataSource APP_DS;
    protected static final DataSource ROLE_MANAGER_DS;
    protected static final JdbcTemplate MIGRATOR_JDBC;
    protected static final JdbcTemplate APP_JDBC;
    protected static final JdbcTemplate ROLE_MANAGER_JDBC;
    protected static final JdbcTemplate SUPERUSER_JDBC;
    protected static final TransactionTemplate APP_TX;

    static {
        Path initScript = resolveInitScriptPath();

        POSTGRES = new PostgreSQLContainer("postgres:16-alpine")
                .withCommand("postgres", "-c", "max_connections=300")
                .withDatabaseName("cinepulse_db")
                .withUsername("postgres")
                .withPassword(POSTGRES_PASSWORD)
                .withEnv("POSTGRES_INITDB_ARGS", "--auth-host=scram-sha-256 --auth-local=scram-sha-256")
                .withEnv("FLYWAY_PASSWORD", FLYWAY_PASSWORD)
                .withEnv("DB_PASSWORD", APP_PASSWORD)
                .withEnv("ROLE_MANAGER_DB_PASSWORD", ROLE_MANAGER_PASSWORD)
                .withCopyFileToContainer(
                        MountableFile.forHostPath(initScript, 0755),
                        "/docker-entrypoint-initdb.d/01-init-roles.sh"
                );
        POSTGRES.start();

        MIGRATOR_DS = buildDataSource("cinepulse_migrator", FLYWAY_PASSWORD);
        APP_DS = buildDataSource("cinepulse_app", APP_PASSWORD);
        ROLE_MANAGER_DS = buildDataSource("cinepulse_role_manager", ROLE_MANAGER_PASSWORD);

        MIGRATOR_JDBC = new JdbcTemplate(MIGRATOR_DS);
        APP_JDBC = new JdbcTemplate(APP_DS);
        ROLE_MANAGER_JDBC = new JdbcTemplate(ROLE_MANAGER_DS);
        SUPERUSER_JDBC = new JdbcTemplate(buildDataSource("postgres", POSTGRES_PASSWORD));
        APP_TX = new TransactionTemplate(new JdbcTransactionManager(APP_DS));

        createFlyway().migrate();
    }

    protected static DataSource buildProbeDataSource(String username, String password) {
        return buildDataSource(POSTGRES.getJdbcUrl(), username, password);
    }

    protected static DataSource buildProbeDataSourceForDatabase(String databaseName, String username, String password) {
        String baseUrl = POSTGRES.getJdbcUrl();
        String isolatedUrl = baseUrl.replaceFirst("/cinepulse_db(\\?|$)", "/" + databaseName + "$1");
        return buildDataSource(isolatedUrl, username, password);
    }

    protected static String migratorPassword() {
        return FLYWAY_PASSWORD;
    }

    protected static String appPassword() {
        return APP_PASSWORD;
    }

    protected static String roleManagerPassword() {
        return ROLE_MANAGER_PASSWORD;
    }

    protected static Flyway createFlyway() {
        return Flyway.configure()
                .dataSource(MIGRATOR_DS)
                .locations("classpath:db/migration/common")
                .load();
    }

    private static DataSource buildDataSource(String username, String password) {
        return buildDataSource(POSTGRES.getJdbcUrl(), username, password);
    }

    private static DataSource buildDataSource(String jdbcUrl, String username, String password) {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(jdbcUrl);
        config.setUsername(username);
        config.setPassword(password);
        config.setMaximumPoolSize(3);
        config.setMinimumIdle(1);
        return new HikariDataSource(config);
    }

    private static Path resolveInitScriptPath() {
        Path fromBackend = Path.of("..", "infra", "postgres", "01-init-roles.sh").normalize().toAbsolutePath();
        if (Files.isReadable(fromBackend)) {
            return fromBackend;
        }
        Path fromRoot = Path.of("infra", "postgres", "01-init-roles.sh").normalize().toAbsolutePath();
        if (Files.isReadable(fromRoot)) {
            return fromRoot;
        }
        throw new IllegalStateException("Could not locate infra/postgres/01-init-roles.sh from " + Path.of("").toAbsolutePath());
    }

    private static String generateRandomSecret() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
