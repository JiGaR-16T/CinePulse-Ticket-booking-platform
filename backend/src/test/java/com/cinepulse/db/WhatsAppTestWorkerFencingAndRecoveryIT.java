package com.cinepulse.db;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.cinepulse.common.RedisKeys;
import com.cinepulse.notification.LeaseRecoveryJob;
import com.cinepulse.notification.MetaWhatsAppClient;
import com.cinepulse.notification.OutboxDispatchHook;
import com.cinepulse.notification.OutboxWorker;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.security.SecureRandom;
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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import com.github.tomakehurst.wiremock.client.WireMock;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class WhatsAppTestWorkerFencingAndRecoveryIT extends AbstractPostgresIT {

    private static final String ACCESS_TOKEN = "EAAG_IT_SECRET_ACCESS_TOKEN_XYZ_99";
    private static final String VERIFY_TOKEN = "IT_SECRET_VERIFY_TOKEN_XYZ_88";
    private static final String APP_SECRET = "IT_SECRET_APP_SECRET_XYZ_77";
    private static final String PHONE_ID = "1122334455";
    private static final String MESSAGES_PATH = "/v21.0/" + PHONE_ID + "/messages";

    private static final WireMockServer WIRE_MOCK = new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());
    private static final String TEST_JWT_SECRET = randomHex32();
    private static final String TEST_REFRESH_PEPPER = randomHex32();
    private static final String TEST_HMAC_KEY_1 = randomHex32();

    private static final AtomicLong CRASH_TARGET_ID = new AtomicLong(-1L);

    @TestConfiguration
    static class HookConfig {
        @Bean
        OutboxDispatchHook testCrashHook() {
            return (notificationId, attemptSeq) -> {
                if (CRASH_TARGET_ID.compareAndSet(notificationId, -1L)) {
                    throw new SimulatedMidFlightCrash("Simulated JVM worker crash right after seq " + attemptSeq);
                }
            };
        }
    }

    static class SimulatedMidFlightCrash extends RuntimeException {
        SimulatedMidFlightCrash(String msg) {
            super(msg);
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
        registry.add("cinepulse.whatsapp.use-template", () -> "false");
        registry.add("cinepulse.whatsapp.graph-base-url", WIRE_MOCK::baseUrl);
        registry.add("cinepulse.whatsapp.graph-api-version", () -> "v21.0");
        registry.add("cinepulse.whatsapp.phone-number-id", () -> PHONE_ID);
        registry.add("cinepulse.whatsapp.access-token", () -> ACCESS_TOKEN);
        registry.add("cinepulse.whatsapp.verify-token", () -> VERIFY_TOKEN);
        registry.add("cinepulse.whatsapp.app-secret", () -> APP_SECRET);
        registry.add("cinepulse.whatsapp.connect-timeout-ms", () -> "1500");
        registry.add("cinepulse.whatsapp.write-timeout-ms", () -> "1500");
        registry.add("cinepulse.whatsapp.read-timeout-ms", () -> "1200");
        registry.add("cinepulse.whatsapp.outbox-lease-seconds", () -> "10");
        registry.add("cinepulse.whatsapp.worker-enabled", () -> "false");
        registry.add("cinepulse.whatsapp.worker-batch-size", () -> "100");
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
    void resetState() {
        WIRE_MOCK.resetAll();
        CRASH_TARGET_ID.set(-1L);
        APP_JDBC.update(
                "UPDATE public.notifications SET status = 'FAILED', is_auto_retry_safe = FALSE, locked_by = NULL, locked_until = NULL, lease_token = NULL, next_retry_at = NULL WHERE channel = 'WHATSAPP' AND delivery_mode = 'TEST' AND status IN ('QUEUED', 'SENDING', 'FAILED')"
        );
    }

    @Test
    void testDeliveryModeIsolationIgnoresMockRowsConsentOptOutSkipsAndSecretsNeverLeak() throws Exception {
        String rawPhone = "+919876501234";
        Logger outboxLogger = (Logger) LoggerFactory.getLogger(OutboxWorker.class);
        Logger clientLogger = (Logger) LoggerFactory.getLogger(MetaWhatsAppClient.class);
        Logger leaseLogger = (Logger) LoggerFactory.getLogger(LeaseRecoveryJob.class);
        ListAppender<ILoggingEvent> logAppender = new ListAppender<>();
        logAppender.start();
        outboxLogger.addAppender(logAppender);
        clientLogger.addAppender(logAppender);
        leaseLogger.addAppender(logAppender);

        try {
            FixtureBuilder fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
            String tag = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
            FixtureBuilder.ShowFixture show = fx.createShowWithSeats("wiso_" + tag, new BigDecimal("200.00"), 3);

            UserSession optedUser = createUser("Opted User", "wo1_" + tag + "@cinepulse.local", rawPhone, true, "10.32.1.1");
            long bk1 = confirmBooking(optedUser.token(), show.showId(), show.seatIds().get(0));
            long notifOkId = whatsappNotificationId(bk1);

            // Insert a stray MOCK delivery_mode queued row to prove TEST worker skips non-TEST modes
            APP_JDBC.update(
                    """
                    INSERT INTO public.notifications (
                        user_id, booking_id, event_type, channel, delivery_mode, rendered_message,
                        idempotency_key, in_app_read, status, is_auto_retry_safe
                    ) VALUES (?, ?, 'BOOKING_CONFIRMED', 'WHATSAPP', 'MOCK', 'mock msg', ?, FALSE, 'QUEUED', FALSE)
                    """,
                    optedUser.userId(), bk1, "STRAY_MOCK:" + tag
            );

            // Opted-out before dispatch (confirm while opted-in, then user revokes consent via PUT /users/me)
            long bkOptOut = confirmBooking(optedUser.token(), show.showId(), show.seatIds().get(1));
            long notifOptOutId = whatsappNotificationId(bkOptOut);

            // Also test invalid E.164 phone check pre-dispatch
            UserSession invalidPhoneUser = createUser("Bad Phone User", "wbad_" + tag + "@cinepulse.local", "+919876501235", true, "10.32.1.2");
            long bkBadPhone = confirmBooking(invalidPhoneUser.token(), show.showId(), show.seatIds().get(2));
            long notifBadPhoneId = whatsappNotificationId(bkBadPhone);
            APP_JDBC.update("UPDATE public.users SET whatsapp_number = '9876543210' WHERE id = ?", invalidPhoneUser.userId());

            WIRE_MOCK.stubFor(WireMock.post(urlEqualTo(MESSAGES_PATH))
                    .willReturn(aResponse()
                            .withStatus(200)
                            .withHeader("Content-Type", "application/json")
                            .withBody("{\"messaging_product\":\"whatsapp\",\"messages\":[{\"id\":\"wamid.TEXT_01\"}]}")));

            assertThat(outboxWorker.processTarget(notifOkId, "wkr-single")).isTrue();
            Map<String, Object> okRow = APP_JDBC.queryForMap(
                    "SELECT status, delivery_mode, provider_message_id, last_reserved_attempt_seq, locked_by, locked_until, lease_token FROM public.notifications WHERE id = ?",
                    notifOkId
            );
            assertThat(okRow.get("status")).isEqualTo("ACCEPTED_BY_PROVIDER");
            assertThat(okRow.get("provider_message_id")).isEqualTo("wamid.TEXT_01");
            assertThat(okRow.get("last_reserved_attempt_seq")).isEqualTo(1);
            assertThat(okRow.get("locked_by")).isNull();
            assertThat(okRow.get("locked_until")).isNull();
            assertThat(okRow.get("lease_token")).isNull();

            // Revoke consent cleanly before dispatching bkOptOut
            mockMvc.perform(put("/api/v1/users/me")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + optedUser.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"Opted User\",\"whatsappNumber\":\"" + rawPhone + "\",\"whatsappOptIn\":false,\"ticketMode\":\"M_TICKET\",\"fbPreference\":false}"))
                    .andExpect(status().isOk());

            assertThat(outboxWorker.processTarget(notifOptOutId, "wkr-consent")).isTrue();
            Map<String, Object> skippedRow = APP_JDBC.queryForMap(
                    "SELECT status, is_auto_retry_safe, last_reserved_attempt_seq FROM public.notifications WHERE id = ?",
                    notifOptOutId
            );
            assertThat(skippedRow.get("status")).isEqualTo("SKIPPED_NO_CONSENT");
            assertThat(skippedRow.get("is_auto_retry_safe")).isEqualTo(false);
            assertThat(skippedRow.get("last_reserved_attempt_seq")).isEqualTo(0);

            assertThat(outboxWorker.processTarget(notifBadPhoneId, "wkr-bad-phone")).isTrue();
            Map<String, Object> skippedPhoneRow = APP_JDBC.queryForMap(
                    "SELECT status, is_auto_retry_safe, last_reserved_attempt_seq FROM public.notifications WHERE id = ?",
                    notifBadPhoneId
            );
            assertThat(skippedPhoneRow.get("status")).isEqualTo("SKIPPED_NO_CONSENT");
            assertThat(skippedPhoneRow.get("is_auto_retry_safe")).isEqualTo(false);
            assertThat(skippedPhoneRow.get("last_reserved_attempt_seq")).isEqualTo(0);

            // Only 1 WireMock call happened (for notifOkId; skipped + stray MOCK triggered 0 HTTP calls)
            WIRE_MOCK.verify(1, postRequestedFor(urlEqualTo(MESSAGES_PATH))
                    .withHeader("Authorization", equalTo("Bearer " + ACCESS_TOKEN))
                    .withRequestBody(matchingJsonPath("$.type", equalTo("text")))
                    .withRequestBody(matchingJsonPath("$.biz_opaque_callback_data", equalTo("CP_NOTIF:" + notifOkId + ":1"))));

            // Stray MOCK row remained untouched by TEST worker
            assertThat(outboxWorker.processBatch()).isZero();
            String strayStatus = APP_JDBC.queryForObject(
                    "SELECT status FROM public.notifications WHERE idempotency_key = ?",
                    String.class, "STRAY_MOCK:" + tag
            );
            assertThat(strayStatus).isEqualTo("QUEUED");

            // Check /notifications/me response + audit_logs + captured logs for zero leaked secrets or raw phone
            MvcResult apiRes = mockMvc.perform(get("/api/v1/notifications/me")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + optedUser.token()))
                    .andExpect(status().isOk())
                    .andReturn();
            String apiJson = apiRes.getResponse().getContentAsString();
            List<String> auditDetails = APP_JDBC.queryForList("SELECT COALESCE(details, '') FROM public.audit_logs", String.class);
            List<String> logMessages = logAppender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();

            assertThat(apiJson).doesNotContain(ACCESS_TOKEN, VERIFY_TOKEN, APP_SECRET, rawPhone);
            assertThat(auditDetails).noneMatch(d -> d.contains(ACCESS_TOKEN) || d.contains(VERIFY_TOKEN) || d.contains(APP_SECRET) || d.contains(rawPhone));
            assertThat(logMessages).noneMatch(m -> m.contains(ACCESS_TOKEN) || m.contains(VERIFY_TOKEN) || m.contains(APP_SECRET) || m.contains(rawPhone));
        } finally {
            outboxLogger.detachAppender(logAppender);
            clientLogger.detachAppender(logAppender);
            leaseLogger.detachAppender(logAppender);
            logAppender.stop();
        }
    }

    @Test
    void transientRetriesCapAtThreeFiveXxAndTimeoutSetDeliveryUnknownFourXxStopsAndBookingStaysConfirmed() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        String tag = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("wret_" + tag, new BigDecimal("200.00"), 5);

        UserSession user = createUser("Retry User", "wr_" + tag + "@cinepulse.local", "+919822334455", true, "10.32.2.1");
        long bkRetry = confirmBooking(user.token(), show.showId(), show.seatIds().get(0));
        long nRetry = whatsappNotificationId(bkRetry);

        // Attempt 1 (QUEUED -> FAILED via 429, retry_count=0, is_auto_retry_safe=true, ~1m backoff)
        WIRE_MOCK.stubFor(WireMock.post(urlEqualTo(MESSAGES_PATH))
                .willReturn(aResponse().withStatus(429).withBody("{\"error\":{\"code\":130429,\"message\":\"Throttle\"}}")));
        outboxWorker.processTarget(nRetry, "wkr-r0");
        Map<String, Object> r0 = APP_JDBC.queryForMap(
                "SELECT status, is_auto_retry_safe, retry_count, last_reserved_attempt_seq, EXTRACT(EPOCH FROM (next_retry_at - updated_at)) AS backoff_sec FROM public.notifications WHERE id = ?",
                nRetry
        );
        assertThat(r0)
                .containsEntry("status", "FAILED")
                .containsEntry("is_auto_retry_safe", true)
                .containsEntry("retry_count", 0)
                .containsEntry("last_reserved_attempt_seq", 1);
        assertThat(((Number) r0.get("backoff_sec")).doubleValue()).isBetween(50.0, 70.0);

        // 3 automatic retries on 429 -> verify 5m, 15m backoff and cap at retry_count=3, is_auto_retry_safe=false
        long[] expectedBackoffSecs = {300L, 900L};
        for (int r = 1; r <= 3; r++) {
            APP_JDBC.update("UPDATE public.notifications SET next_retry_at = NOW() - INTERVAL '1 second' WHERE id = ?", nRetry);
            assertThat(outboxWorker.processTarget(nRetry, "wkr-r" + r)).isTrue();
            if (r <= 2) {
                Double sec = APP_JDBC.queryForObject(
                        "SELECT EXTRACT(EPOCH FROM (next_retry_at - updated_at)) FROM public.notifications WHERE id = ?",
                        Double.class, nRetry
                );
                assertThat(sec).isBetween((double) (expectedBackoffSecs[r - 1] - 10), (double) (expectedBackoffSecs[r - 1] + 10));
            }
        }
        Map<String, Object> capped = APP_JDBC.queryForMap(
                "SELECT status, is_auto_retry_safe, retry_count, last_reserved_attempt_seq, next_retry_at FROM public.notifications WHERE id = ?",
                nRetry
        );
        assertThat(capped.get("status")).isEqualTo("FAILED");
        assertThat(capped.get("is_auto_retry_safe")).isEqualTo(false);
        assertThat(capped.get("retry_count")).isEqualTo(3);
        assertThat(capped.get("last_reserved_attempt_seq")).isEqualTo(4);
        assertThat(capped.get("next_retry_at")).isNull();
        assertThat(outboxWorker.processTarget(nRetry, "wkr-r4")).isFalse();

        // 5xx -> immediate DELIVERY_UNKNOWN with is_auto_retry_safe=false, 0 automatic retries, booking stays CONFIRMED
        long bk5xx = confirmBooking(user.token(), show.showId(), show.seatIds().get(3));
        long n5xx = whatsappNotificationId(bk5xx);
        WIRE_MOCK.stubFor(WireMock.post(urlEqualTo(MESSAGES_PATH))
                .willReturn(aResponse().withStatus(503).withBody("{\"error\":{\"code\":503,\"message\":\"Upstream busy\"}}")));
        assertThat(outboxWorker.processTarget(n5xx, "wkr-5xx")).isTrue();
        assertThat(APP_JDBC.queryForMap("SELECT status, is_auto_retry_safe, retry_count, next_retry_at, last_reserved_attempt_seq FROM public.notifications WHERE id = ?", n5xx))
                .containsEntry("status", "DELIVERY_UNKNOWN")
                .containsEntry("is_auto_retry_safe", false)
                .containsEntry("retry_count", 0)
                .containsEntry("next_retry_at", null)
                .containsEntry("last_reserved_attempt_seq", 1);
        assertThat(APP_JDBC.queryForMap("SELECT http_status, provider_status FROM public.notification_delivery_attempts WHERE notification_id = ?", n5xx))
                .containsEntry("http_status", 503)
                .containsEntry("provider_status", "unknown");
        assertThat(outboxWorker.processTarget(n5xx, "wkr-5xx-blocked")).isFalse();
        assertThat(APP_JDBC.queryForObject("SELECT status FROM public.bookings WHERE id = ?", String.class, bk5xx)).isEqualTo("CONFIRMED");
        assertThat(APP_JDBC.queryForObject("SELECT status FROM public.tickets WHERE booking_id = ?", String.class, bk5xx)).isEqualTo("ACTIVE");

        // 4xx non-retryable stops immediately; booking & ticket stay CONFIRMED / ACTIVE
        long bk4xx = confirmBooking(user.token(), show.showId(), show.seatIds().get(1));
        long n4xx = whatsappNotificationId(bk4xx);
        WIRE_MOCK.stubFor(WireMock.post(urlEqualTo(MESSAGES_PATH))
                .willReturn(aResponse().withStatus(400).withBody("{\"error\":{\"code\":131030,\"message\":\"Bad recipient\"}}")));
        outboxWorker.processTarget(n4xx, "wkr-4xx");
        assertThat(APP_JDBC.queryForMap("SELECT status, is_auto_retry_safe, last_reserved_attempt_seq FROM public.notifications WHERE id = ?", n4xx))
                .containsEntry("status", "FAILED")
                .containsEntry("is_auto_retry_safe", false)
                .containsEntry("last_reserved_attempt_seq", 1);
        assertThat(APP_JDBC.queryForObject("SELECT status FROM public.bookings WHERE id = ?", String.class, bk4xx)).isEqualTo("CONFIRMED");
        assertThat(APP_JDBC.queryForObject("SELECT status FROM public.tickets WHERE booking_id = ?", String.class, bk4xx)).isEqualTo("ACTIVE");

        // Read timeout -> DELIVERY_UNKNOWN + is_auto_retry_safe=false
        long bkTo = confirmBooking(user.token(), show.showId(), show.seatIds().get(2));
        long nTo = whatsappNotificationId(bkTo);
        WIRE_MOCK.stubFor(WireMock.post(urlEqualTo(MESSAGES_PATH))
                .willReturn(aResponse().withStatus(200).withFixedDelay(2200).withBody("{}")));
        outboxWorker.processTarget(nTo, "wkr-to");
        assertThat(APP_JDBC.queryForMap("SELECT status, is_auto_retry_safe FROM public.notifications WHERE id = ?", nTo))
                .containsEntry("status", "DELIVERY_UNKNOWN")
                .containsEntry("is_auto_retry_safe", false);
        assertThat(APP_JDBC.queryForObject("SELECT error_code FROM public.notification_delivery_attempts WHERE notification_id = ?", String.class, nTo))
                .isEqualTo("READ_TIMEOUT");
        assertThat(APP_JDBC.queryForObject("SELECT status FROM public.bookings WHERE id = ?", String.class, bkTo)).isEqualTo("CONFIRMED");
        assertThat(APP_JDBC.queryForObject("SELECT status FROM public.tickets WHERE booking_id = ?", String.class, bkTo)).isEqualTo("ACTIVE");

        // Missing wamid on 200 -> DELIVERY_UNKNOWN + is_auto_retry_safe=false; booking & ticket stay CONFIRMED / ACTIVE
        long bkMiss = confirmBooking(user.token(), show.showId(), show.seatIds().get(4));
        long nMiss = whatsappNotificationId(bkMiss);
        WIRE_MOCK.stubFor(WireMock.post(urlEqualTo(MESSAGES_PATH))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"messaging_product\":\"whatsapp\"}")));
        outboxWorker.processTarget(nMiss, "wkr-missing-wamid");
        assertThat(APP_JDBC.queryForMap("SELECT status, is_auto_retry_safe FROM public.notifications WHERE id = ?", nMiss))
                .containsEntry("status", "DELIVERY_UNKNOWN")
                .containsEntry("is_auto_retry_safe", false);
        assertThat(APP_JDBC.queryForObject("SELECT error_code FROM public.notification_delivery_attempts WHERE notification_id = ?", String.class, nMiss))
                .isEqualTo("MISSING_WAMID");
        assertThat(APP_JDBC.queryForObject("SELECT status FROM public.bookings WHERE id = ?", String.class, bkMiss)).isEqualTo("CONFIRMED");
        assertThat(APP_JDBC.queryForObject("SELECT status FROM public.tickets WHERE booking_id = ?", String.class, bkMiss)).isEqualTo("ACTIVE");
    }

    @Test
    void staleWorkerPastExpiredLeaseCannotOverwriteDeliveryUnknownAndLogsIgnoredWithoutLeakingLeaseToken() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        String tag = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("wstale_" + tag, new BigDecimal("200.00"), 1);

        UserSession user = createUser("Stale User", "ws_" + tag + "@cinepulse.local", "+919833445566", true, "10.32.3.1");
        long bkId = confirmBooking(user.token(), show.showId(), show.seatIds().get(0));
        long notifId = whatsappNotificationId(bkId);

        // WireMock replies 200 after 900ms (< 1200ms read timeout) while lease expires due to worker pause
        WIRE_MOCK.stubFor(WireMock.post(urlEqualTo(MESSAGES_PATH))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withFixedDelay(900)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"messaging_product\":\"whatsapp\",\"messages\":[{\"id\":\"wamid.LATE_STALE_99\"}]}")));

        ExecutorService exec = Executors.newSingleThreadExecutor();
        Future<Boolean> workerFuture = exec.submit(() -> outboxWorker.processTarget(notifId, "wkr-slow"));

        // Wait until worker enters SENDING and holds a valid lease_token
        UUID capturedLeaseToken = null;
        long waitDeadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < waitDeadline) {
            Map<String, Object> row = APP_JDBC.queryForMap(
                    "SELECT status, lease_token FROM public.notifications WHERE id = ?", notifId);
            if ("SENDING".equals(row.get("status")) && row.get("lease_token") != null) {
                capturedLeaseToken = (UUID) row.get("lease_token");
                break;
            }
            Thread.sleep(20);
        }
        assertThat(capturedLeaseToken).isNotNull();

        // Simulate worker pause exceeding lease deadline + trigger LeaseRecoveryJob twice (second finds 0)
        APP_JDBC.update("UPDATE public.notifications SET locked_until = NOW() - INTERVAL '1 second' WHERE id = ?", notifId);
        int recovered = leaseRecoveryJob.recoverExpiredLeases();
        assertThat(recovered).isGreaterThanOrEqualTo(1);
        assertThat(leaseRecoveryJob.recoverExpiredLeases()).isZero();

        assertThat(APP_JDBC.queryForMap(
                "SELECT status, is_auto_retry_safe, locked_by, locked_until, lease_token FROM public.notifications WHERE id = ?", notifId))
                .containsEntry("status", "DELIVERY_UNKNOWN")
                .containsEntry("is_auto_retry_safe", false)
                .containsEntry("locked_by", null)
                .containsEntry("locked_until", null)
                .containsEntry("lease_token", null);

        // Wait for late worker completion to finish its HTTP call and attempt fenced update
        assertThat(workerFuture.get(5, TimeUnit.SECONDS)).isTrue();
        exec.shutdownNow();

        // Notification remains DELIVERY_UNKNOWN, zero extra attempts added, and audit_logs captures both audit events WITHOUT raw lease_token
        assertThat(APP_JDBC.queryForObject("SELECT status FROM public.notifications WHERE id = ?", String.class, notifId))
                .isEqualTo("DELIVERY_UNKNOWN");
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.notification_delivery_attempts WHERE notification_id = ?", Integer.class, notifId))
                .isZero();

        List<Map<String, Object>> staleAudits = APP_JDBC.queryForList(
                "SELECT action, provider_message_id, biz_opaque_ref, details FROM public.audit_logs WHERE entity_type = 'NOTIFICATION' AND entity_id = ? ORDER BY id ASC",
                notifId
        );
        assertThat(staleAudits).extracting(r -> (String) r.get("action"))
                .contains("NOTIFICATION_ATTEMPT_RESERVED", "NOTIFICATION_SENDING_LEASE_EXPIRED", "NOTIFICATION_STALE_WORKER_IGNORED");

        Map<String, Object> ignoredAudit = staleAudits.stream()
                .filter(r -> "NOTIFICATION_STALE_WORKER_IGNORED".equals(r.get("action")))
                .findFirst()
                .orElseThrow();
        assertThat(ignoredAudit.get("provider_message_id")).isEqualTo("wamid.LATE_STALE_99");
        assertThat(ignoredAudit.get("biz_opaque_ref")).isEqualTo("CP_NOTIF:" + notifId + ":1");

        String rawLeaseStr = capturedLeaseToken.toString();
        assertThat(staleAudits).noneMatch(r -> String.valueOf(r.get("details")).contains(rawLeaseStr));
    }

    @Test
    void midFlightCrashAfterReservationMaintainsMonotonicSequenceOnRecoveryAndRetry() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        String tag = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("wcrash_" + tag, new BigDecimal("200.00"), 1);

        UserSession user = createUser("Crash User", "wc_" + tag + "@cinepulse.local", "+919844556677", true, "10.32.4.1");
        long bkId = confirmBooking(user.token(), show.showId(), show.seatIds().get(0));
        long notifId = whatsappNotificationId(bkId);

        CRASH_TARGET_ID.set(notifId);
        try {
            outboxWorker.processTarget(notifId, "wkr-crash");
        } catch (SimulatedMidFlightCrash expected) {
            // Expected simulated crash between Phase B commit and Phase C HTTP
        }

        WIRE_MOCK.verify(0, postRequestedFor(urlEqualTo(MESSAGES_PATH)));
        assertThat(APP_JDBC.queryForMap("SELECT status, last_reserved_attempt_seq FROM public.notifications WHERE id = ?", notifId))
                .containsEntry("status", "SENDING")
                .containsEntry("last_reserved_attempt_seq", 1);
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.notification_delivery_attempts WHERE notification_id = ?", Integer.class, notifId))
                .isZero();

        // Expire lease & run recovery
        APP_JDBC.update("UPDATE public.notifications SET locked_until = NOW() - INTERVAL '1 second' WHERE id = ?", notifId);
        leaseRecoveryJob.recoverExpiredLeases();

        // Simulate subsequent manual retry re-queue: must allocate seq 2, NEVER reuse 1
        APP_JDBC.update("UPDATE public.notifications SET status = 'QUEUED' WHERE id = ?", notifId);
        WIRE_MOCK.stubFor(WireMock.post(urlEqualTo(MESSAGES_PATH))
                .willReturn(aResponse().withStatus(200).withBody("{\"messaging_product\":\"whatsapp\",\"messages\":[{\"id\":\"wamid.RETRY_2\"}]}")));

        assertThat(outboxWorker.processTarget(notifId, "wkr-after-crash")).isTrue();
        assertThat(APP_JDBC.queryForMap("SELECT status, last_reserved_attempt_seq, provider_message_id FROM public.notifications WHERE id = ?", notifId))
                .containsEntry("status", "ACCEPTED_BY_PROVIDER")
                .containsEntry("last_reserved_attempt_seq", 2)
                .containsEntry("provider_message_id", "wamid.RETRY_2");
        assertThat(APP_JDBC.queryForList(
                "SELECT attempt_number FROM public.notification_delivery_attempts WHERE notification_id = ?", Integer.class, notifId))
                .containsExactly(2);
    }

    @Test
    void threeParallelWorkersSkipLockedDispatchFiftyNotificationsExactlyOnce() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        String tag = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("wconc_" + tag, new BigDecimal("200.00"), 1);
        UserSession user = createUser("Batch User", "wb_" + tag + "@cinepulse.local", "+919855667788", true, "10.32.5.1");
        long bkBase = confirmBooking(user.token(), show.showId(), show.seatIds().get(0));
        // Clear the initial single row and insert 50 clean TEST rows to test 3-worker SKIP LOCKED contention
        APP_JDBC.update("UPDATE public.notifications SET status = 'FAILED', is_auto_retry_safe = FALSE WHERE booking_id = ? AND channel = 'WHATSAPP'", bkBase);

        List<Long> ids = new ArrayList<>(50);
        for (int i = 0; i < 50; i++) {
            Long id = APP_JDBC.queryForObject(
                    """
                    INSERT INTO public.notifications (
                        user_id, booking_id, event_type, channel, delivery_mode, destination_masked,
                        template_name, rendered_message, idempotency_key, in_app_read, status, is_auto_retry_safe
                    ) VALUES (?, ?, 'BOOKING_CONFIRMED', 'WHATSAPP', 'TEST', '+91******7788',
                              'cinepulse_booking_confirmed_v1', ?, ?, FALSE, 'QUEUED', FALSE)
                    RETURNING id
                    """,
                    Long.class,
                    user.userId(), bkBase, "Batch test #" + i, "BATCH:" + tag + ":" + i
            );
            ids.add(id);
        }

        WIRE_MOCK.stubFor(WireMock.post(urlEqualTo(MESSAGES_PATH))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"messaging_product\":\"whatsapp\",\"messages\":[{\"id\":\"wamid.BATCH_OK\"}]}")));

        CountDownLatch startGate = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(3);
        AtomicInteger claimedTotal = new AtomicInteger(0);
        List<Future<?>> futures = new ArrayList<>();
        for (int w = 1; w <= 3; w++) {
            final String wName = "batch-worker-" + w;
            futures.add(pool.submit(() -> {
                startGate.await();
                while (outboxWorker.processSingleAvailable(wName)) {
                    claimedTotal.incrementAndGet();
                }
                return null;
            }));
        }
        startGate.countDown();
        for (Future<?> f : futures) {
            f.get(30, TimeUnit.SECONDS);
        }
        pool.shutdownNow();

        assertThat(claimedTotal.get()).isEqualTo(50);
        WIRE_MOCK.verify(50, postRequestedFor(urlEqualTo(MESSAGES_PATH)));

        Integer acceptedCount = APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.notifications WHERE id = ANY(?) AND status = 'ACCEPTED_BY_PROVIDER' AND last_reserved_attempt_seq = 1",
                Integer.class,
                (Object) ids.toArray(new Long[0])
        );
        assertThat(acceptedCount).isEqualTo(50);

        Integer attemptCount = APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.notification_delivery_attempts WHERE notification_id = ANY(?) AND attempt_number = 1",
                Integer.class,
                (Object) ids.toArray(new Long[0])
        );
        assertThat(attemptCount).isEqualTo(50);
    }

    private record UserSession(long userId, String token) {
    }

    private UserSession createUser(String name, String email, String whatsappNumber, boolean optIn, String ip) throws Exception {
        String hash = new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, 12).encode("Password123");
        long userId = APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, NULL)", Long.class, name, email, hash);
        APP_JDBC.update(
                "UPDATE public.users SET whatsapp_number = ?, whatsapp_opt_in = ?, whatsapp_opted_in_at = NOW(), whatsapp_consent_source = 'PROFILE_SETTINGS' WHERE id = ?",
                whatsappNumber, optIn, userId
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
        Long id = APP_JDBC.queryForObject(
                "SELECT id FROM public.notifications WHERE booking_id = ? AND channel = 'WHATSAPP'",
                Long.class, bookingId
        );
        assertThat(id).isNotNull();
        return id;
    }

    private static String randomHex32() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
