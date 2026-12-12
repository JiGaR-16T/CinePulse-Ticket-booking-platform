package com.cinepulse.notification;

import com.cinepulse.common.AuditService;
import com.cinepulse.config.AppProperties;
import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.messaging.AndroidConfig;
import com.google.firebase.messaging.AndroidNotification;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.FirebaseMessagingException;
import com.google.firebase.messaging.Message;
import com.google.firebase.messaging.MessagingErrorCode;
import com.google.firebase.messaging.Notification;
import com.google.firebase.messaging.WebpushConfig;
import com.google.firebase.messaging.WebpushFcmOptions;
import com.google.firebase.messaging.WebpushNotification;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Profile;
import org.springframework.core.task.TaskExecutor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.io.ByteArrayInputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Dispatches Firebase Cloud Messaging push notifications after booking transaction commit.
 * Never throws or rolls back booking transactions; persists idempotent outbox state and
 * retries transient FCM errors asynchronously.
 */
@Service
@Profile("!foundation-smoke")
public class FirebasePushDispatcher {

    private static final Logger log = LoggerFactory.getLogger(FirebasePushDispatcher.class);
    private static final int MAX_ATTEMPTS = 5;
    private static final String ANDROID_CHANNEL_ID = "cinepulse_bookings";

    private static final String INSERT_OUTBOX_SQL = """
            INSERT INTO public.push_notification_outbox (
                user_id, booking_id, notification_type, title, body,
                movie_name, theatre_name, booking_reference, target_route,
                status, attempt_count, next_retry_at, created_at, updated_at
            )
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING', 0, NOW(), NOW(), NOW())
            ON CONFLICT (booking_id, notification_type) DO NOTHING
            """;

    private static final String SELECT_OUTBOX_BY_BOOKING_SQL = """
            SELECT id, user_id, booking_id, notification_type, title, body,
                   movie_name, theatre_name, booking_reference, target_route,
                   status, attempt_count
            FROM public.push_notification_outbox
            WHERE booking_id = ?
              AND notification_type = ?
            """;

    private static final String SELECT_DUE_OUTBOX_SQL = """
            SELECT id, user_id, booking_id, notification_type, title, body,
                   movie_name, theatre_name, booking_reference, target_route,
                   status, attempt_count
            FROM public.push_notification_outbox
            WHERE status IN ('PENDING', 'PARTIAL')
              AND next_retry_at <= NOW()
              AND attempt_count < ?
            ORDER BY next_retry_at ASC
            LIMIT 25
            """;

    private static final String UPDATE_OUTBOX_SQL = """
            UPDATE public.push_notification_outbox
            SET status = ?,
                attempt_count = ?,
                last_error = ?,
                next_retry_at = ?,
                sent_at = COALESCE(?, sent_at),
                updated_at = NOW()
            WHERE id = ?
            """;

    public record PushNotificationEvent(
            long userId,
            long bookingId,
            String eventType,
            String title,
            String body,
            String bookingReference,
            String movieName,
            String theatreName,
            String route
    ) {
        public PushNotificationEvent(
                long userId,
                long bookingId,
                String eventType,
                String title,
                String body,
                String bookingReference
        ) {
            this(userId, bookingId, eventType, title, body, bookingReference, null, null,
                    "/bookings/" + bookingId + "/confirmation");
        }
    }

    public record PushSendOutcome(boolean success, boolean invalidToken, String errorCode) {
        public static PushSendOutcome ok() {
            return new PushSendOutcome(true, false, null);
        }

        public static PushSendOutcome failure(boolean invalidToken, String errorCode) {
            return new PushSendOutcome(false, invalidToken, errorCode);
        }
    }

    @FunctionalInterface
    public interface PushTransport {
        PushSendOutcome send(String token, String title, String body, Map<String, String> data);
    }

    private record OutboxRow(
            long id,
            long userId,
            long bookingId,
            String notificationType,
            String title,
            String body,
            String movieName,
            String theatreName,
            String bookingReference,
            String targetRoute,
            String status,
            int attemptCount
    ) {
    }

