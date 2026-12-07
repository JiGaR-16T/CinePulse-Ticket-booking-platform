package com.cinepulse.db;

import com.cinepulse.common.RedisKeys;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

import com.github.tomakehurst.wiremock.client.WireMock;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class WhatsAppEventDrivenWorkerIT extends AbstractPostgresIT {

    private static final WireMockServer WIRE_MOCK = new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());
    private static final String TEST_JWT_SECRET = randomHex32();
    private static final String TEST_REFRESH_PEPPER = randomHex32();
    private static final String TEST_HMAC_KEY_1 = randomHex32();

    static {
        WIRE_MOCK.start();
    }

    @AfterAll
    static void stopWireMock() {
        WIRE_MOCK.stop();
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

        registry.add("spring.data.redis.host", AbstractSpringFoundationIT.REDIS::getHost);
        registry.add("spring.data.redis.port", () -> AbstractSpringFoundationIT.REDIS.getMappedPort(6379));

        registry.add("cinepulse.payment.mode", () -> "MOCK");
        registry.add("cinepulse.whatsapp.mode", () -> "TEST");
        registry.add("cinepulse.whatsapp.test-enabled", () -> "true");
        registry.add("cinepulse.whatsapp.use-template", () -> "true");
        registry.add("cinepulse.whatsapp.template-name", () -> "cinepulse_booking_confirmed_v1");
        registry.add("cinepulse.whatsapp.graph-base-url", WIRE_MOCK::baseUrl);
        registry.add("cinepulse.whatsapp.graph-api-version", () -> "v21.0");
        registry.add("cinepulse.whatsapp.phone-number-id", () -> "5566778899");
        registry.add("cinepulse.whatsapp.access-token", () -> "evt-test-access-token");
        registry.add("cinepulse.whatsapp.verify-token", () -> "evt-test-verify-token");
        registry.add("cinepulse.whatsapp.app-secret", () -> "evt-test-app-secret");
        registry.add("cinepulse.whatsapp.worker-enabled", () -> "true");
        registry.add("cinepulse.whatsapp.worker-fixed-delay-ms", () -> "60000");
        registry.add("cinepulse.whatsapp.lease-recovery-enabled", () -> "false");

        registry.add("cinepulse.security.jwt-secret", () -> TEST_JWT_SECRET);
        registry.add("cinepulse.security.refresh-token-pepper", () -> TEST_REFRESH_PEPPER);
        registry.add("cinepulse.security.ticket-hmac-keys", () -> "{\"1\":\"" + TEST_HMAC_KEY_1 + "\"}");
        registry.add("cinepulse.security.ticket-active-key-version", () -> "1");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Test
    void afterCommitNotificationQueuedEventDispatchesUtilityTemplateAutomatically() throws Exception {
        WIRE_MOCK.resetAll();
        WIRE_MOCK.stubFor(WireMock.post(urlEqualTo("/v21.0/5566778899/messages"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"messaging_product\":\"whatsapp\",\"messages\":[{\"id\":\"wamid.EVT_TMPL_01\"}]}")));

        FixtureBuilder fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        String tag = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("wevt_" + tag, new BigDecimal("300.00"), 1);

        String email = "wevt_" + tag + "@cinepulse.local";
        String hash = new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, 12).encode("Password123");
        long userId = APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, NULL)",
                Long.class, "Priya Nair", email, hash
        );
        APP_JDBC.update(
                "UPDATE public.users SET whatsapp_number = '+919811223344', whatsapp_opt_in = TRUE, whatsapp_opted_in_at = NOW(), whatsapp_consent_source = 'PROFILE_SETTINGS' WHERE id = ?",
                userId
        );
        stringRedisTemplate.delete(RedisKeys.rateLimitHold(userId));

        MvcResult loginRes = mockMvc.perform(post("/api/v1/mobile/auth/login")
                        .with(req -> { req.setRemoteAddr("10.31.1.1"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String token = jsonMapper.readTree(loginRes.getResponse().getContentAsString()).get("accessToken").asString();

        MvcResult holdRes = mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showId\":" + show.showId() + ",\"seatIds\":[" + show.seatIds().get(0) + "]}"))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode holdJson = jsonMapper.readTree(holdRes.getResponse().getContentAsString());
        long bookingId = holdJson.get("bookingId").asLong();
        String bookingRef = holdJson.get("bookingReference").asString();

        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + bookingId + ",\"paymentMethod\":\"CARD\",\"simulateOutcome\":\"SUCCESS\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingStatus").value("CONFIRMED"));

        // Poll DB briefly for the AFTER_COMMIT async worker (fixed-delay schedule is 60s so this proves NotificationQueuedEvent!)
        String status = null;
        long deadline = System.currentTimeMillis() + Duration.ofSeconds(10).toMillis();
        while (System.currentTimeMillis() < deadline) {
            status = APP_JDBC.queryForObject(
                    "SELECT status FROM public.notifications WHERE booking_id = ? AND channel = 'WHATSAPP'",
                    String.class, bookingId
            );
            if ("ACCEPTED_BY_PROVIDER".equals(status)) {
                break;
            }
            Thread.sleep(50);
        }
        assertThat(status).isEqualTo("ACCEPTED_BY_PROVIDER");

        Map<String, Object> wa = APP_JDBC.queryForMap(
                "SELECT id, provider_message_id, last_reserved_attempt_seq FROM public.notifications WHERE booking_id = ? AND channel = 'WHATSAPP'",
                bookingId
        );
        long notifId = ((Number) wa.get("id")).longValue();
        assertThat(wa.get("provider_message_id")).isEqualTo("wamid.EVT_TMPL_01");
        assertThat(wa.get("last_reserved_attempt_seq")).isEqualTo(1);

        WIRE_MOCK.verify(1, postRequestedFor(urlEqualTo("/v21.0/5566778899/messages"))
                .withRequestBody(matchingJsonPath("$.type", equalTo("template")))
                .withRequestBody(matchingJsonPath("$.template.name", equalTo("cinepulse_booking_confirmed_v1")))
                .withRequestBody(matchingJsonPath("$.template.components[0].parameters[0].text", equalTo("Priya Nair")))
                .withRequestBody(matchingJsonPath("$.template.components[0].parameters[5].text", equalTo("A1")))
                .withRequestBody(matchingJsonPath("$.template.components[0].parameters[6].text", equalTo(bookingRef)))
                .withRequestBody(matchingJsonPath("$.template.components[0].parameters[7].text", equalTo("330.00")))
                .withRequestBody(matchingJsonPath("$.biz_opaque_callback_data", equalTo("CP_NOTIF:" + notifId + ":1"))));

        mockMvc.perform(get("/api/v1/notifications/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .param("bookingId", String.valueOf(bookingId))
                        .param("channel", "WHATSAPP"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value("ACCEPTED_BY_PROVIDER"))
                .andExpect(jsonPath("$.content[0].deliveryMode").value("TEST"));
    }

    private static String randomHex32() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
