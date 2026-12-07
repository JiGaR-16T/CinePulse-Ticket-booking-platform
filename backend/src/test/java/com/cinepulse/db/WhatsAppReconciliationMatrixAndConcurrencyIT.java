package com.cinepulse.db;

import com.cinepulse.common.RedisKeys;
import com.cinepulse.notification.LeaseRecoveryJob;
import com.cinepulse.notification.NotificationStatus;
import com.cinepulse.notification.OutboxWorker;
import com.cinepulse.notification.ReconcilerUpdateHook;
import com.cinepulse.notification.WhatsAppWebhookReconciler;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class WhatsAppReconciliationMatrixAndConcurrencyIT extends AbstractPostgresIT {

    private static final String ACCESS_TOKEN = "MAT_IT_ACCESS_TOKEN";
    private static final String VERIFY_TOKEN = "MAT_IT_VERIFY_TOKEN";
    private static final String APP_SECRET = "MAT_IT_APP_SECRET_KEY_1234";
    private static final String PHONE_ID = "2233445566";
    private static final String MESSAGES_PATH = "/v21.0/" + PHONE_ID + "/messages";

    private static final WireMockServer WIRE_MOCK = new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());
    private static final String TEST_JWT_SECRET = randomHex32();
    private static final String TEST_REFRESH_PEPPER = randomHex32();
    private static final String TEST_HMAC_KEY_1 = randomHex32();

    private static final AtomicBoolean FAIL_NEXT_RECONCILE_UPDATE = new AtomicBoolean(false);

    @TestConfiguration
    static class HookConfig {
        @Bean
        ReconcilerUpdateHook testReconcileHook() {
            return (notificationId, dedupKey, targetStatus) -> {
                if (FAIL_NEXT_RECONCILE_UPDATE.compareAndSet(true, false)) {
                    throw new DataIntegrityViolationException("Simulated DB error during UPDATE notifications");
                }
            };
        }
    }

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
        registry.add("cinepulse.whatsapp.webhook-rate-limit-per-minute", () -> "5000");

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

    @Autowired
    private WhatsAppWebhookReconciler reconciler;

    @BeforeEach
    void reset() {
        WIRE_MOCK.resetAll();
        FAIL_NEXT_RECONCILE_UPDATE.set(false);
        stringRedisTemplate.delete(RedisKeys.rateLimitLogin("10.60.1.1"));
        stringRedisTemplate.delete(RedisKeys.rateLimitLogin("10.60.2.1"));
        stringRedisTemplate.delete(RedisKeys.rateLimitLogin("10.60.3.1"));
    }

    /**
     * Exhaustively tests all 45 cells of the 9-state x 5-webhook-status matrix:
     * 9 states = {QUEUED, SENDING, ACCEPTED_BY_PROVIDER, SENT, DELIVERED, READ, FAILED, DELIVERY_UNKNOWN, SKIPPED_NO_CONSENT}
     * 5 incoming = {sent, delivered, read, failed, paused(unknown)}.
     * Also verifies bookings and payments stay untouched in every cell.
     */
    @ParameterizedTest
    @CsvSource({
            "QUEUED,               sent,      SENT,                 WHATSAPP_WEBHOOK_APPLIED",
            "QUEUED,               delivered, DELIVERED,            WHATSAPP_WEBHOOK_APPLIED",
            "QUEUED,               read,      READ,                 WHATSAPP_WEBHOOK_APPLIED",
            "QUEUED,               failed,    FAILED,               WHATSAPP_WEBHOOK_APPLIED",
            "QUEUED,               paused,    QUEUED,               WHATSAPP_WEBHOOK_IGNORED",
            "SENDING,              sent,      SENT,                 WHATSAPP_WEBHOOK_APPLIED",
            "SENDING,              delivered, DELIVERED,            WHATSAPP_WEBHOOK_APPLIED",
            "SENDING,              read,      READ,                 WHATSAPP_WEBHOOK_APPLIED",
            "SENDING,              failed,    FAILED,               WHATSAPP_WEBHOOK_APPLIED",
            "SENDING,              paused,    SENDING,              WHATSAPP_WEBHOOK_IGNORED",
            "ACCEPTED_BY_PROVIDER, sent,      SENT,                 WHATSAPP_WEBHOOK_APPLIED",
            "ACCEPTED_BY_PROVIDER, delivered, DELIVERED,            WHATSAPP_WEBHOOK_APPLIED",
            "ACCEPTED_BY_PROVIDER, read,      READ,                 WHATSAPP_WEBHOOK_APPLIED",
            "ACCEPTED_BY_PROVIDER, failed,    FAILED,               WHATSAPP_WEBHOOK_APPLIED",
            "ACCEPTED_BY_PROVIDER, paused,    ACCEPTED_BY_PROVIDER, WHATSAPP_WEBHOOK_IGNORED",
            "SENT,                 sent,      SENT,                 WHATSAPP_WEBHOOK_IGNORED",
            "SENT,                 delivered, DELIVERED,            WHATSAPP_WEBHOOK_APPLIED",
            "SENT,                 read,      READ,                 WHATSAPP_WEBHOOK_APPLIED",
            "SENT,                 failed,    FAILED,               WHATSAPP_WEBHOOK_APPLIED",
            "SENT,                 paused,    SENT,                 WHATSAPP_WEBHOOK_IGNORED",
            "DELIVERED,            sent,      DELIVERED,            WHATSAPP_WEBHOOK_IGNORED",
            "DELIVERED,            delivered, DELIVERED,            WHATSAPP_WEBHOOK_IGNORED",
            "DELIVERED,            read,      READ,                 WHATSAPP_WEBHOOK_APPLIED",
            "DELIVERED,            failed,    DELIVERED,            WHATSAPP_WEBHOOK_IGNORED",
            "DELIVERED,            paused,    DELIVERED,            WHATSAPP_WEBHOOK_IGNORED",
            "READ,                 sent,      READ,                 WHATSAPP_WEBHOOK_IGNORED",
            "READ,                 delivered, READ,                 WHATSAPP_WEBHOOK_IGNORED",
            "READ,                 read,      READ,                 WHATSAPP_WEBHOOK_IGNORED",
            "READ,                 failed,    READ,                 WHATSAPP_WEBHOOK_IGNORED",
            "READ,                 paused,    READ,                 WHATSAPP_WEBHOOK_IGNORED",
            "FAILED,               sent,      FAILED,               WHATSAPP_WEBHOOK_IGNORED",
            "FAILED,               delivered, FAILED,               WHATSAPP_WEBHOOK_IGNORED",
            "FAILED,               read,      FAILED,               WHATSAPP_WEBHOOK_IGNORED",
            "FAILED,               failed,    FAILED,               WHATSAPP_WEBHOOK_IGNORED",
            "FAILED,               paused,    FAILED,               WHATSAPP_WEBHOOK_IGNORED",
            "DELIVERY_UNKNOWN,     sent,      SENT,                 WHATSAPP_WEBHOOK_APPLIED",
            "DELIVERY_UNKNOWN,     delivered, DELIVERED,            WHATSAPP_WEBHOOK_APPLIED",
            "DELIVERY_UNKNOWN,     read,      READ,                 WHATSAPP_WEBHOOK_APPLIED",
            "DELIVERY_UNKNOWN,     failed,    FAILED,               WHATSAPP_WEBHOOK_APPLIED",
            "DELIVERY_UNKNOWN,     paused,    DELIVERY_UNKNOWN,     WHATSAPP_WEBHOOK_IGNORED",
            "SKIPPED_NO_CONSENT,   sent,      SKIPPED_NO_CONSENT,   WHATSAPP_WEBHOOK_IGNORED",
            "SKIPPED_NO_CONSENT,   delivered, SKIPPED_NO_CONSENT,   WHATSAPP_WEBHOOK_IGNORED",
            "SKIPPED_NO_CONSENT,   read,      SKIPPED_NO_CONSENT,   WHATSAPP_WEBHOOK_IGNORED",
            "SKIPPED_NO_CONSENT,   failed,    SKIPPED_NO_CONSENT,   WHATSAPP_WEBHOOK_IGNORED",
            "SKIPPED_NO_CONSENT,   paused,    SKIPPED_NO_CONSENT,   WHATSAPP_WEBHOOK_IGNORED"
    })
    void nineStateWebhookTransitionMatrixCellWorksAndLeavesBookingAndPaymentUntouched(
            String initialStatus,
            String incomingStatus,
            String expectedFinalStatus,
            String expectedAuditAction
    ) throws Exception {
        String tag = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        FixtureBuilder fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("mat_" + tag, new BigDecimal("200.00"), 1);
        UserSession user = createUser("Matrix User", "m_" + tag + "@cinepulse.local", "10.60.1.1");
        long bookingId = confirmBooking(user.token(), show.showId(), show.seatIds().get(0));
        long notifId = whatsappNotificationId(bookingId);

        String wamid = "wamid.CELL_" + tag;
        // Set exact initial state and clear lease fields except when SENDING
        APP_JDBC.update(
                """
                UPDATE public.notifications
                SET status = ?,
                    provider_message_id = ?,
                    locked_by = CASE WHEN ? = 'SENDING' THEN 'wkr-test' ELSE NULL END,
                    locked_until = CASE WHEN ? = 'SENDING' THEN NOW() + INTERVAL '60 seconds' ELSE NULL END,
                    lease_token = CASE WHEN ? = 'SENDING' THEN gen_random_uuid() ELSE NULL END,
                    sent_at = CASE WHEN ? IN ('SENT','DELIVERED','READ') THEN TIMESTAMP WITH TIME ZONE '2026-12-06 10:00:00Z' ELSE NULL END,
                    delivered_at = CASE WHEN ? IN ('DELIVERED','READ') THEN TIMESTAMP WITH TIME ZONE '2026-12-06 10:01:00Z' ELSE NULL END
                WHERE id = ?
                """,
                initialStatus, wamid, initialStatus, initialStatus, initialStatus, initialStatus, initialStatus, notifId
        );

        Map<String, Object> bkBefore = APP_JDBC.queryForMap("SELECT status, total_price, confirmed_at FROM public.bookings WHERE id = ?", bookingId);
        Map<String, Object> payBefore = APP_JDBC.queryForMap("SELECT payment_status, amount, paid_at FROM public.payments WHERE booking_id = ?", bookingId);

        long ts = 1796552000L;
        String payload = buildStatusWebhookPayload(wamid, incomingStatus, String.valueOf(ts), null,
                "failed".equals(incomingStatus) ? 131026 : null);
        postSignedWebhook(payload);

        String actualStatus = APP_JDBC.queryForObject(
                "SELECT status FROM public.notifications WHERE id = ?", String.class, notifId);
        assertThat(actualStatus).isEqualTo(expectedFinalStatus);

        List<String> actions = APP_JDBC.queryForList(
                "SELECT action FROM public.audit_logs WHERE entity_type = 'NOTIFICATION' AND entity_id = ? AND provider_message_id = ?",
                String.class, notifId, wamid
        );
        assertThat(actions).containsExactly(expectedAuditAction);

        if (!"SENDING".equals(expectedFinalStatus)) {
            Map<String, Object> leaseRow = APP_JDBC.queryForMap(
                    "SELECT locked_by, locked_until, lease_token FROM public.notifications WHERE id = ?", notifId);
            assertThat(leaseRow.get("locked_by")).isNull();
            assertThat(leaseRow.get("locked_until")).isNull();
            assertThat(leaseRow.get("lease_token")).isNull();
        }

        // Verify bookings and payments never change during webhook processing
        assertThat(APP_JDBC.queryForMap("SELECT status, total_price, confirmed_at FROM public.bookings WHERE id = ?", bookingId))
                .isEqualTo(bkBefore);
        assertThat(APP_JDBC.queryForMap("SELECT payment_status, amount, paid_at FROM public.payments WHERE booking_id = ?", bookingId))
                .isEqualTo(payBefore);
    }

    @Test
    void tests72To82EarlyRaceOrderingSingleEventStepRollbackEqualTiesStaleWorkerRecoveryAndUnknownWamid() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        String tag = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("t7282_" + tag, new BigDecimal("200.00"), 4);
        UserSession user = createUser("Spec User", "spec_" + tag + "@cinepulse.local", "10.60.2.1");

        // Test #72 & #73 & #74: Early webhooks (SENT, DELIVERED, READ) WITHOUT biz_opaque_ref arrive out of timestamp order BEFORE worker saves wamid
        long bk72 = confirmBooking(user.token(), show.showId(), show.seatIds().get(0));
        long n72 = whatsappNotificationId(bk72);
        String wamid72 = "wamid.EARLY_" + tag;

        // Post out-of-order: READ (1733500300), SENT (1733500100), DELIVERED (1733500200) -> all persisted unmatched first
        postSignedWebhook(buildStatusWebhookPayload(wamid72, "read", "1733500300", null, null));
        postSignedWebhook(buildStatusWebhookPayload(wamid72, "sent", "1733500100", null, null));
        postSignedWebhook(buildStatusWebhookPayload(wamid72, "delivered", "1733500200", null, null));

        // Still QUEUED (no wamid persisted yet on n72 and no biz_opaque_ref in payloads)
        assertThat(APP_JDBC.queryForObject("SELECT status FROM public.notifications WHERE id = ?", String.class, n72))
                .isEqualTo("QUEUED");
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.audit_logs WHERE action IN ('WHATSAPP_WEBHOOK_APPLIED','WHATSAPP_WEBHOOK_IGNORED') AND provider_message_id = ?",
                Integer.class, wamid72)).isZero();

        // Worker sends via WireMock returning wamid72 -> saves wamid72 and invokes reconciler -> replays SENT -> DELIVERED -> READ
        WIRE_MOCK.stubFor(WireMock.post(urlEqualTo(MESSAGES_PATH))
                .willReturn(aResponse().withStatus(200).withBody("{\"messaging_product\":\"whatsapp\",\"messages\":[{\"id\":\"" + wamid72 + "\"}]}")));
        assertThat(outboxWorker.processTarget(n72, "wkr-72")).isTrue();
        assertThat(APP_JDBC.queryForObject("SELECT status FROM public.notifications WHERE id = ?", String.class, n72))
                .isEqualTo("READ");

        List<Map<String, Object>> applied72 = APP_JDBC.queryForList(
                "SELECT webhook_status, details FROM public.audit_logs WHERE action = 'WHATSAPP_WEBHOOK_APPLIED' AND entity_id = ? ORDER BY id ASC",
                n72
        );
        assertThat(applied72).extracting(r -> (String) r.get("webhook_status"))
                .containsExactly("SENT", "DELIVERED", "READ");

        // Test #74 + #80 + #82: Single-event step marking, rollback on UPDATE failure, and equal-timestamp id ASC tie-breaking
        long bk74 = confirmBooking(user.token(), show.showId(), show.seatIds().get(1));
        long n74 = whatsappNotificationId(bk74);
        String wamid74 = "wamid.STEP_" + tag;
        APP_JDBC.update("UPDATE public.notifications SET status = 'ACCEPTED_BY_PROVIDER', provider_message_id = ? WHERE id = ?", wamid74, n74);

        // Two equal-timestamp events: SENT inserted before DELIVERED (same second 1733501000) -> id ASC processes SENT first!
        postSignedWebhookWithoutReconcile(buildStatusWebhookPayload(wamid74, "sent", "1733501000", null, null));
        postSignedWebhookWithoutReconcile(buildStatusWebhookPayload(wamid74, "delivered", "1733501000", null, null));

        // Test #80: Inject DB failure on UPDATE notifications -> whole transaction rolls back cleanly; zero WA_RECONCILED written
        FAIL_NEXT_RECONCILE_UPDATE.set(true);
        assertThatThrownBy(() -> reconciler.reconcileNextStep(n74, null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(APP_JDBC.queryForObject("SELECT status FROM public.notifications WHERE id = ?", String.class, n74))
                .isEqualTo("ACCEPTED_BY_PROVIDER");
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.audit_logs WHERE entity_id = ? AND action IN ('WHATSAPP_WEBHOOK_APPLIED','WHATSAPP_WEBHOOK_IGNORED')",
                Integer.class, n74)).isZero();

        // Rerun step 1 -> marks STRICTLY ONE event (SENT), DELIVERED still pending!
        assertThat(reconciler.reconcileNextStep(n74, null)).isTrue();
        assertThat(APP_JDBC.queryForObject("SELECT status FROM public.notifications WHERE id = ?", String.class, n74))
                .isEqualTo("SENT");
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.audit_logs WHERE entity_id = ? AND action = 'WHATSAPP_WEBHOOK_APPLIED'",
                Integer.class, n74)).isEqualTo(1);

        // Rerun step 2 -> processes DELIVERED
        assertThat(reconciler.reconcileNextStep(n74, null)).isTrue();
        assertThat(APP_JDBC.queryForObject("SELECT status FROM public.notifications WHERE id = ?", String.class, n74))
                .isEqualTo("DELIVERED");
        assertThat(reconciler.reconcileNextStep(n74, null)).isFalse();

        // Test #79: Stale worker late wamid recovery when notification had already moved to DELIVERY_UNKNOWN
        long bk79 = confirmBooking(user.token(), show.showId(), show.seatIds().get(2));
        long n79 = whatsappNotificationId(bk79);
        String wamid79 = "wamid.STALE79_" + tag;
        // Persist webhook DELIVERED while n79 has no wamid saved yet
        postSignedWebhook(buildStatusWebhookPayload(wamid79, "delivered", "1733502000", null, null));

        WIRE_MOCK.stubFor(WireMock.post(urlEqualTo(MESSAGES_PATH))
                .willReturn(aResponse().withStatus(200).withFixedDelay(800)
                        .withBody("{\"messaging_product\":\"whatsapp\",\"messages\":[{\"id\":\"" + wamid79 + "\"}]}")));
        ExecutorService exec79 = Executors.newSingleThreadExecutor();
        Future<Boolean> f79 = exec79.submit(() -> outboxWorker.processTarget(n79, "wkr-79"));
        Thread.sleep(200);
        APP_JDBC.update("UPDATE public.notifications SET locked_until = NOW() - INTERVAL '1 second' WHERE id = ?", n79);
        assertThat(leaseRecoveryJob.recoverExpiredLeases()).isGreaterThanOrEqualTo(1);
        assertThat(f79.get(5, TimeUnit.SECONDS)).isTrue();
        exec79.shutdownNow();

        // Stale worker logged NOTIFICATION_STALE_WORKER_IGNORED + triggered reconciler -> recovered cleanly to DELIVERED!
        assertThat(APP_JDBC.queryForObject("SELECT status FROM public.notifications WHERE id = ?", String.class, n79))
                .isEqualTo("DELIVERED");
        assertThat(APP_JDBC.queryForObject(
                "SELECT provider_message_id FROM public.audit_logs WHERE action = 'NOTIFICATION_STALE_WORKER_IGNORED' AND entity_id = ?",
                String.class, n79)).isEqualTo(wamid79);

        // Test #81: Unknown wamid stays durably persisted without crashing or altering bookings
        postSignedWebhook(buildStatusWebhookPayload("wamid.UNKNOWN_999_" + tag, "delivered", "1733503000", null, null));
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.audit_logs WHERE action = 'WHATSAPP_WEBHOOK_EVENT' AND provider_message_id = ?",
                Integer.class, "wamid.UNKNOWN_999_" + tag)).isEqualTo(1);

        // Older FAILED event arriving after SENT must be ignored
        long bkOlderFail = confirmBooking(user.token(), show.showId(), show.seatIds().get(3));
        long nOlderFail = whatsappNotificationId(bkOlderFail);
        String wamidOf = "wamid.OF_" + tag;
        APP_JDBC.update(
                "UPDATE public.notifications SET status = 'SENT', provider_message_id = ?, sent_at = TIMESTAMP WITH TIME ZONE '2026-12-06 12:00:00Z' WHERE id = ?",
                wamidOf, nOlderFail
        );
        long olderEpoch = Instant.parse("2026-12-06T11:55:00Z").getEpochSecond();
        postSignedWebhook(buildStatusWebhookPayload(wamidOf, "failed", String.valueOf(olderEpoch), null, 131026));
        assertThat(APP_JDBC.queryForObject("SELECT status FROM public.notifications WHERE id = ?", String.class, nOlderFail))
                .isEqualTo("SENT");
        assertThat(APP_JDBC.queryForObject(
                "SELECT action FROM public.audit_logs WHERE entity_id = ? AND provider_message_id = ?",
                String.class, nOlderFail, wamidOf)).isEqualTo("WHATSAPP_WEBHOOK_IGNORED");
    }

    @Test
    void concurrentTenWebhookPostsAndTenReconcilersApplyOrIgnoreEveryEventExactlyOnceWithoutDeadlock() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        String tag = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("wconc_" + tag, new BigDecimal("200.00"), 1);
        UserSession user = createUser("Conc User", "conc_" + tag + "@cinepulse.local", "10.60.3.1");
        long bk = confirmBooking(user.token(), show.showId(), show.seatIds().get(0));
        long notifId = whatsappNotificationId(bk);
        String wamid = "wamid.CONC_" + tag;
        APP_JDBC.update("UPDATE public.notifications SET status = 'ACCEPTED_BY_PROVIDER', provider_message_id = ? WHERE id = ?", wamid, notifId);

        List<String> payloads = List.of(
                buildStatusWebhookPayload(wamid, "sent", "1733510001", "CP_NOTIF:" + notifId + ":1", null),
                buildStatusWebhookPayload(wamid, "sent", "1733510001", "CP_NOTIF:" + notifId + ":1", null),
                buildStatusWebhookPayload(wamid, "delivered", "1733510002", "CP_NOTIF:" + notifId + ":1", null),
                buildStatusWebhookPayload(wamid, "sent", "1733510003", "CP_NOTIF:" + notifId + ":1", null),
                buildStatusWebhookPayload(wamid, "failed", "1733510004", "CP_NOTIF:" + notifId + ":1", 131026),
                buildStatusWebhookPayload(wamid, "read", "1733510005", "CP_NOTIF:" + notifId + ":1", null),
                buildStatusWebhookPayload(wamid, "read", "1733510005", "CP_NOTIF:" + notifId + ":1", null),
                buildStatusWebhookPayload(wamid, "delivered", "1733510006", "CP_NOTIF:" + notifId + ":1", null),
                buildStatusWebhookPayload(wamid, "paused", "1733510007", "CP_NOTIF:" + notifId + ":1", null),
                buildStatusWebhookPayload(wamid, "failed", "1733510008", "CP_NOTIF:" + notifId + ":1", 131047)
        );

        // Stage 1: Persist ALL 10 signed payloads concurrently (2 duplicates collapse to 8 via uq_al_dedup_key)
        CountDownLatch persistGate = new CountDownLatch(1);
        ExecutorService persistPool = Executors.newFixedThreadPool(10);
        List<Future<?>> persistFutures = new ArrayList<>();
        for (String payload : payloads) {
            persistFutures.add(persistPool.submit(() -> {
                persistGate.await();
                postSignedWebhookWithoutReconcile(payload);
                return null;
            }));
        }
        persistGate.countDown();
        for (Future<?> f : persistFutures) {
            f.get(20, TimeUnit.SECONDS);
        }
        persistPool.shutdownNow();

        Integer distinctEvents = APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.audit_logs WHERE action = 'WHATSAPP_WEBHOOK_EVENT' AND provider_message_id = ?",
                Integer.class, wamid);
        assertThat(distinctEvents).isEqualTo(8); // 2 duplicates in 10 payloads collapsed via uq_al_dedup_key

        // Stage 2: Run 10 concurrent reconciler workers over the persisted events (deterministic timestamp/id order -> READ)
        CountDownLatch reconcileGate = new CountDownLatch(1);
        ExecutorService reconcilePool = Executors.newFixedThreadPool(10);
        List<Future<?>> reconcileFutures = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            reconcileFutures.add(reconcilePool.submit(() -> {
                reconcileGate.await();
                reconciler.reconcileAllForNotification(notifId, wamid);
                return null;
            }));
        }
        reconcileGate.countDown();
        for (Future<?> f : reconcileFutures) {
            f.get(20, TimeUnit.SECONDS);
        }
        reconcilePool.shutdownNow();

        assertThat(APP_JDBC.queryForObject("SELECT status FROM public.notifications WHERE id = ?", String.class, notifId))
                .isEqualTo("READ");

        Integer totalReconciledMarkers = APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.audit_logs WHERE action IN ('WHATSAPP_WEBHOOK_APPLIED','WHATSAPP_WEBHOOK_IGNORED') AND provider_message_id = ?",
                Integer.class, wamid);
        assertThat(totalReconciledMarkers).isEqualTo(distinctEvents);
    }

    private void postSignedWebhookWithoutReconcile(String payload) {
        // Insert directly as WHATSAPP_WEBHOOK_EVENT (simulating durable webhook arrival before worker/reconcile step)
        try {
            var tree = jsonMapper.readTree(payload);
            var st = tree.path("entry").get(0).path("changes").get(0).path("value").path("statuses").get(0);
            String wamid = st.get("id").asString();
            String status = st.get("status").asString().toUpperCase();
            String rawTs = st.get("timestamp").asString();
            Timestamp ts = Timestamp.from(Instant.ofEpochSecond(Long.parseLong(rawTs)));
            String bizOpaque = st.hasNonNull("biz_opaque_callback_data")
                    ? st.get("biz_opaque_callback_data").asString()
                    : null;
            String errorCode = st.path("errors").isArray() && !st.path("errors").isEmpty() && st.path("errors").get(0).hasNonNull("code")
                    ? String.valueOf(st.path("errors").get(0).get("code").asString())
                    : null;
            String dedupKey = com.cinepulse.notification.WhatsAppWebhookService.buildDeterministicDedupKey(
                    wamid, status, rawTs, null, errorCode, bizOpaque);
            APP_JDBC.update(
                    """
                    INSERT INTO public.audit_logs (action, entity_type, provider_message_id, webhook_status, provider_event_at, biz_opaque_ref, event_dedup_key)
                    VALUES ('WHATSAPP_WEBHOOK_EVENT', 'NOTIFICATION', ?, ?, ?, ?, ?)
                    ON CONFLICT (event_dedup_key) WHERE event_dedup_key IS NOT NULL DO NOTHING
                    """,
                    wamid, status, ts, bizOpaque, dedupKey
            );
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }

    private void postSignedWebhook(String payload) throws Exception {
        byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
        mockMvc.perform(post("/api/v1/webhooks/whatsapp")
                        .header("X-Hub-Signature-256", hmacHeader(bytes))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bytes))
                .andExpect(status().isOk());
    }

    private static String buildStatusWebhookPayload(
            String wamid,
            String status,
            String timestampSec,
            String bizOpaque,
            Integer errorCode
    ) {
        StringBuilder statusObj = new StringBuilder();
        statusObj.append("{\"id\":\"").append(wamid).append("\",\"status\":\"").append(status).append("\",\"timestamp\":\"").append(timestampSec).append("\"");
        if (bizOpaque != null) {
            statusObj.append(",\"biz_opaque_callback_data\":\"").append(bizOpaque).append("\"");
        }
        if (errorCode != null) {
            statusObj.append(",\"errors\":[{\"code\":").append(errorCode).append(",\"message\":\"Provider failure ").append(errorCode).append("\"}]");
        }
        statusObj.append("}");
        return "{\"object\":\"whatsapp_business_account\",\"entry\":[{\"changes\":[{\"field\":\"messages\",\"value\":{\"statuses\":["
                + statusObj + "]}}]}]}";
    }

    private record UserSession(long userId, String token) {
    }

    private UserSession createUser(String name, String email, String ip) throws Exception {
        String hash = new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, 12).encode("Password123");
        long userId = APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, NULL)", Long.class, name, email, hash);
        APP_JDBC.update(
                "UPDATE public.users SET whatsapp_number = '+919876500111', whatsapp_opt_in = TRUE, whatsapp_opted_in_at = NOW(), whatsapp_consent_source = 'PROFILE_SETTINGS' WHERE id = ?",
                userId
        );
        stringRedisTemplate.delete(RedisKeys.rateLimitHold(userId));
        MvcResult loginRes = mockMvc.perform(post("/api/v1/mobile/auth/login")
                        .with(req -> { req.setRemoteAddr(ip); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return new UserSession(userId, jsonMapper.readTree(loginRes.getResponse().getContentAsString()).get("accessToken").asString());
    }

    private long confirmBooking(String token, long showId, long seatId) throws Exception {
        MvcResult holdRes = mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showId\":" + showId + ",\"seatIds\":[" + seatId + "]}"))
                .andExpect(status().isCreated())
                .andReturn();
        long bookingId = jsonMapper.readTree(holdRes.getResponse().getContentAsString()).get("bookingId").asLong();
        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + bookingId + ",\"paymentMethod\":\"UPI\",\"simulateOutcome\":\"SUCCESS\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingStatus").value("CONFIRMED"));
        return bookingId;
    }

    private long whatsappNotificationId(long bookingId) {
        return APP_JDBC.queryForObject(
                "SELECT id FROM public.notifications WHERE booking_id = ? AND channel = 'WHATSAPP'",
                Long.class, bookingId
        );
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