    private final AppProperties appProperties;
    private final PushTokenService pushTokenService;
    private final AuditService auditService;
    private final JdbcTemplate jdbcTemplate;
    private final TaskExecutor pushOutboxExecutor;
    private final PushTransport transport;
    private volatile FirebaseApp firebaseApp;

    @Autowired
    public FirebasePushDispatcher(
            AppProperties appProperties,
            PushTokenService pushTokenService,
            AuditService auditService,
            JdbcTemplate jdbcTemplate,
            @Autowired(required = false) @Qualifier("pushOutboxExecutor") TaskExecutor pushOutboxExecutor
    ) {
        this.appProperties = appProperties;
        this.pushTokenService = pushTokenService;
        this.auditService = auditService;
        this.jdbcTemplate = jdbcTemplate;
        this.pushOutboxExecutor = pushOutboxExecutor;
        this.transport = this::sendViaFirebaseSdk;
    }

    FirebasePushDispatcher(
            AppProperties appProperties,
            PushTokenService pushTokenService,
            AuditService auditService,
            PushTransport transport
    ) {
        this.appProperties = appProperties;
        this.pushTokenService = pushTokenService;
        this.auditService = auditService;
        this.jdbcTemplate = null;
        this.pushOutboxExecutor = null;
        this.transport = transport;
    }

    @PostConstruct
    void logStartupStatus() {
        if (!appProperties.firebase().enabled()) {
            log.warn("Firebase Cloud Messaging (FCM) is DISABLED (FIREBASE_ENABLED=false); push notifications degrade safely without affecting bookings.");
            return;
        }
        if (!appProperties.firebase().isConfigured()) {
            log.warn("Firebase Cloud Messaging (FCM) is enabled but credentials are missing (set FIREBASE_CREDENTIALS_FILE or FIREBASE_CREDENTIALS_BASE64); push delivery is disabled.");
            return;
        }
        FirebaseApp app = getOrInitFirebaseApp();
        if (app != null) {
            log.info("Firebase Cloud Messaging (FCM) Admin SDK initialized successfully.");
        }
    }

