package com.cinepulse.notification;

import com.cinepulse.common.AuditService;
import com.cinepulse.common.WhatsAppMode;
import com.cinepulse.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Profile;
import org.springframework.core.task.TaskExecutor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Types;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Transactional-outbox WhatsApp dispatch worker using {@code FOR UPDATE OF n SKIP LOCKED},
 * per-claim UUID {@code lease_token} fencing, pre-dispatch consent rechecks, monotonic
 * {@code last_reserved_attempt_seq} reservation before HTTP send, and fenced completion writes.
 */
@Component
@Profile("!foundation-smoke")
public class OutboxWorker {

    private static final Logger log = LoggerFactory.getLogger(OutboxWorker.class);
    private static final int MAX_AUTO_RETRIES = 3;
    private static final Pattern STRICT_E164 = Pattern.compile("^\\+[1-9]\\d{7,14}$");

    private static final String CLAIM_ANY_SQL = """
            WITH candidate AS (
                SELECT n.id, n.status AS prior_status
                FROM public.notifications n
                WHERE n.channel = 'WHATSAPP'
                  AND n.delivery_mode = ?
                  AND (
                      n.status = 'QUEUED'
                      OR (
                          n.status = 'FAILED'
                          AND n.is_auto_retry_safe = TRUE
                          AND n.retry_count < 3
                          AND (n.next_retry_at IS NULL OR n.next_retry_at <= NOW())
                      )
                  )
                ORDER BY n.created_at ASC, n.id ASC
                LIMIT 1
                FOR UPDATE OF n SKIP LOCKED
            )
            UPDATE public.notifications n
            SET status = 'SENDING',
                locked_by = ?,
                locked_until = NOW() + (? * INTERVAL '1 second'),
                lease_token = gen_random_uuid(),
                updated_at = NOW()
            FROM candidate c
            WHERE n.id = c.id
            RETURNING n.id, n.user_id, n.booking_id, n.delivery_mode, n.template_name,
                      n.rendered_message, n.lease_token, n.retry_count, c.prior_status
            """;

    private static final String CLAIM_TARGET_SQL = """
            WITH candidate AS (
                SELECT n.id, n.status AS prior_status
                FROM public.notifications n
                WHERE n.id = ?
                  AND n.channel = 'WHATSAPP'
                  AND n.delivery_mode = ?
                  AND (
                      n.status = 'QUEUED'
                      OR (
                          n.status = 'FAILED'
                          AND n.is_auto_retry_safe = TRUE
                          AND n.retry_count < 3
                          AND (n.next_retry_at IS NULL OR n.next_retry_at <= NOW())
                      )
                  )
                FOR UPDATE OF n SKIP LOCKED
            )
            UPDATE public.notifications n
            SET status = 'SENDING',
                locked_by = ?,
                locked_until = NOW() + (? * INTERVAL '1 second'),
                lease_token = gen_random_uuid(),
                updated_at = NOW()
            FROM candidate c
            WHERE n.id = c.id
            RETURNING n.id, n.user_id, n.booking_id, n.delivery_mode, n.template_name,
                      n.rendered_message, n.lease_token, n.retry_count, c.prior_status
            """;

    private static final String USER_CONSENT_SQL = """
            SELECT whatsapp_opt_in, whatsapp_number
            FROM public.users
            WHERE id = ?
            """;

    private static final String FENCED_SKIP_NO_CONSENT_SQL = """
            UPDATE public.notifications
            SET status = 'SKIPPED_NO_CONSENT',
                is_auto_retry_safe = FALSE,
                locked_by = NULL,
                locked_until = NULL,
                lease_token = NULL,
                next_retry_at = NULL,
                failure_reason = ?,
                updated_at = NOW()
            WHERE id = ?
              AND status = 'SENDING'
              AND lease_token = ?
              AND locked_until >= NOW()
            """;

    private static final String FENCED_RESERVE_ATTEMPT_SQL = """
            UPDATE public.notifications
            SET last_reserved_attempt_seq = last_reserved_attempt_seq + 1,
                updated_at = NOW()
            WHERE id = ?
              AND status = 'SENDING'
              AND lease_token = ?
              AND locked_until >= NOW()
            RETURNING last_reserved_attempt_seq
            """;

