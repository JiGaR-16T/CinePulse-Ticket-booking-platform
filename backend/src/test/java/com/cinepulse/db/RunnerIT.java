package com.cinepulse.db;

import com.cinepulse.CinepulseApplication;
import com.cinepulse.auth.JwtService;
import com.cinepulse.ticket.DemoTicketBootstrapRunner;
import com.cinepulse.ticket.QrTokenService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class RunnerIT extends AbstractDevSeedIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private QrTokenService qrTokenService;

    @Autowired
    private DemoTicketBootstrapRunner bootstrapRunner;

    @Test
    void seededConfirmedTicketsVerifyAndValidateOnceWhileVoidedReturnsNullQrAndRunnerIsIdempotent() throws Exception {
        // 1. Re-invoking runner on already-bootstrapped context creates 0 duplicates
        assertThat(bootstrapRunner.bootstrapMissingDemoTickets()).isZero();

        long aaravId = DEV_APP_JDBC.queryForObject(
                "SELECT id FROM public.users WHERE email = 'aarav@cinepulse.local'",
                Long.class
        );
        long adminId = DEV_APP_JDBC.queryForObject(
                "SELECT id FROM public.users WHERE email = 'admin@cinepulse.local'",
                Long.class
        );
        String aaravToken = jwtService.issueAccessToken(aaravId, "USER", 1L);
        String adminToken = jwtService.issueAccessToken(adminId, "ADMIN", 1L);

        long bookingAId = DEV_APP_JDBC.queryForObject(
                "SELECT id FROM public.bookings WHERE booking_reference = 'CP-DEMO-CONF-A01'",
                Long.class
        );
        long bookingBId = DEV_APP_JDBC.queryForObject(
                "SELECT id FROM public.bookings WHERE booking_reference = 'CP-DEMO-CONF-B02'",
                Long.class
        );
        long bookingDId = DEV_APP_JDBC.queryForObject(
                "SELECT id FROM public.bookings WHERE booking_reference = 'CP-DEMO-VOID-D01'",
                Long.class
        );

        // 2. Booking A regenerates valid QR matching stored qr_token_hash
        MvcResult ticketARes = mockMvc.perform(get("/api/v1/bookings/{id}/ticket", bookingAId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aaravToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticketStatus").value("ACTIVE"))
                .andExpect(jsonPath("$.deliveryMode").value("M_TICKET"))
                .andReturn();
        String qrA = jsonMapper.readTree(ticketARes.getResponse().getContentAsString()).get("qrPayload").asString();
        assertThat(qrTokenService.verifySignature(qrA)).isTrue();
        String persistedHashA = DEV_APP_JDBC.queryForObject(
                "SELECT qr_token_hash FROM public.tickets WHERE booking_id = ?",
                String.class,
                bookingAId
        );
        assertThat(QrTokenService.sha256HexLower(qrA)).isEqualTo(persistedHashA);

        // 3. Validate Booking B QR once -> 200 USED, second scan -> 409 conflict
        MvcResult ticketBRes = mockMvc.perform(get("/api/v1/bookings/{id}/ticket", bookingBId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aaravToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticketStatus").value("ACTIVE"))
                .andReturn();
        String qrB = jsonMapper.readTree(ticketBRes.getResponse().getContentAsString()).get("qrPayload").asString();
        String validateBody = jsonMapper.writeValueAsString(Map.of("qrPayload", qrB));

        mockMvc.perform(post("/api/v1/admin/tickets/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validateBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.status").value("USED"));

        mockMvc.perform(post("/api/v1/admin/tickets/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validateBody))
                .andExpect(status().isConflict());

        // 4. Voided demo booking D returns 200 VOIDED with qrPayload strictly null
        MvcResult ticketDRes = mockMvc.perform(get("/api/v1/bookings/{id}/ticket", bookingDId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aaravToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticketStatus").value("VOIDED"))
                .andReturn();
        JsonNode ticketDJson = jsonMapper.readTree(ticketDRes.getResponse().getContentAsString());
        assertThat(ticketDJson.get("qrPayload").isNull()).isTrue();
    }

    @Test
    void freshDevDatabaseBootstrapsThreeTicketsOnFirstStartAndIsIdempotentOnSecondStart() {
        String pgPw = hex32();
        String flyPw = hex32();
        String appPw = hex32();
        String rmPw = hex32();
        Path initScript = Files.exists(Path.of("infra", "postgres", "01-init-roles.sh"))
                ? Path.of("infra", "postgres", "01-init-roles.sh").toAbsolutePath()
                : Path.of("..", "infra", "postgres", "01-init-roles.sh").toAbsolutePath();

        try (PostgreSQLContainer freshPg = new PostgreSQLContainer("postgres:16-alpine")
                .withDatabaseName("cinepulse_db")
                .withUsername("postgres")
                .withPassword(pgPw)
                .withEnv("POSTGRES_INITDB_ARGS", "--auth-host=scram-sha-256 --auth-local=scram-sha-256")
                .withEnv("FLYWAY_PASSWORD", flyPw)
                .withEnv("DB_PASSWORD", appPw)
                .withEnv("ROLE_MANAGER_DB_PASSWORD", rmPw)
                .withCopyFileToContainer(
                        MountableFile.forHostPath(initScript, 0755),
                        "/docker-entrypoint-initdb.d/01-init-roles.sh"
                )) {
            freshPg.start();

            Map<String, Object> props = Map.ofEntries(
                    Map.entry("server.port", "0"),
                    Map.entry("DB_URL", freshPg.getJdbcUrl()),
                    Map.entry("DB_USER", "cinepulse_app"),
                    Map.entry("DB_PASSWORD", appPw),
                    Map.entry("FLYWAY_USER", "cinepulse_migrator"),
                    Map.entry("FLYWAY_PASSWORD", flyPw),
                    Map.entry("ROLE_MANAGER_DB_URL", freshPg.getJdbcUrl()),
                    Map.entry("ROLE_MANAGER_DB_USER", "cinepulse_role_manager"),
                    Map.entry("ROLE_MANAGER_DB_PASSWORD", rmPw),
                    Map.entry("REDIS_HOST", DEV_REDIS.getHost()),
                    Map.entry("REDIS_PORT", String.valueOf(DEV_REDIS.getMappedPort(6379))),
                    Map.entry("PAYMENT_MODE", "MOCK"),
                    Map.entry("WHATSAPP_MODE", "MOCK"),
                    Map.entry("JWT_SECRET", devJwtSecret()),
                    Map.entry("REFRESH_TOKEN_PEPPER", devRefreshPepper()),
                    Map.entry("APP_TICKET_HMAC_KEYS", devHmacKeysJson()),
                    Map.entry("APP_TICKET_ACTIVE_KEY_VERSION", "1"),
                    Map.entry("HOLD_SWEEP_ENABLED", "false"),
                    Map.entry("WHATSAPP_WORKER_ENABLED", "false"),
                    Map.entry("WHATSAPP_LEASE_RECOVERY_ENABLED", "false")
            );

            // First application startup runs Flyway V1+V2+V100 AND DemoTicketBootstrapRunner -> creates 3 ACTIVE tickets
            try (ConfigurableApplicationContext ctx1 = new SpringApplicationBuilder(CinepulseApplication.class)
                    .profiles("dev")
                    .web(WebApplicationType.SERVLET)
                    .properties(props)
                    .run("--server.port=0")) {
                JdbcTemplate jdbc1 = ctx1.getBean(JdbcTemplate.class);
                Integer totalTickets = jdbc1.queryForObject("SELECT COUNT(*) FROM public.tickets", Integer.class);
                Integer activeTickets = jdbc1.queryForObject(
                        "SELECT COUNT(*) FROM public.tickets WHERE status = 'ACTIVE'",
                        Integer.class
                );
                assertThat(totalTickets).isEqualTo(4); // 3 ACTIVE (A01, B02, E01) + 1 VOIDED (D01)
                assertThat(activeTickets).isEqualTo(3);

                DemoTicketBootstrapRunner runner1 = ctx1.getBean(DemoTicketBootstrapRunner.class);
                assertThat(runner1.bootstrapMissingDemoTickets()).isZero();
            }

            // Second application startup against same already-seeded DB must succeed cleanly with zero duplicates
            try (ConfigurableApplicationContext ctx2 = new SpringApplicationBuilder(CinepulseApplication.class)
                    .profiles("dev")
                    .web(WebApplicationType.SERVLET)
                    .properties(props)
                    .run("--server.port=0")) {
                JdbcTemplate jdbc2 = ctx2.getBean(JdbcTemplate.class);
                Integer totalTickets2 = jdbc2.queryForObject("SELECT COUNT(*) FROM public.tickets", Integer.class);
                Integer activeTickets2 = jdbc2.queryForObject(
                        "SELECT COUNT(*) FROM public.tickets WHERE status = 'ACTIVE'",
                        Integer.class
                );
                assertThat(totalTickets2).isEqualTo(4);
                assertThat(activeTickets2).isEqualTo(3);
            }
        }
    }

    private static String hex32() {
        byte[] b = new byte[32];
        new SecureRandom().nextBytes(b);
        return HexFormat.of().formatHex(b);
    }
}