    /**
     * Enqueues a push notification row inside the active booking transaction.
     * The (booking_id, notification_type) unique constraint guarantees idempotency.
     */
    public void enqueueBookingOutbox(PushNotificationEvent event) {
        if (jdbcTemplate == null || event == null) {
            return;
        }
        String route = (event.route() == null || event.route().isBlank())
                ? "/bookings/" + event.bookingId() + "/confirmation"
                : event.route();
        jdbcTemplate.update(
                INSERT_OUTBOX_SQL,
                event.userId(),
                event.bookingId(),
                event.eventType(),
                event.title(),
                event.body(),
                event.movieName(),
                event.theatreName(),
                event.bookingReference(),
                route
        );
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onPushNotificationEvent(PushNotificationEvent event) {
        if (pushOutboxExecutor != null) {
            pushOutboxExecutor.execute(() -> dispatch(event));
        } else {
            dispatch(event);
        }
    }

    @Scheduled(fixedDelayString = "${cinepulse.push.retry-interval-ms:30000}")
    public void processPendingOutboxRetries() {
        if (jdbcTemplate == null || !appProperties.firebase().isConfigured()) {
            return;
        }
        try {
            List<OutboxRow> dueRows = jdbcTemplate.query(
                    SELECT_DUE_OUTBOX_SQL,
                    (rs, rowNum) -> new OutboxRow(
                            rs.getLong("id"),
                            rs.getLong("user_id"),
                            rs.getLong("booking_id"),
                            rs.getString("notification_type"),
                            rs.getString("title"),
                            rs.getString("body"),
                            rs.getString("movie_name"),
                            rs.getString("theatre_name"),
                            rs.getString("booking_reference"),
                            rs.getString("target_route"),
                            rs.getString("status"),
                            rs.getInt("attempt_count")
                    ),
                    MAX_ATTEMPTS
            );
            for (OutboxRow row : dueRows) {
                dispatchOutboxRow(row);
            }
        } catch (RuntimeException ex) {
            log.warn("Push outbox retry sweep failed safely: {}", ex.getMessage());
        }
    }

    public void dispatch(PushNotificationEvent event) {
        try {
            OutboxRow outboxRow = loadOutboxRow(event.bookingId(), event.eventType());
            if (outboxRow != null) {
                if ("SENT".equals(outboxRow.status()) || "FAILED".equals(outboxRow.status())) {
                    return;
                }
                dispatchOutboxRow(outboxRow);
                return;
            }
            dispatchDirect(event);
        } catch (RuntimeException ex) {
            log.warn("Push dispatch failed safely for bookingId={} eventType={}: {}",
                    event.bookingId(), event.eventType(), ex.getMessage());
        }
    }

    public PushDtos.PushTestResponse sendTestNotification(long userId) {
        List<PushTokenService.ActivePushTarget> targets = resolveTargets(userId);
        if (targets.isEmpty()) {
            return new PushDtos.PushTestResponse(
                    0, 0, 0, appProperties.firebase().isConfigured(),
                    "No active registered devices found for your account."
            );
        }
        if (!appProperties.firebase().isConfigured()) {
            return new PushDtos.PushTestResponse(
                    targets.size(), 0, 0, false,
                    "Firebase Admin credentials are not configured on the backend."
            );
        }

        int sent = 0;
        int failed = 0;
        for (PushTokenService.ActivePushTarget target : targets) {
            Map<String, String> data = Map.of(
                    "notificationType", "TEST_PUSH",
                    "route", "/profile",
                    "platform", target.platform()
            );
            PushSendOutcome outcome = transport.send(
                    target.token(),
                    "CinePulse Test Notification 🎬",
                    "Push notifications are active on this device.",
                    data
            );
            if (outcome.success()) {
                sent++;
            } else {
                failed++;
                if (outcome.invalidToken()) {
                    pushTokenService.markTokenInactive(target.token());
                }
            }
        }
        return new PushDtos.PushTestResponse(
                targets.size(), sent, failed, true,
                sent > 0
                        ? "Test notification dispatched to " + sent + " device(s)."
                        : "Test notification failed to deliver; check device token validity."
        );
    }

    private void dispatchOutboxRow(OutboxRow row) {
        List<PushTokenService.ActivePushTarget> targets = resolveTargets(row.userId());
        if (targets.isEmpty()) {
            updateOutboxStatus(row.id(), "SENT", row.attemptCount() + 1, null, Instant.now(), Instant.now());
            return;
        }
        if (!appProperties.firebase().isConfigured()) {
            auditService.record(
                    row.userId(),
                    "PUSH_SKIPPED_UNCONFIGURED",
                    "BOOKING",
                    row.bookingId(),
                    Map.of("eventType", row.notificationType(), "tokenCount", targets.size())
            );
            return;
        }

        int sentCount = 0;
        int transientFailed = 0;
        int permanentInvalid = 0;
        String lastError = null;

        for (PushTokenService.ActivePushTarget target : targets) {
            Map<String, String> data = buildPayloadData(
                    row.notificationType(),
                    row.bookingId(),
                    row.bookingReference(),
                    row.movieName(),
                    row.theatreName(),
                    row.targetRoute(),
                    target.platform()
            );
            PushSendOutcome outcome = transport.send(target.token(), row.title(), row.body(), data);
            if (outcome.success()) {
                sentCount++;
            } else if (outcome.invalidToken()) {
                permanentInvalid++;
                lastError = outcome.errorCode();
                pushTokenService.markTokenInactive(target.token());
                log.info("Deactivated invalid FCM token={} for userId={}", PushTokenService.maskToken(target.token()), row.userId());
            } else {
                transientFailed++;
                lastError = outcome.errorCode();
            }
        }

        int nextAttempt = row.attemptCount() + 1;
        Instant now = Instant.now();
        String newStatus;
        Instant sentAt = null;
        Instant nextRetryAt = now.plusSeconds(backoffSeconds(nextAttempt));

        if (transientFailed == 0) {
            newStatus = "SENT";
            sentAt = now;
        } else if (nextAttempt >= MAX_ATTEMPTS) {
            newStatus = sentCount > 0 ? "PARTIAL" : "FAILED";
        } else {
            newStatus = sentCount > 0 ? "PARTIAL" : "PENDING";
        }

        updateOutboxStatus(row.id(), newStatus, nextAttempt, lastError, nextRetryAt, sentAt);
        String action = sentCount > 0 ? "PUSH_DISPATCHED" : "PUSH_FAILED";
        auditService.record(
                row.userId(),
                action,
                "BOOKING",
                row.bookingId(),
                Map.of(
                        "eventType", row.notificationType(),
                        "sentCount", sentCount,
                        "failedCount", transientFailed + permanentInvalid
                )
        );
    }

    private void dispatchDirect(PushNotificationEvent event) {
        List<PushTokenService.ActivePushTarget> targets = resolveTargets(event.userId());
        if (targets.isEmpty()) {
            return;
        }
        if (!appProperties.firebase().isConfigured()) {
            auditService.record(
                    event.userId(),
                    "PUSH_SKIPPED_UNCONFIGURED",
                    "BOOKING",
                    event.bookingId(),
                    Map.of("eventType", event.eventType(), "tokenCount", targets.size())
            );
            return;
        }

        int sentCount = 0;
        int failedCount = 0;
        for (PushTokenService.ActivePushTarget target : targets) {
            Map<String, String> data = buildPayloadData(
                    event.eventType(),
                    event.bookingId(),
                    event.bookingReference(),
                    event.movieName(),
                    event.theatreName(),
                    event.route(),
                    target.platform()
            );
            PushSendOutcome outcome = transport.send(target.token(), event.title(), event.body(), data);
            if (outcome.success()) {
                sentCount++;
            } else {
                failedCount++;
                if (outcome.invalidToken()) {
                    pushTokenService.markTokenInactive(target.token());
                }
            }
        }

        String action = sentCount > 0 ? "PUSH_DISPATCHED" : "PUSH_FAILED";
        auditService.record(
                event.userId(),
                action,
                "BOOKING",
                event.bookingId(),
                Map.of(
                        "eventType", event.eventType(),
                        "sentCount", sentCount,
                        "failedCount", failedCount
                )
        );
    }

    private List<PushTokenService.ActivePushTarget> resolveTargets(long userId) {
        List<PushTokenService.ActivePushTarget> targets = pushTokenService.findActiveTargetsForUser(userId);
        if (targets != null && !targets.isEmpty()) {
            return targets;
        }
        List<String> legacyTokens = pushTokenService.findActiveTokensForUser(userId);
        if (legacyTokens == null || legacyTokens.isEmpty()) {
            return List.of();
        }
        return legacyTokens.stream()
                .map(token -> new PushTokenService.ActivePushTarget(0L, "ANDROID", token, null))
                .toList();
    }

    private OutboxRow loadOutboxRow(long bookingId, String notificationType) {
        if (jdbcTemplate == null) {
            return null;
        }
        List<OutboxRow> rows = jdbcTemplate.query(
                SELECT_OUTBOX_BY_BOOKING_SQL,
                (rs, rowNum) -> new OutboxRow(
                        rs.getLong("id"),
                        rs.getLong("user_id"),
                        rs.getLong("booking_id"),
                        rs.getString("notification_type"),
                        rs.getString("title"),
                        rs.getString("body"),
                        rs.getString("movie_name"),
                        rs.getString("theatre_name"),
                        rs.getString("booking_reference"),
                        rs.getString("target_route"),
                        rs.getString("status"),
                        rs.getInt("attempt_count")
                ),
                bookingId,
                notificationType
        );
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private void updateOutboxStatus(
            long outboxId,
            String status,
            int attemptCount,
            String lastError,
            Instant nextRetryAt,
            Instant sentAt
    ) {
        if (jdbcTemplate == null) {
            return;
        }
        jdbcTemplate.update(
                UPDATE_OUTBOX_SQL,
                status,
                attemptCount,
                lastError,
                Timestamp.from(nextRetryAt),
                sentAt == null ? null : Timestamp.from(sentAt),
                outboxId
        );
    }

    private static Map<String, String> buildPayloadData(
            String notificationType,
            long bookingId,
            String bookingReference,
            String movieName,
            String theatreName,
            String route,
            String platform
    ) {
        Map<String, String> data = new HashMap<>();
        data.put("notificationType", notificationType == null ? "BOOKING_CONFIRMED" : notificationType);
        data.put("eventType", notificationType == null ? "BOOKING_CONFIRMED" : notificationType);
        data.put("bookingId", String.valueOf(bookingId));
        data.put("bookingReference", bookingReference == null ? "" : bookingReference);
        data.put("movieName", movieName == null ? "" : movieName);
        data.put("theatreName", theatreName == null ? "" : theatreName);
        data.put("route", (route == null || route.isBlank()) ? "/bookings/" + bookingId + "/confirmation" : route);
        data.put("platform", platform == null ? "ANDROID" : platform);
        return Map.copyOf(data);
    }

    private static long backoffSeconds(int attempt) {
        return switch (attempt) {
            case 1 -> 30L;
            case 2 -> 120L;
            case 3 -> 300L;
            default -> 900L;
        };
    }

    private PushSendOutcome sendViaFirebaseSdk(String token, String title, String body, Map<String, String> data) {
        try {
            FirebaseApp app = getOrInitFirebaseApp();
            if (app == null) {
                return PushSendOutcome.failure(false, "FIREBASE_NOT_INITIALIZED");
            }
            String platform = data.getOrDefault("platform", "ANDROID");
            String route = data.getOrDefault("route", "/");

            Message.Builder builder = Message.builder()
                    .setToken(token)
                    .setNotification(Notification.builder().setTitle(title).setBody(body).build())
                    .putAllData(data);

            if ("WEB".equalsIgnoreCase(platform)) {
                builder.setWebpushConfig(WebpushConfig.builder()
                        .setNotification(WebpushNotification.builder()
                                .setTitle(title)
                                .setBody(body)
                                .build())
                        .setFcmOptions(WebpushFcmOptions.builder()
                                .setLink(route)
                                .build())
                        .build());
            } else {
                builder.setAndroidConfig(AndroidConfig.builder()
                        .setPriority(AndroidConfig.Priority.HIGH)
                        .setNotification(AndroidNotification.builder()
                                .setChannelId(ANDROID_CHANNEL_ID)
                                .setClickAction("OPEN_BOOKING")
                                .build())
                        .build());
            }

            FirebaseMessaging.getInstance(app).send(builder.build());
            return PushSendOutcome.ok();
        } catch (FirebaseMessagingException ex) {
            MessagingErrorCode code = ex.getMessagingErrorCode();
            boolean invalid = code == MessagingErrorCode.UNREGISTERED || code == MessagingErrorCode.INVALID_ARGUMENT;
            return PushSendOutcome.failure(invalid, code != null ? code.name() : "FIREBASE_ERROR");
        } catch (RuntimeException ex) {
            return PushSendOutcome.failure(false, "FIREBASE_RUNTIME_ERROR");
        }
    }

    private synchronized FirebaseApp getOrInitFirebaseApp() {
        if (firebaseApp != null) {
            return firebaseApp;
        }
        String appName = "cinepulse-fcm";
        for (FirebaseApp existing : FirebaseApp.getApps()) {
            if (appName.equals(existing.getName())) {
                firebaseApp = existing;
                return firebaseApp;
            }
        }
        try (InputStream credentialsStream = openCredentialsStream()) {
            if (credentialsStream == null) {
                return null;
            }
            FirebaseOptions options = FirebaseOptions.builder()
                    .setCredentials(GoogleCredentials.fromStream(credentialsStream))
                    .build();
            firebaseApp = FirebaseApp.initializeApp(options, appName);
            return firebaseApp;
        } catch (IOException | IllegalArgumentException ex) {
            log.warn("Failed to initialize FirebaseApp (push degraded safely): {}", ex.getMessage());
            return null;
        }
    }

    private InputStream openCredentialsStream() throws IOException {
        String base64 = appProperties.firebase().credentialsBase64();
        if (base64 != null && !base64.isBlank()) {
            byte[] decoded = Base64.getDecoder().decode(base64.trim());
            return new ByteArrayInputStream(decoded);
        }
        String filePath = appProperties.firebase().credentialsFile();
        if (filePath == null || filePath.isBlank()) {
            return null;
        }
        Path path = Path.of(filePath.trim());
        if (!Files.exists(path)) {
            log.warn("Firebase credentials file not found at configured path");
            return null;
        }
        return new FileInputStream(path.toFile());
    }
}