    private static final String FENCED_COMPLETE_SQL = """
            UPDATE public.notifications
            SET status = ?,
                is_auto_retry_safe = ?,
                provider_message_id = COALESCE(?, provider_message_id),
                retry_count = ?,
                locked_by = NULL,
                locked_until = NULL,
                lease_token = NULL,
                next_retry_at = CASE WHEN ?::int IS NULL THEN NULL ELSE NOW() + (?::int * INTERVAL '1 minute') END,
                failure_reason = ?,
                updated_at = NOW()
            WHERE id = ?
              AND status = 'SENDING'
              AND lease_token = ?
              AND locked_until >= NOW()
            """;

    private static final String INSERT_ATTEMPT_SQL = """
            INSERT INTO public.notification_delivery_attempts (
                notification_id, attempt_number, delivery_mode, http_status,
                provider_status, provider_message_id, error_code, error_detail
            )
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private final JdbcTemplate jdbcTemplate;
    private final AppProperties appProperties;
    private final WhatsAppClient whatsAppClient;
    private final AuditService auditService;
    private final NotificationOutboxWriter outboxWriter;
    private final WebhookReconciliationTrigger reconciliationTrigger;
    private final ObjectProvider<OutboxDispatchHook> dispatchHookProvider;
    private final TaskExecutor whatsappOutboxExecutor;
    private final TransactionTemplate txTemplate;
    private final String instancePrefix;

    public OutboxWorker(
            JdbcTemplate jdbcTemplate,
            AppProperties appProperties,
            WhatsAppClient whatsAppClient,
            AuditService auditService,
            NotificationOutboxWriter outboxWriter,
            WebhookReconciliationTrigger reconciliationTrigger,
            ObjectProvider<OutboxDispatchHook> dispatchHookProvider,
            @Qualifier("whatsappOutboxExecutor") ObjectProvider<TaskExecutor> whatsappOutboxExecutorProvider,
            PlatformTransactionManager transactionManager
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.appProperties = appProperties;
        this.whatsAppClient = whatsAppClient;
        this.auditService = auditService;
        this.outboxWriter = outboxWriter;
        this.reconciliationTrigger = reconciliationTrigger;
        this.dispatchHookProvider = dispatchHookProvider;
        this.whatsappOutboxExecutor = whatsappOutboxExecutorProvider.getIfAvailable();
        this.txTemplate = new TransactionTemplate(transactionManager);
        this.txTemplate.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.instancePrefix = "wa-wkr-" + ProcessHandle.current().pid() + "-"
                + UUID.randomUUID().toString().substring(0, 8);
    }

    record ClaimedNotification(
            long id,
            long userId,
            Long bookingId,
            WhatsAppMode deliveryMode,
            String templateName,
            String renderedMessage,
            UUID leaseToken,
            int retryCount,
            NotificationStatus priorStatus,
            boolean manualRetry
    ) {
    }

    private record ReservedAttempt(
            int attemptSeq,
            String bizOpaqueCallbackData,
            WhatsAppSendRequest sendRequest
    ) {
    }

    @Scheduled(fixedDelayString = "${cinepulse.whatsapp.worker-fixed-delay-ms:5000}")
    public void pollOutbox() {
        if (!appProperties.whatsapp().workerEnabled() || !isTestDispatchActive()) {
            return;
        }
        try {
            processBatch();
        } catch (RuntimeException ex) {
            log.error("WhatsApp outbox sweep failed: {}", NotificationService.sanitizeFailureReason(ex.getMessage()));
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onNotificationQueued(NotificationQueuedEvent event) {
        if (!appProperties.whatsapp().workerEnabled()
                || !isTestDispatchActive()
                || event.deliveryMode() != WhatsAppMode.TEST
                || whatsappOutboxExecutor == null) {
            return;
        }
        try {
            whatsappOutboxExecutor.execute(() -> {
                try {
                    processTarget(event.notificationId(), buildWorkerId("evt"));
                } catch (RuntimeException ex) {
                    log.warn("Event-triggered WhatsApp dispatch failed for notificationId={}: {}",
                            event.notificationId(), NotificationService.sanitizeFailureReason(ex.getMessage()));
                }
            });
        } catch (RuntimeException ex) {
            log.warn("Failed to enqueue event-triggered WhatsApp dispatch for notificationId={}",
                    event.notificationId());
        }
    }

    public int processBatch() {
        if (!isTestDispatchActive()) {
            return 0;
        }
        int batchLimit = appProperties.whatsapp().workerBatchSize();
        String workerId = buildWorkerId("poll");
        int processed = 0;
        for (int i = 0; i < batchLimit; i++) {
            if (!processSingleAvailable(workerId)) {
                break;
            }
            processed++;
        }
        return processed;
    }

    public boolean processSingleAvailable(String workerId) {
        return processInternal(null, workerId);
    }

    public boolean processTarget(long notificationId, String workerId) {
        return processInternal(notificationId, workerId);
    }

    private boolean processInternal(Long targetNotificationId, String workerId) {
        if (!isTestDispatchActive()) {
            return false;
        }

        // Phase A: Claim single queued/retry-safe notification via SKIP LOCKED
        ClaimedNotification claimed = txTemplate.execute(status -> claimNext(targetNotificationId, workerId));
        if (claimed == null) {
            return false;
        }
        return dispatchClaimed(claimed, workerId);
    }

    boolean dispatchClaimed(ClaimedNotification claimed, String workerId) {
        if (!isTestDispatchActive()) {
            return false;
        }

        // Phase B: Pre-dispatch consent recheck & monotonic attempt sequence reservation
        ReservedAttempt reserved = txTemplate.execute(status -> reserveAttempt(claimed, workerId));
        if (reserved == null) {
            return true;
        }

        // Optional lifecycle hook (no-op in runtime; allows deterministic crash tests right after Phase B commit)
        OutboxDispatchHook hook = dispatchHookProvider.getIfAvailable();
        if (hook != null) {
            hook.afterAttemptReserved(claimed.id(), reserved.attemptSeq());
        }

        // Phase C: External HTTP send outside any open DB transaction
        WhatsAppSendResult sendResult = whatsAppClient.sendBookingConfirmation(reserved.sendRequest());

        // Phase D: Fenced completion update + attempt row / stale worker observation
        txTemplate.executeWithoutResult(status -> completeAttempt(claimed, reserved, sendResult, workerId));
        return true;
    }

    private ClaimedNotification claimNext(Long targetNotificationId, String workerId) {
        String activeMode = appProperties.whatsapp().mode().trim().toUpperCase(Locale.ROOT);
        int leaseSeconds = appProperties.whatsapp().outboxLeaseSeconds();
        String safeWorkerId = truncateWorkerId(workerId);

        List<ClaimedNotification> rows;
        if (targetNotificationId == null) {
            rows = jdbcTemplate.query(
                    CLAIM_ANY_SQL,
                    (rs, rowNum) -> mapClaimed(rs),
                    activeMode, safeWorkerId, leaseSeconds
            );
        } else {
            rows = jdbcTemplate.query(
                    CLAIM_TARGET_SQL,
                    (rs, rowNum) -> mapClaimed(rs),
                    targetNotificationId, activeMode, safeWorkerId, leaseSeconds
            );
        }
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private static ClaimedNotification mapClaimed(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new ClaimedNotification(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getObject("booking_id", Long.class),
                WhatsAppMode.valueOf(rs.getString("delivery_mode")),
                rs.getString("template_name"),
                rs.getString("rendered_message"),
                rs.getObject("lease_token", UUID.class),
                rs.getInt("retry_count"),
                NotificationStatus.valueOf(rs.getString("prior_status")),
                false
        );
    }

    private ReservedAttempt reserveAttempt(ClaimedNotification claimed, String workerId) {
        Map<String, Object> consentRow = jdbcTemplate.queryForMap(USER_CONSENT_SQL, claimed.userId());
        boolean optedIn = Boolean.TRUE.equals(consentRow.get("whatsapp_opt_in"));
        String rawPhone = (String) consentRow.get("whatsapp_number");
        String cleanPhone = rawPhone == null ? null : rawPhone.trim();

        if (!optedIn || cleanPhone == null || !STRICT_E164.matcher(cleanPhone).matches()) {
            String reason = !optedIn
                    ? "WhatsApp opt-in consent withdrawn or missing before dispatch"
                    : "WhatsApp destination number missing or invalid E.164 before dispatch";
            int updated = jdbcTemplate.update(
                    FENCED_SKIP_NO_CONSENT_SQL,
                    reason,
                    claimed.id(),
                    claimed.leaseToken()
            );
            if (updated == 0) {
                recordStaleWorker(claimed, null, null, null, "PRE_DISPATCH_CONSENT", workerId);
            }
            return null;
        }

        List<Integer> seqRows = jdbcTemplate.queryForList(
                FENCED_RESERVE_ATTEMPT_SQL,
                Integer.class,
                claimed.id(),
                claimed.leaseToken()
        );
        if (seqRows.isEmpty()) {
            recordStaleWorker(claimed, null, null, null, "ATTEMPT_RESERVATION", workerId);
            return null;
        }

        int reservedSeq = seqRows.getFirst();
        String bizOpaque = "CP_NOTIF:" + claimed.id() + ":" + reservedSeq;
        boolean useTemplate = appProperties.whatsapp().useTemplate();

        auditService.recordWithProviderContext(
                null,
                "NOTIFICATION_ATTEMPT_RESERVED",
                "NOTIFICATION",
                claimed.id(),
                null,
                bizOpaque,
                Map.of(
                        "attemptSeq", reservedSeq,
                        "workerId", truncateWorkerId(workerId),
                        "deliveryMode", claimed.deliveryMode().name(),
                        "useTemplate", useTemplate
                )
        );

        List<String> templateVariables = useTemplate && claimed.bookingId() != null
                ? outboxWriter.loadTemplateVariables(claimed.bookingId())
                : List.of();
        String templateName = claimed.templateName() != null
                ? claimed.templateName()
                : appProperties.whatsapp().templateName();

        WhatsAppSendRequest sendRequest = new WhatsAppSendRequest(
                claimed.id(),
                reservedSeq,
                cleanPhone,
                claimed.renderedMessage(),
                templateName,
                useTemplate,
                templateVariables,
                bizOpaque
        );
        return new ReservedAttempt(reservedSeq, bizOpaque, sendRequest);
    }

    private void completeAttempt(
            ClaimedNotification claimed,
            ReservedAttempt reserved,
            WhatsAppSendResult sendResult,
            String workerId
    ) {
        NotificationStatus finalStatus = sendResult.outcomeStatus();
        boolean finalAutoRetrySafe = false;
        int nextRetryCount = (!claimed.manualRetry() && claimed.priorStatus() == NotificationStatus.FAILED)
                ? claimed.retryCount() + 1
                : claimed.retryCount();
        Integer backoffMinutes = null;
        String sanitizedFailureReason = null;

        if (finalStatus == NotificationStatus.FAILED) {
            sanitizedFailureReason = NotificationService.sanitizeFailureReason(sendResult.errorDetail());
            if (!claimed.manualRetry() && sendResult.autoRetrySafe()) {
                if (nextRetryCount < MAX_AUTO_RETRIES) {
                    finalAutoRetrySafe = true;
                    List<Integer> backoffs = appProperties.whatsapp().retryBackoffMinutes();
                    int idx = Math.min(nextRetryCount, backoffs.size() - 1);
                    backoffMinutes = Math.max(1, backoffs.get(idx));
                }
            }
        } else if (finalStatus == NotificationStatus.DELIVERY_UNKNOWN) {
            finalAutoRetrySafe = false;
            sanitizedFailureReason = NotificationService.sanitizeFailureReason(sendResult.errorDetail());
        }

        int updated = jdbcTemplate.update(
                FENCED_COMPLETE_SQL,
                new Object[]{
                        finalStatus.name(),
                        finalAutoRetrySafe,
                        sendResult.providerMessageId(),
                        nextRetryCount,
                        backoffMinutes,
                        backoffMinutes,
                        sanitizedFailureReason,
                        claimed.id(),
                        claimed.leaseToken()
                },
                new int[]{
                        Types.VARCHAR,
                        Types.BOOLEAN,
                        Types.VARCHAR,
                        Types.INTEGER,
                        Types.INTEGER,
                        Types.INTEGER,
                        Types.VARCHAR,
                        Types.BIGINT,
                        Types.OTHER
                }
        );

        if (updated == 0) {
            recordStaleWorker(
                    claimed,
                    reserved.attemptSeq(),
                    reserved.bizOpaqueCallbackData(),
                    sendResult,
                    "COMPLETION",
                    workerId
            );
            if (sendResult.providerMessageId() != null && !sendResult.providerMessageId().isBlank()) {
                reconciliationTrigger.reconcileAfterWamid(claimed.id(), sendResult.providerMessageId());
            }
            return;
        }

        jdbcTemplate.update(
                INSERT_ATTEMPT_SQL,
                new Object[]{
                        claimed.id(),
                        reserved.attemptSeq(),
                        claimed.deliveryMode().name(),
                        sendResult.httpStatus(),
                        sendResult.providerStatus(),
                        sendResult.providerMessageId(),
                        sendResult.errorCode(),
                        NotificationService.sanitizeFailureReason(sendResult.errorDetail())
                },
                new int[]{
                        Types.BIGINT,
                        Types.INTEGER,
                        Types.VARCHAR,
                        Types.INTEGER,
                        Types.VARCHAR,
                        Types.VARCHAR,
                        Types.VARCHAR,
                        Types.VARCHAR
                }
        );

        if (sendResult.providerMessageId() != null && !sendResult.providerMessageId().isBlank()) {
            reconciliationTrigger.reconcileAfterWamid(claimed.id(), sendResult.providerMessageId());
        }
    }

    private void recordStaleWorker(
            ClaimedNotification claimed,
            Integer attemptSeq,
            String bizOpaque,
            WhatsAppSendResult sendResult,
            String stage,
            String workerId
    ) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("stage", stage);
        details.put("workerId", truncateWorkerId(workerId));
        if (attemptSeq != null) {
            details.put("reservedAttemptSeq", attemptSeq);
        }
        String wamid = null;
        if (sendResult != null) {
            details.put("observedStatus", sendResult.outcomeStatus().name());
            if (sendResult.httpStatus() != null) {
                details.put("httpStatus", sendResult.httpStatus());
            }
            if (sendResult.providerStatus() != null) {
                details.put("providerStatus", sendResult.providerStatus());
            }
            if (sendResult.errorCode() != null) {
                details.put("errorCode", sendResult.errorCode());
            }
            wamid = sendResult.providerMessageId();
        }
        auditService.recordWithProviderContext(
                null,
                "NOTIFICATION_STALE_WORKER_IGNORED",
                "NOTIFICATION",
                claimed.id(),
                wamid,
                bizOpaque,
                details
        );
        log.warn("Stale WhatsApp outbox worker ignored for notificationId={} stage={}", claimed.id(), stage);
    }

    private boolean isTestDispatchActive() {
        AppProperties.Whatsapp wa = appProperties.whatsapp();
        String mode = wa.mode() == null ? "" : wa.mode().trim().toUpperCase(Locale.ROOT);
        return "TEST".equals(mode) && wa.testEnabled() && !wa.liveEnabled();
    }

    private String buildWorkerId(String kind) {
        return truncateWorkerId(instancePrefix + "-" + kind + "-" + Thread.currentThread().threadId());
    }

    private static String truncateWorkerId(String raw) {
        if (raw == null || raw.isBlank()) {
            return "wa-worker";
        }
        return raw.length() <= 64 ? raw : raw.substring(0, 64);
    }
}
