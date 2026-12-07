package com.cinepulse.db;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.cinepulse.notification.WebhookPersistenceHook;
import com.cinepulse.notification.WhatsAppWebhookController;
import com.cinepulse.notification.WhatsAppWebhookReconciler;
import com.cinepulse.notification.WhatsAppWebhookService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class WhatsAppWebhookEndpointIT extends AbstractPostgresIT {

    private static final String ACCESS_TOKEN = "WH_IT_ACCESS_SECRET_TOKEN_XYZ";
    private static final String VERIFY_TOKEN = "WH_IT_VERIFY_SECRET_TOKEN_XYZ";
    private static final String APP_SECRET = "WH_IT_APP_SECRET_KEY_XYZ_1234";
    private static final String TEST_JWT_SECRET = randomHex32();
    private static final String TEST_REFRESH_PEPPER = randomHex32();
    private static final String TEST_HMAC_KEY_1 = randomHex32();

    private static final AtomicBoolean FAIL_NEXT_PERSIST = new AtomicBoolean(false);

    @TestConfiguration
    static class HookConfig {
        @Bean
        WebhookPersistenceHook testPersistHook() {
            return dedupKey -> {
                if (FAIL_NEXT_PERSIST.compareAndSet(true, false)) {
                    throw new DataAccessResourceFailureException("Simulated transient DB failure");
                }
            };
        }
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
        registry.add("cinepulse.whatsapp.graph-api-version", () -> "v21.0");
        registry.add("cinepulse.whatsapp.phone-number-id", () -> "1122334455");
        registry.add("cinepulse.whatsapp.access-token", () -> ACCESS_TOKEN);
        registry.add("cinepulse.whatsapp.verify-token", () -> VERIFY_TOKEN);
        registry.add("cinepulse.whatsapp.app-secret", () -> APP_SECRET);
        registry.add("cinepulse.whatsapp.worker-enabled", () -> "false");
        registry.add("cinepulse.whatsapp.lease-recovery-enabled", () -> "false");
        registry.add("cinepulse.whatsapp.webhook-max-body-bytes", () -> "4096");
        registry.add("cinepulse.whatsapp.webhook-rate-limit-per-minute", () -> "10");

        registry.add("cinepulse.security.jwt-secret", () -> TEST_JWT_SECRET);
        registry.add("cinepulse.security.refresh-token-pepper", () -> TEST_REFRESH_PEPPER);
        registry.add("cinepulse.security.ticket-hmac-keys", () -> "{\"1\":\"" + TEST_HMAC_KEY_1 + "\"}");
        registry.add("cinepulse.security.ticket-active-key-version", () -> "1");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @BeforeEach
    void resetFlags() {
        FAIL_NEXT_PERSIST.set(false);
        stringRedisTemplate.delete("ratelimit:wa_webhook:127.0.0.1");
        stringRedisTemplate.delete("ratelimit:wa_webhook:10.50.0.1");
    }

    @Test
    void verificationHandshakeAndSignatureAndSizeAndDbFailureAndRateLimitAndSecretIsolationWork() throws Exception {
        Logger ctrlLogger = (Logger) LoggerFactory.getLogger(WhatsAppWebhookController.class);
        Logger svcLogger = (Logger) LoggerFactory.getLogger(WhatsAppWebhookService.class);
        Logger recLogger = (Logger) LoggerFactory.getLogger(WhatsAppWebhookReconciler.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        ctrlLogger.addAppender(appender);
        svcLogger.addAppender(appender);
        recLogger.addAppender(appender);

        try {
            // 1. Verification handshake
            mockMvc.perform(get("/api/v1/webhooks/whatsapp")
                            .param("hub.mode", "subscribe")
                            .param("hub.verify_token", VERIFY_TOKEN)
                            .param("hub.challenge", "meta-chal-991"))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_PLAIN))
                    .andExpect(content().string("meta-chal-991"));

            mockMvc.perform(get("/api/v1/webhooks/whatsapp")
                            .param("hub.mode", "subscribe")
                            .param("hub.verify_token", "wrong-token")
                            .param("hub.challenge", "meta-chal-991"))
                    .andExpect(status().isForbidden());

            mockMvc.perform(get("/api/v1/webhooks/whatsapp")
                            .param("hub.mode", "unsubscribe")
                            .param("hub.verify_token", VERIFY_TOKEN)
                            .param("hub.challenge", "meta-chal-991"))
                    .andExpect(status().isForbidden());

            String rawPhone = "+919900112233";
            String wamid = "wamid.WH_END_01";
            String rawPayloadStr = "{\"object\":\"whatsapp_business_account\",\"entry\":[{\"changes\":[{\"value\":{\"statuses\":[{\"id\":\""
                    + wamid + "\",\"status\":\"sent\",\"timestamp\":\"1733501000\",\"recipient_id\":\""
                    + rawPhone + "\"}]}}]}]}";
            byte[] rawBytes = rawPayloadStr.getBytes(StandardCharsets.UTF_8);
            String sig = hmacHeader(rawBytes);

            // 2. Wrong / missing / reserialized signature -> 403 and ZERO DB persistence
            mockMvc.perform(post("/api/v1/webhooks/whatsapp")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(rawBytes))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/v1/webhooks/whatsapp")
                            .header("X-Hub-Signature-256", "sha256=" + "0".repeat(64))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(rawBytes))
                    .andExpect(status().isForbidden());
            byte[] reserializedBytes = rawPayloadStr.replace("\":\"", "\": \"").getBytes(StandardCharsets.UTF_8);
            mockMvc.perform(post("/api/v1/webhooks/whatsapp")
                            .header("X-Hub-Signature-256", sig)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(reserializedBytes))
                    .andExpect(status().isForbidden());

            Integer beforePersistCount = APP_JDBC.queryForObject(
                    "SELECT COUNT(*) FROM public.audit_logs WHERE provider_message_id = ?", Integer.class, wamid);
            assertThat(beforePersistCount).isZero();

            // 3. Oversize payload > 4096 bytes -> 413
            byte[] huge = ("{\"pad\":\"" + "A".repeat(5000) + "\"}").getBytes(StandardCharsets.UTF_8);
            mockMvc.perform(post("/api/v1/webhooks/whatsapp")
                            .header("X-Hub-Signature-256", hmacHeader(huge))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(huge))
                    .andExpect(status().is(413))
                    .andExpect(jsonPath("$.code").value("PAYLOAD_TOO_LARGE"));

            // 4. Simulated DB failure returns 500 cleanly with nothing persisted, then redelivery succeeds idempotently
            FAIL_NEXT_PERSIST.set(true);
            mockMvc.perform(post("/api/v1/webhooks/whatsapp")
                            .header("X-Hub-Signature-256", sig)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(rawBytes))
                    .andExpect(status().isInternalServerError())
                    .andExpect(jsonPath("$.code").value("WEBHOOK_PERSISTENCE_FAILED"));

            assertThat(APP_JDBC.queryForObject(
                    "SELECT COUNT(*) FROM public.audit_logs WHERE provider_message_id = ?", Integer.class, wamid))
                    .isZero();

            // Redelivery succeeds -> persists 1 event; second identical redelivery keeps 1 row (uq_al_dedup_key)
            mockMvc.perform(post("/api/v1/webhooks/whatsapp")
                            .header("X-Hub-Signature-256", sig)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(rawBytes))
                    .andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/webhooks/whatsapp")
                            .header("X-Hub-Signature-256", sig)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(rawBytes))
                    .andExpect(status().isOk());

            assertThat(APP_JDBC.queryForObject(
                    "SELECT COUNT(*) FROM public.audit_logs WHERE provider_message_id = ? AND action = 'WHATSAPP_WEBHOOK_EVENT'",
                    Integer.class, wamid))
                    .isEqualTo(1);

            // 5. Messages-only payload ignored safely
            byte[] messagesOnly = ("{\"entry\":[{\"changes\":[{\"value\":{\"messages\":[{\"id\":\"wamid.IN\",\"from\":\"" + rawPhone + "\"}]}}]}]}")
                    .getBytes(StandardCharsets.UTF_8);
            mockMvc.perform(post("/api/v1/webhooks/whatsapp")
                            .header("X-Hub-Signature-256", hmacHeader(messagesOnly))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(messagesOnly))
                    .andExpect(status().isOk());

            // 6. Rate limiting per IP (configured at 10/min for test): 11th request from 10.50.0.1 returns 429
            for (int i = 0; i < 10; i++) {
                mockMvc.perform(get("/api/v1/webhooks/whatsapp")
                                .with(req -> { req.setRemoteAddr("10.50.0.1"); return req; })
                                .param("hub.mode", "subscribe")
                                .param("hub.verify_token", VERIFY_TOKEN)
                                .param("hub.challenge", "ok"))
                        .andExpect(status().isOk());
            }
            mockMvc.perform(get("/api/v1/webhooks/whatsapp")
                            .with(req -> { req.setRemoteAddr("10.50.0.1"); return req; })
                            .param("hub.mode", "subscribe")
                            .param("hub.verify_token", VERIFY_TOKEN)
                            .param("hub.challenge", "ok"))
                    .andExpect(status().isTooManyRequests());

            List<String> logged = appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
            assertThat(logged).noneMatch(msg ->
                    msg.contains(APP_SECRET)
                            || msg.contains(VERIFY_TOKEN)
                            || msg.contains(ACCESS_TOKEN)
                            || msg.contains(rawPhone)
                            || msg.contains(rawPayloadStr)
            );
        } finally {
            ctrlLogger.detachAppender(appender);
            svcLogger.detachAppender(appender);
            recLogger.detachAppender(appender);
            appender.stop();
        }
    }

    private static String hmacHeader(byte[] body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(APP_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "sha256=" + HexFormat.of().formatHex(mac.doFinal(body));
    }

    private static String randomHex32() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
