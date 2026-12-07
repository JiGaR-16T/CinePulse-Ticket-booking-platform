package com.cinepulse.db;

import com.cinepulse.common.RedisKeys;
import com.cinepulse.notification.LeaseRecoveryJob;
import com.cinepulse.notification.OutboxWorker;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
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

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AdminNotificationMonitorAndRetryIT extends AbstractPostgresIT {

    private static final String ACCESS_TOKEN = "ADM_MON_SECRET_ACCESS_TOKEN";
    private static final String VERIFY_TOKEN = "ADM_MON_SECRET_VERIFY_TOKEN";
    private static final String APP_SECRET = "ADM_MON_SECRET_APP_SECRET_KEY";
    private static final String PHONE_ID = "7788990011";
    private static final String MESSAGES_PATH = "/v21.0/" + PHONE_ID + "/messages";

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
        registry.add("cinepulse.whatsapp.graph-base-url", WIRE_MOCK::baseUrl);
        registry.add("cinepulse.whatsapp.graph-api-version", () -> "v21.0");
        registry.add("cinepulse.whatsapp.phone-number-id", () -> PHONE_ID);
        registry.add("cinepulse.whatsapp.access-token", () -> ACCESS_TOKEN);
        registry.add("cinepulse.whatsapp.verify-token", () -> VERIFY_TOKEN);
        registry.add("cinepulse.whatsapp.app-secret", () -> APP_SECRET);
        registry.add("cinepulse.whatsapp.worker-enabled", () -> "false");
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

    @Autowired
    private OutboxWorker outboxWorker;

    @Autowired
    private LeaseRecoveryJob leaseRecoveryJob;

    @BeforeEach
    void resetWireMock() {
        WIRE_MOCK.resetAll();
    }

    @Test
    void adminMonitorComputesAllFiveMetricsExposesFlagsWithoutLeaseTokenAndEndToEndTestFlowReachesRead() throws Exception {
        String tag = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        FixtureBuilder fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("amon_" + tag, new BigDecimal("250.00"), 2);

        String hash = new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, 12).encode("Password123");
        String userEmail = "amu_" + tag + "@cinepulse.local";
        String adminEmail = "ama_" + tag + "@cinepulse.local";
        String rawPhone = "+919866778899";
        long userId = APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, NULL)", Long.class, "Mon User", userEmail, hash);
        APP_JDBC.update(
                "UPDATE public.users SET whatsapp_number = ?, whatsapp_opt_in = TRUE, whatsapp_opted_in_at = NOW(), whatsapp_consent_source = 'PROFILE_SETTINGS' WHERE id = ?",
                rawPhone, userId
        );
        long adminId = APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, NULL)", Long.class, "Mon Admin", adminEmail, hash);
        Long adminRoleId = SUPERUSER_JDBC.queryForObject("SELECT id FROM public.roles WHERE name = 'ADMIN'", Long.class);
        SUPERUSER_JDBC.update("UPDATE public.users SET role_id = ?, authz_version = authz_version + 1 WHERE id = ?", adminRoleId, adminId);

        stringRedisTemplate.delete(RedisKeys.rateLimitHold(userId));
        String userToken = login(userEmail, "10.70.1.1");
        String adminToken = login(adminEmail, "10.70.1.2");

        // Anonymous -> 401; Customer -> 403
        mockMvc.perform(get("/api/v1/admin/notifications"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/notifications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden());

        BookingCreated bk1 = confirmBooking(userToken, show.showId(), show.seatIds().get(0));
        long n1 = APP_JDBC.queryForObject(
                "SELECT id FROM public.notifications WHERE booking_id = ? AND channel = 'WHATSAPP'", Long.class, bk1.bookingId());

        // Attempt 1 hits 429 (autoRetrySafe=true, retryCount=0), Auto-Retry 1 returns 200 wamid
        WIRE_MOCK.stubFor(WireMock.post(urlEqualTo(MESSAGES_PATH))
                .willReturn(aResponse().withStatus(429).withBody("{\"error\":{\"code\":130429,\"message\":\"Throttle\"}}")));
        assertThat(outboxWorker.processTarget(n1, "wkr-a1")).isTrue();

        WIRE_MOCK.stubFor(WireMock.post(urlEqualTo(MESSAGES_PATH))
                .willReturn(aResponse().withStatus(200).withBody("{\"messaging_product\":\"whatsapp\",\"messages\":[{\"id\":\"wamid.E2E_" + tag + "\"}]}")));
        APP_JDBC.update("UPDATE public.notifications SET next_retry_at = NOW() - INTERVAL '1 second' WHERE id = ?", n1);
        assertThat(outboxWorker.processTarget(n1, "wkr-a2")).isTrue();

        // Out-of-order + duplicate webhooks arrive: DELIVERED (T+20), SENT (T+10), SENT dup, READ (T+30)
        postSignedWebhook(statusPayload("wamid.E2E_" + tag, "delivered", "1733520020", "CP_NOTIF:" + n1 + ":2"));
        postSignedWebhook(statusPayload("wamid.E2E_" + tag, "sent", "1733520010", "CP_NOTIF:" + n1 + ":2"));
        postSignedWebhook(statusPayload("wamid.E2E_" + tag, "sent", "1733520010", "CP_NOTIF:" + n1 + ":2"));
        postSignedWebhook(statusPayload("wamid.E2E_" + tag, "read", "1733520030", "CP_NOTIF:" + n1 + ":2"));

        // Also send one unmapped unknown-wamid webhook so unmatchedGlobalWebhookCount >= 1
        postSignedWebhook(statusPayload("wamid.UNMATCHED_" + tag, "delivered", "1733520040", null));

        // Insert a historical MOCK row on booking 2 to verify 0 attempts for MOCK
        BookingCreated bkMock = confirmBooking(userToken, show.showId(), show.seatIds().get(1));
        APP_JDBC.update(
                """
                INSERT INTO public.notifications (
                    user_id, booking_id, event_type, channel, delivery_mode, rendered_message,
                    idempotency_key, in_app_read, status, is_auto_retry_safe
                ) VALUES (?, ?, 'BOOKING_CONFIRMED', 'WHATSAPP', 'MOCK', 'mock preview', ?, FALSE, 'MOCK_GENERATED', FALSE)
                """,
                userId, bkMock.bookingId(), "MON_MOCK_" + tag
        );

        MvcResult monRes = mockMvc.perform(get("/api/v1/admin/notifications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("bookingReference", bk1.bookingReference())
                        .param("deliveryMode", "TEST")
                        .param("status", "READ"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.config.whatsappMode").value("TEST"))
                .andExpect(jsonPath("$.config.paymentMode").value("MOCK"))
                .andExpect(jsonPath("$.config.graphApiVersion").value("v21.0"))
                .andReturn();

        String rawMonitorJson = monRes.getResponse().getContentAsString();
        assertThat(rawMonitorJson).doesNotContain(ACCESS_TOKEN, VERIFY_TOKEN, APP_SECRET, rawPhone, "leaseToken");

        JsonNode root = jsonMapper.readTree(rawMonitorJson);
        assertThat(root.get("unmatchedGlobalWebhookCount").asLong()).isGreaterThanOrEqualTo(1L);
        JsonNode item = root.get("notifications").get("content").get(0);
        assertThat(item.get("status").asString()).isEqualTo("READ");
        assertThat(item.get("reservedAttemptCount").asInt()).isEqualTo(2);
        assertThat(item.get("knownOutboundAttemptCount").asInt()).isEqualTo(2);
        assertThat(item.get("retryCount").asInt()).isEqualTo(1);
        assertThat(item.get("manualRetryCount").asInt()).isZero();
        assertThat(item.get("webhookEventCount").asInt()).isEqualTo(3);
        assertThat(item.get("hasUnmatchedWebhooks").asBoolean()).isFalse();
        assertThat(item.get("attempts").size()).isEqualTo(2);
        assertThat(item.get("lastProviderResponse").get("providerMessageId").asString()).isEqualTo("wamid.E2E_" + tag);

        // Verify MOCK row in monitor has zero HTTP attempts
        mockMvc.perform(get("/api/v1/admin/notifications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("bookingReference", bkMock.bookingReference())
                        .param("deliveryMode", "MOCK")
                        .param("channel", "WHATSAPP"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.notifications.content[0].knownOutboundAttemptCount").value(0))
                .andExpect(jsonPath("$.notifications.content[0].attempts.length()").value(0));

        // Verify server-side `channel` filter: match, combo, no-match, invalid value 400, pagination
        mockMvc.perform(get("/api/v1/admin/notifications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("bookingReference", bk1.bookingReference())
                        .param("channel", "IN_APP"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.notifications.totalElements").value(1))
                .andExpect(jsonPath("$.notifications.content[0].channel").value("IN_APP"));

        mockMvc.perform(get("/api/v1/admin/notifications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("bookingReference", bk1.bookingReference())
                        .param("deliveryMode", "TEST")
                        .param("channel", "IN_APP"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.notifications.totalElements").value(0));

        mockMvc.perform(get("/api/v1/admin/notifications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("channel", "SMS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_NOTIFICATION_CHANNEL"));

        mockMvc.perform(get("/api/v1/admin/notifications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("bookingReference", bk1.bookingReference())
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.notifications.totalElements").value(2))
                .andExpect(jsonPath("$.notifications.totalPages").value(2))
                .andExpect(jsonPath("$.notifications.content.length()").value(1));
    }

    @Test
    void adminRetryEnforcesGuardrailsReconciliationFirstLeaseInvalidationAndConcurrentDoubleRetryProtection() throws Exception {
        String tag = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        FixtureBuilder fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("aret_" + tag, new BigDecimal("200.00"), 4);

        String hash = new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, 12).encode("Password123");
        String userEmail = "aru_" + tag + "@cinepulse.local";
        String adminEmail = "ara_" + tag + "@cinepulse.local";
        long userId = APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, NULL)", Long.class, "Ret User", userEmail, hash);
        APP_JDBC.update(
                "UPDATE public.users SET whatsapp_number = '+919877889900', whatsapp_opt_in = TRUE, whatsapp_opted_in_at = NOW(), whatsapp_consent_source = 'PROFILE_SETTINGS' WHERE id = ?",
                userId
        );
        long adminId = APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, NULL)", Long.class, "Ret Admin", adminEmail, hash);
        Long adminRoleId = SUPERUSER_JDBC.queryForObject("SELECT id FROM public.roles WHERE name = 'ADMIN'", Long.class);
        SUPERUSER_JDBC.update("UPDATE public.users SET role_id = ?, authz_version = authz_version + 1 WHERE id = ?", adminRoleId, adminId);

        stringRedisTemplate.delete(RedisKeys.rateLimitHold(userId));
        String userToken = login(userEmail, "10.70.2.1");
        String adminToken = login(adminEmail, "10.70.2.2");

        // Notification A: DELIVERY_UNKNOWN -> blank reason 400, missing confirmDuplicateRisk 400, with flag 200 -> sequence increments monotonically
        BookingCreated bkUnknown = confirmBooking(userToken, show.showId(), show.seatIds().get(0));
        long nUnknown = APP_JDBC.queryForObject(
                "SELECT id FROM public.notifications WHERE booking_id = ? AND channel = 'WHATSAPP'", Long.class, bkUnknown.bookingId());

        UUID oldLease = UUID.randomUUID();
        APP_JDBC.update(
                "UPDATE public.notifications SET status = 'SENDING', locked_by = 'wkr-dead', locked_until = NOW() - INTERVAL '5 seconds', lease_token = ?, last_reserved_attempt_seq = 1 WHERE id = ?",
                oldLease, nUnknown
        );
        // Before recovery: monitor exposes leaseExpired=true and still refuses retrying SENDING (409) without leaking leaseToken
        MvcResult expiredMonitorRes = mockMvc.perform(get("/api/v1/admin/notifications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("bookingReference", bkUnknown.bookingReference()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.notifications.content[0].leaseExpired").value(true))
                .andReturn();
        assertThat(expiredMonitorRes.getResponse().getContentAsString()).doesNotContain(oldLease.toString());

        mockMvc.perform(post("/api/v1/admin/notifications/{id}/retry", nUnknown)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"confirmDuplicateRisk\":true,\"reason\":\"Try while SENDING\"}"))
                .andExpect(status().isConflict());

        leaseRecoveryJob.recoverExpiredLeases();

        mockMvc.perform(post("/api/v1/admin/notifications/{id}/retry", nUnknown)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"confirmDuplicateRisk\":true,\"reason\":\"   \"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/admin/notifications/{id}/retry", nUnknown)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"confirmDuplicateRisk\":false,\"reason\":\"Try resend\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CONFIRM_DUPLICATE_RISK_REQUIRED"));

        WIRE_MOCK.verify(0, postRequestedFor(urlEqualTo(MESSAGES_PATH)));

        WIRE_MOCK.stubFor(WireMock.post(urlEqualTo(MESSAGES_PATH))
                .willReturn(aResponse().withStatus(200).withBody("{\"messaging_product\":\"whatsapp\",\"messages\":[{\"id\":\"wamid.ADM_OK_" + tag + "\"}]}")));

        mockMvc.perform(post("/api/v1/admin/notifications/{id}/retry", nUnknown)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"confirmDuplicateRisk\":true,\"reason\":\"Customer requested manual resend\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED_BY_PROVIDER"))
                .andExpect(jsonPath("$.reservedAttemptCount").value(2))
                .andExpect(jsonPath("$.providerMessageId").value("wamid.ADM_OK_" + tag));

        WIRE_MOCK.verify(1, postRequestedFor(urlEqualTo(MESSAGES_PATH)));
        // Retrying again now in ACCEPTED_BY_PROVIDER -> 409 Conflict
        mockMvc.perform(post("/api/v1/admin/notifications/{id}/retry", nUnknown)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"confirmDuplicateRisk\":true,\"reason\":\"Should fail 409\"}"))
                .andExpect(status().isConflict());

        // Check admin monitor sees manualRetryCount=1 & old lease_token never leaked
        mockMvc.perform(get("/api/v1/admin/notifications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("bookingReference", bkUnknown.bookingReference())
                        .param("deliveryMode", "TEST"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.notifications.content[0].manualRetryCount").value(1))
                .andExpect(jsonPath("$.notifications.content[0].reservedAttemptCount").value(2));

        // Notification B: DELIVERY_UNKNOWN WITH unapplied DELIVERED webhook -> retry runs reconciler first and refuses with 409 + 0 HTTP calls!
        BookingCreated bkReconcilable = confirmBooking(userToken, show.showId(), show.seatIds().get(1));
        long nRec = APP_JDBC.queryForObject(
                "SELECT id FROM public.notifications WHERE booking_id = ? AND channel = 'WHATSAPP'", Long.class, bkReconcilable.bookingId());
        String wamidRec = "wamid.PRE_DELIV_" + tag;
        APP_JDBC.update(
                "UPDATE public.notifications SET status = 'DELIVERY_UNKNOWN', is_auto_retry_safe = FALSE, last_reserved_attempt_seq = 1 WHERE id = ?",
                nRec
        );
        // Persist unapplied webhook referencing CP_NOTIF:<nRec>:1 directly (not yet reconciled)
        String dedup = com.cinepulse.notification.WhatsAppWebhookService.buildDeterministicDedupKey(
                wamidRec, "DELIVERED", "1733530000", null, null, "CP_NOTIF:" + nRec + ":1");
        APP_JDBC.update(
                "INSERT INTO public.audit_logs (action, entity_type, provider_message_id, webhook_status, provider_event_at, biz_opaque_ref, event_dedup_key) VALUES ('WHATSAPP_WEBHOOK_EVENT', 'NOTIFICATION', ?, 'DELIVERED', NOW(), ?, ?)",
                wamidRec, "CP_NOTIF:" + nRec + ":1", dedup
        );

        WIRE_MOCK.resetRequests();
        mockMvc.perform(post("/api/v1/admin/notifications/{id}/retry", nRec)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"confirmDuplicateRisk\":true,\"reason\":\"Reconciler should prevent resend\"}"))
                .andExpect(status().isConflict());
        WIRE_MOCK.verify(0, postRequestedFor(urlEqualTo(MESSAGES_PATH)));
        assertThat(APP_JDBC.queryForObject("SELECT status FROM public.notifications WHERE id = ?", String.class, nRec))
                .isEqualTo("DELIVERED");

        // Notification C: QUEUED status -> 409 Conflict
        BookingCreated bkQueued = confirmBooking(userToken, show.showId(), show.seatIds().get(2));
        long nQueued = APP_JDBC.queryForObject(
                "SELECT id FROM public.notifications WHERE booking_id = ? AND channel = 'WHATSAPP'", Long.class, bkQueued.bookingId());
        mockMvc.perform(post("/api/v1/admin/notifications/{id}/retry", nQueued)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Still queued\"}"))
                .andExpect(status().isConflict());

        // Notification D: Concurrent double admin retry on FAILED -> strictly one 200 and one 409, strictly one WireMock call!
        BookingCreated bkConc = confirmBooking(userToken, show.showId(), show.seatIds().get(3));
        long nConc = APP_JDBC.queryForObject(
                "SELECT id FROM public.notifications WHERE booking_id = ? AND channel = 'WHATSAPP'", Long.class, bkConc.bookingId());
        APP_JDBC.update("UPDATE public.notifications SET status = 'FAILED', is_auto_retry_safe = FALSE WHERE id = ?", nConc);

        WIRE_MOCK.resetAll();
        WIRE_MOCK.stubFor(WireMock.post(urlEqualTo(MESSAGES_PATH))
                .willReturn(aResponse().withStatus(200).withFixedDelay(400)
                        .withBody("{\"messaging_product\":\"whatsapp\",\"messages\":[{\"id\":\"wamid.DBL_" + tag + "\"}]}")));

        CountDownLatch gate = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        Future<Integer> r1 = pool.submit(() -> {
            gate.await();
            return mockMvc.perform(post("/api/v1/admin/notifications/{id}/retry", nConc)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"reason\":\"Double click 1\"}"))
                    .andReturn().getResponse().getStatus();
        });
        Future<Integer> r2 = pool.submit(() -> {
            gate.await();
            return mockMvc.perform(post("/api/v1/admin/notifications/{id}/retry", nConc)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"reason\":\"Double click 2\"}"))
                    .andReturn().getResponse().getStatus();
        });
        gate.countDown();
        int s1 = r1.get(15, TimeUnit.SECONDS);
        int s2 = r2.get(15, TimeUnit.SECONDS);
        pool.shutdownNow();

        assertThat(List.of(s1, s2)).containsExactlyInAnyOrder(200, 409);
        WIRE_MOCK.verify(1, postRequestedFor(urlEqualTo(MESSAGES_PATH)));

        // Retrying IN_APP -> 400; Retrying DELIVERED/READ -> 409
        long nInApp = APP_JDBC.queryForObject(
                "SELECT id FROM public.notifications WHERE booking_id = ? AND channel = 'IN_APP'", Long.class, bkConc.bookingId());
        mockMvc.perform(post("/api/v1/admin/notifications/{id}/retry", nInApp)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Invalid channel\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/admin/notifications/{id}/retry", nRec)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"confirmDuplicateRisk\":true,\"reason\":\"Already delivered\"}"))
                .andExpect(status().isConflict());
    }

    private void postSignedWebhook(String payload) throws Exception {
        byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
        mockMvc.perform(post("/api/v1/webhooks/whatsapp")
                        .header("X-Hub-Signature-256", hmacHeader(bytes))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bytes))
                .andExpect(status().isOk());
    }

    private static String statusPayload(String wamid, String status, String tsSec, String bizOpaque) {
        String opaqueField = bizOpaque == null ? "" : ",\"biz_opaque_callback_data\":\"" + bizOpaque + "\"";
        return "{\"object\":\"whatsapp_business_account\",\"entry\":[{\"changes\":[{\"field\":\"messages\",\"value\":{\"statuses\":[{\"id\":\""
                + wamid + "\",\"status\":\"" + status + "\",\"timestamp\":\"" + tsSec + "\"" + opaqueField + "}]}}]}]}";
    }

    private record BookingCreated(long bookingId, String bookingReference) {
    }

    private BookingCreated confirmBooking(String token, long showId, long seatId) throws Exception {
        MvcResult holdRes = mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showId\":" + showId + ",\"seatIds\":[" + seatId + "]}"))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode json = jsonMapper.readTree(holdRes.getResponse().getContentAsString());
        long bookingId = json.get("bookingId").asLong();
        String bookingRef = json.get("bookingReference").asString();
        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + bookingId + ",\"paymentMethod\":\"UPI\",\"simulateOutcome\":\"SUCCESS\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingStatus").value("CONFIRMED"));
        return new BookingCreated(bookingId, bookingRef);
    }

    private String login(String email, String ip) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/mobile/auth/login")
                        .with(req -> { req.setRemoteAddr(ip); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return jsonMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asString();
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
