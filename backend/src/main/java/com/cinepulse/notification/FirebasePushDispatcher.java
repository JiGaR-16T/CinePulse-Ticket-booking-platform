package com.cinepulse.notification;

import com.cinepulse.common.AuditService;
import com.cinepulse.config.AppProperties;
import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.FirebaseMessagingException;
import com.google.firebase.messaging.Message;
import com.google.firebase.messaging.MessagingErrorCode;
import com.google.firebase.messaging.Notification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Dispatches Firebase Cloud Messaging push notifications after booking transaction commit.
 * Never throws or rolls back booking transactions; records dispatch outcomes in {@code audit_logs}.
 */
@Service
@Profile("!foundation-smoke")
public class FirebasePushDispatcher {

    private static final Logger log = LoggerFactory.getLogger(FirebasePushDispatcher.class);

    public record PushNotificationEvent(
            long userId,
            long bookingId,
            String eventType,
            String title,
            String body,
            String bookingReference
    ) {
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

    private final AppProperties appProperties;
    private final PushTokenService pushTokenService;
    private final AuditService auditService;
    private final PushTransport transport;
    private volatile FirebaseApp firebaseApp;

    @Autowired
    public FirebasePushDispatcher(
            AppProperties appProperties,
            PushTokenService pushTokenService,
            AuditService auditService
    ) {
        this.appProperties = appProperties;
        this.pushTokenService = pushTokenService;
        this.auditService = auditService;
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
        this.transport = transport;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onPushNotificationEvent(PushNotificationEvent event) {
        dispatch(event);
    }

    public void dispatch(PushNotificationEvent event) {
        try {
            List<String> tokens = pushTokenService.findActiveTokensForUser(event.userId());
            if (tokens.isEmpty()) {
                return;
            }
            if (!appProperties.firebase().isConfigured()) {
                auditService.record(
                        event.userId(),
                        "PUSH_SKIPPED_UNCONFIGURED",
                        "BOOKING",
                        event.bookingId(),
                        Map.of("eventType", event.eventType(), "tokenCount", tokens.size())
                );
                return;
            }

            int sentCount = 0;
            int failedCount = 0;
            Map<String, String> data = Map.of(
                    "bookingId", String.valueOf(event.bookingId()),
                    "bookingReference", event.bookingReference() == null ? "" : event.bookingReference(),
                    "eventType", event.eventType()
            );

            for (String token : tokens) {
                PushSendOutcome outcome = transport.send(token, event.title(), event.body(), data);
                if (outcome.success()) {
                    sentCount++;
                } else {
                    failedCount++;
                    if (outcome.invalidToken()) {
                        pushTokenService.markTokenInactive(token);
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
        } catch (RuntimeException ex) {
            log.warn("Push dispatch failed safely for bookingId={} eventType={}: {}",
                    event.bookingId(), event.eventType(), ex.getMessage());
        }
    }

    private PushSendOutcome sendViaFirebaseSdk(String token, String title, String body, Map<String, String> data) {
        try {
            FirebaseApp app = getOrInitFirebaseApp();
            if (app == null) {
                return PushSendOutcome.failure(false, "FIREBASE_NOT_INITIALIZED");
            }
            Message message = Message.builder()
                    .setToken(token)
                    .setNotification(Notification.builder().setTitle(title).setBody(body).build())
                    .putAllData(data)
                    .build();
            FirebaseMessaging.getInstance(app).send(message);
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
        String filePath = appProperties.firebase().credentialsFile();
        if (filePath == null || filePath.isBlank()) {
            return null;
        }
        Path path = Path.of(filePath.trim());
        if (!Files.exists(path)) {
            log.warn("Firebase credentials file not found at configured path");
            return null;
        }
        String appName = "cinepulse-fcm";
        for (FirebaseApp existing : FirebaseApp.getApps()) {
            if (appName.equals(existing.getName())) {
                firebaseApp = existing;
                return firebaseApp;
            }
        }
        try (FileInputStream serviceAccount = new FileInputStream(path.toFile())) {
            FirebaseOptions options = FirebaseOptions.builder()
                    .setCredentials(GoogleCredentials.fromStream(serviceAccount))
                    .build();
            firebaseApp = FirebaseApp.initializeApp(options, appName);
            return firebaseApp;
        } catch (IOException ex) {
            log.warn("Failed to initialize FirebaseApp: {}", ex.getMessage());
            return null;
        }
    }
}
