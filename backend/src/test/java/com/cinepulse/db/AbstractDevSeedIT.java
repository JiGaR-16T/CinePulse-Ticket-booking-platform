package com.cinepulse.db;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * Isolated dev-profile Testcontainers PostgreSQL 16 + Redis 7 base so dev seed (V100)
 * and {@code DemoTicketBootstrapRunner} never pollute the clean {@code common}-only
 * {@link AbstractPostgresIT} database shared by non-seed tests.
 */
@ActiveProfiles("dev")
public abstract class AbstractDevSeedIT {

    private static final String POSTGRES_PASSWORD = randomHex32();
    private static final String FLYWAY_PASSWORD = randomHex32();
    private static final String APP_PASSWORD = randomHex32();
    private static final String ROLE_MANAGER_PASSWORD = randomHex32();
    private static final String TEST_JWT_SECRET = randomHex32();
    private static final String TEST_REFRESH_PEPPER = randomHex32();
    private static final String TEST_HMAC_KEY_1 = randomHex32();

    protected static final PostgreSQLContainer DEV_POSTGRES;
    @SuppressWarnings("resource")
    protected static final GenericContainer<?> DEV_REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
                    .withExposedPorts(6379);

    protected static final JdbcTemplate DEV_APP_JDBC;
    protected static final JdbcTemplate DEV_MIGRATOR_JDBC;

    static {
        Path initScript = resolveInitScriptPath();
        DEV_POSTGRES = new PostgreSQLContainer("postgres:16-alpine")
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
        DEV_POSTGRES.start();
        DEV_REDIS.start();

        DEV_APP_JDBC = new JdbcTemplate(buildDataSource("cinepulse_app", APP_PASSWORD));
        DEV_MIGRATOR_JDBC = new JdbcTemplate(buildDataSource("cinepulse_migrator", FLYWAY_PASSWORD));
    }

    @DynamicPropertySource
    static void registerDevSeedProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", DEV_POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", () -> "cinepulse_app");
        registry.add("spring.datasource.password", () -> APP_PASSWORD);

        registry.add("spring.flyway.url", DEV_POSTGRES::getJdbcUrl);
        registry.add("spring.flyway.user", () -> "cinepulse_migrator");
        registry.add("spring.flyway.password", () -> FLYWAY_PASSWORD);

        registry.add("cinepulse.role-manager-datasource.url", DEV_POSTGRES::getJdbcUrl);
        registry.add("cinepulse.role-manager-datasource.username", () -> "cinepulse_role_manager");
        registry.add("cinepulse.role-manager-datasource.password", () -> ROLE_MANAGER_PASSWORD);

        registry.add("spring.data.redis.host", DEV_REDIS::getHost);
        registry.add("spring.data.redis.port", () -> DEV_REDIS.getMappedPort(6379));

        registry.add("cinepulse.payment.mode", () -> "MOCK");
        registry.add("cinepulse.whatsapp.mode", () -> "MOCK");
        registry.add("cinepulse.security.jwt-secret", () -> TEST_JWT_SECRET);
        registry.add("cinepulse.security.refresh-token-pepper", () -> TEST_REFRESH_PEPPER);
        registry.add("cinepulse.security.ticket-hmac-keys", () -> "{\"1\":\"" + TEST_HMAC_KEY_1 + "\"}");
        registry.add("cinepulse.security.ticket-active-key-version", () -> "1");
    }

    protected static String devJwtSecret() {
        return TEST_JWT_SECRET;
    }

    protected static String devRefreshPepper() {
        return TEST_REFRESH_PEPPER;
    }

    protected static String devHmacKeysJson() {
        return "{\"1\":\"" + TEST_HMAC_KEY_1 + "\"}";
    }

    protected static String devMigratorPassword() {
        return FLYWAY_PASSWORD;
    }

    protected static String devAppPassword() {
        return APP_PASSWORD;
    }

    protected static String devRoleManagerPassword() {
        return ROLE_MANAGER_PASSWORD;
    }

    private static DataSource buildDataSource(String username, String password) {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(DEV_POSTGRES.getJdbcUrl());
        config.setUsername(username);
        config.setPassword(password);
        config.setMaximumPoolSize(4);
        config.setMinimumIdle(1);
        return new HikariDataSource(config);
    }

    private static Path resolveInitScriptPath() {
        Path direct = Path.of("infra", "postgres", "01-init-roles.sh");
        if (Files.exists(direct)) {
            return direct.toAbsolutePath();
        }
        Path parent = Path.of("..", "infra", "postgres", "01-init-roles.sh");
        if (Files.exists(parent)) {
            return parent.toAbsolutePath();
        }
        throw new IllegalStateException("Could not locate infra/postgres/01-init-roles.sh");
    }

    private static String randomHex32() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
