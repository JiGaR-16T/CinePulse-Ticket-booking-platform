package com.cinepulse.db;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.json.JsonMapper;

import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Isolated integration test verifying that stopping Redis mid-flight degrades
 * JWT authorization checks cleanly to PostgreSQL (never rejecting valid tokens
 * and never blindly accepting deactivated or role-revoked tokens).
 */
@SpringBootTest
@AutoConfigureMockMvc
class AuthRedisDownFallbackIT extends AbstractPostgresIT {

    @SuppressWarnings("resource")
    private static final GenericContainer<?> DISPOSABLE_REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
                    .withExposedPorts(6379);

    private static final String JWT_SECRET = randomHex32();
    private static final String PEPPER = randomHex32();
    private static final String HMAC_KEY = randomHex32();

    static {
        DISPOSABLE_REDIS.start();
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", () -> "cinepulse_app");
        registry.add("spring.datasource.password", AbstractPostgresIT::appPassword);

        registry.add("spring.flyway.url", POSTGRES::getJdbcUrl);
        registry.add("spring.flyway.user", () -> "cinepulse_migrator");
        registry.add("spring.flyway.password", AbstractPostgresIT::migratorPassword);

        registry.add("cinepulse.role-manager-datasource.url", POSTGRES::getJdbcUrl);
        registry.add("cinepulse.role-manager-datasource.username", () -> "cinepulse_role_manager");
        registry.add("cinepulse.role-manager-datasource.password", AbstractPostgresIT::roleManagerPassword);

        registry.add("spring.data.redis.host", DISPOSABLE_REDIS::getHost);
        registry.add("spring.data.redis.port", () -> DISPOSABLE_REDIS.getMappedPort(6379));
        registry.add("spring.data.redis.timeout", () -> "500ms");

        registry.add("cinepulse.payment.mode", () -> "MOCK");
        registry.add("cinepulse.whatsapp.mode", () -> "MOCK");
        registry.add("cinepulse.security.jwt-secret", () -> JWT_SECRET);
        registry.add("cinepulse.security.refresh-token-pepper", () -> PEPPER);
        registry.add("cinepulse.security.ticket-hmac-keys", () -> "{\"1\":\"" + HMAC_KEY + "\"}");
        registry.add("cinepulse.security.ticket-active-key-version", () -> "1");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void whenRedisStopsHttpJwtValidationFallsBackToDatabaseAndRejectsDeactivatedUser() throws Exception {
        String email = "redisdown_" + UUID.randomUUID() + "@cinepulse.local";
        String hash = new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, 12).encode("Password123");
        long userId = APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, NULL)",
                Long.class,
                "Redis Down User",
                email,
                hash
        );

        MvcResult login = mockMvc.perform(post("/api/v1/mobile/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String jwt = jsonMapper.readTree(login.getResponse().getContentAsString()).get("accessToken").asString();
        String refreshToken = jsonMapper.readTree(login.getResponse().getContentAsString()).get("refreshToken").asString();

        // Warm request succeeds while Redis is alive
        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email));

        // Stop Redis container completely to simulate real Redis outage
        DISPOSABLE_REDIS.stop();

        // Valid active user still passes via PostgreSQL fallback (must NOT return 500 or 401)
        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email));

        // Token-backed auth mutations return 503 SERVICE_UNAVAILABLE (never 500) during Redis outage
        mockMvc.perform(post("/api/v1/mobile/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));

        mockMvc.perform(post("/api/v1/mobile/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));

        mockMvc.perform(post("/api/v1/users/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));

        mockMvc.perform(post("/api/v1/users/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"some-token\",\"newPassword\":\"Password456\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));

        // Deactivate user in PostgreSQL while Redis is dead -> filter must still check DB and reject 401 (never blind accept)
        SUPERUSER_JDBC.update(
                "UPDATE public.users SET is_active = FALSE, authz_version = authz_version + 1 WHERE id = ?",
                userId
        );

        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt))
                .andExpect(status().isUnauthorized());
    }

    private static String randomHex32() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
