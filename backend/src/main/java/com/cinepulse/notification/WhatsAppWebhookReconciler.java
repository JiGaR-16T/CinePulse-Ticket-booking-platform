package com.cinepulse.notification;

import com.cinepulse.common.AuditService;
import com.cinepulse.common.WhatsAppMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Deterministic one-event-at-a-time WhatsApp webhook reconciler implemented in Java
 * (per Section 6.9 / Decisions So Far, since {@code fn_reconcile_next_whatsapp_webhook}
 * does not exist in V1 SQL). Serializes on {@code notifications FOR UPDATE} and marks
 * strictly one event per step using {@code WA_RECONCILED:<event_dedup_key>}.
 */
@Service
@Profile("!foundation-smoke")
public class WhatsAppWebhookReconciler implements WebhookReconciliationTrigger {

    private static final Logger log = LoggerFactory.getLogger(WhatsAppWebhookReconciler.class);
    private static final int MAX_STEPS_PER_LOOP = 200;

    private static final String LOCK_NOTIFICATION_SQL = """
            SELECT id, status, delivery_mode, provider_message_id, sent_at, delivered_at,
                   failure_reason, last_reserved_attempt_seq
            FROM public.notifications
            WHERE id = ?
            FOR UPDATE
            """;

    private static final String SELECT_NEXT_UNAPPLIED_EVENT_SQL = """
            SELECT ev.id, ev.provider_message_id, ev.webhook_status, ev.provider_event_at,
                   ev.biz_opaque_ref, ev.event_dedup_key, ev.details, ev.created_at
            FROM public.audit_logs ev
            WHERE ev.action = 'WHATSAPP_WEBHOOK_EVENT'
              AND (
                  (? IS NOT NULL AND ev.provider_message_id = ?)
                  OR (? IS NULL AND ev.biz_opaque_ref LIKE ?)
              )
              AND ev.event_dedup_key IS NOT NULL
              AND NOT EXISTS (
                  SELECT 1
                  FROM public.audit_logs rec
                  WHERE rec.event_dedup_key = 'WA_RECONCILED:' || ev.event_dedup_key
              )
            ORDER BY COALESCE(ev.provider_event_at, ev.created_at) ASC, ev.id ASC
            LIMIT 1
            """;

    private static final String UPDATE_NOTIFICATION_ON_APPLY_SQL = """
            UPDATE public.notifications
            SET status = ?,
                is_auto_retry_safe = FALSE,
                provider_message_id = COALESCE(provider_message_id, ?),
                locked_by = NULL,
                locked_until = NULL,
                lease_token = NULL,
                next_retry_at = NULL,
                sent_at = CASE
                    WHEN ? THEN COALESCE(sent_at, COALESCE(?, NOW()))
                    ELSE sent_at
                END,
                delivered_at = CASE
                    WHEN ? THEN COALESCE(delivered_at, COALESCE(?, NOW()))
                    ELSE delivered_at
                END,
                failure_reason = ?,
                updated_at = NOW()
            WHERE id = ?
            """;

    private final JdbcTemplate jdbcTemplate;
    private final AuditService auditService;
    private final JsonMapper jsonMapper;
    private final ObjectProvider<ReconcilerUpdateHook> updateHookProvider;
    private final TransactionTemplate txTemplate;

    public WhatsAppWebhookReconciler(
            JdbcTemplate jdbcTemplate,
            AuditService auditService,
            JsonMapper jsonMapper,
            ObjectProvider<ReconcilerUpdateHook> updateHookProvider,
            PlatformTransactionManager transactionManager
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.auditService = auditService;
        this.jsonMapper = jsonMapper;
        this.updateHookProvider = updateHookProvider;
        this.txTemplate = new TransactionTemplate(transactionManager);
        this.txTemplate.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Override
    public void reconcileAfterWamid(long notificationId, String providerMessageId) {
        reconcileAllForNotification(notificationId, providerMessageId);
    }

    public int reconcileAllForNotification(long notificationId, String observedWamid) {
        int processed = 0;
        for (int i = 0; i < MAX_STEPS_PER_LOOP; i++) {
            boolean stepExecuted = reconcileNextStep(notificationId, observedWamid);
            if (!stepExecuted) {
                break;
            }
            processed++;
        }
        return processed;
    }

    public boolean reconcileNextStep(long notificationId, String observedWamid) {
        Boolean processed = txTemplate.execute(txStatus -> doReconcileSingleStep(notificationId, observedWamid));
        return Boolean.TRUE.equals(processed);
    }

    private boolean doReconcileSingleStep(long notificationId, String observedWamid) {
        List<Map<String, Object>> notifRows = jdbcTemplate.queryForList(LOCK_NOTIFICATION_SQL, notificationId);
        if (notifRows.isEmpty()) {
            return false;
        }
        Map<String, Object> nRow = notifRows.getFirst();
        String currentWamid = (String) nRow.get("provider_message_id");
        String effectiveWamid = StringUtils.hasText(currentWamid)
                ? currentWamid.trim()
                : (StringUtils.hasText(observedWamid) ? observedWamid.trim() : null);

        List<WebhookEventRow> eventRows = jdbcTemplate.query(
                SELECT_NEXT_UNAPPLIED_EVENT_SQL,
                new Object[]{effectiveWamid, effectiveWamid, currentWamid, "CP_NOTIF:" + notificationId + ":%"},
                new int[]{Types.VARCHAR, Types.VARCHAR, Types.VARCHAR, Types.VARCHAR},
                (rs, rowNum) -> {
                    Timestamp providerTs = rs.getTimestamp("provider_event_at");
                    return new WebhookEventRow(
                            rs.getLong("id"),
                            rs.getString("provider_message_id"),
                            rs.getString("webhook_status"),
                            providerTs == null ? null : providerTs.toInstant(),
                            rs.getString("biz_opaque_ref"),
                            rs.getString("event_dedup_key"),
                            rs.getString("details")
                    );
                }
        );
        if (eventRows.isEmpty()) {
            return false;
        }

        WebhookEventRow ev = eventRows.getFirst();
        NotificationStatus currentStatus = NotificationStatus.valueOf((String) nRow.get("status"));
        WhatsAppMode deliveryMode = WhatsAppMode.valueOf((String) nRow.get("delivery_mode"));
        Timestamp sentTs = (Timestamp) nRow.get("sent_at");
        Instant existingSentAt = sentTs == null ? null : sentTs.toInstant();

        TransitionDecision decision = evaluateTransition(currentStatus, deliveryMode, existingSentAt, ev);
        String reconciledDedupKey = "WA_RECONCILED:" + ev.eventDedupKey();

        if (!decision.apply()) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("reconciledEventId", ev.id());
            details.put("reconciledEventDedupKey", ev.eventDedupKey());
            details.put("currentStatus", currentStatus.name());
            details.put("incomingWebhookStatus", ev.webhookStatus());
            details.put("ignoreReason", decision.reason());

            auditService.recordWebhookAudit(
                    null,
                    "WHATSAPP_WEBHOOK_IGNORED",
                    "NOTIFICATION",
                    notificationId,
                    ev.providerMessageId(),
                    ev.webhookStatus(),
                    ev.providerEventAt(),
                    ev.bizOpaqueRef(),
                    reconciledDedupKey,
                    details
            );
            return true;
        }

        NotificationStatus targetStatus = decision.targetStatus();
        ReconcilerUpdateHook hook = updateHookProvider.getIfAvailable();
        if (hook != null) {
            hook.beforeNotificationUpdate(notificationId, ev.eventDedupKey(), targetStatus);
        }

        boolean markSentTs = targetStatus == NotificationStatus.SENT
                || targetStatus == NotificationStatus.DELIVERED
                || targetStatus == NotificationStatus.READ;
        boolean markDeliveredTs = targetStatus == NotificationStatus.DELIVERED
                || targetStatus == NotificationStatus.READ;
        Timestamp eventTs = ev.providerEventAt() == null ? null : Timestamp.from(ev.providerEventAt());
        String sanitizedFailure = targetStatus == NotificationStatus.FAILED
                ? extractFailureReason(ev.details(), ev.webhookStatus())
                : null;
        String persistWamid = StringUtils.hasText(ev.providerMessageId()) ? ev.providerMessageId().trim() : null;

        jdbcTemplate.update(
                UPDATE_NOTIFICATION_ON_APPLY_SQL,
                new Object[]{
                        targetStatus.name(),
                        persistWamid,
                        markSentTs,
                        eventTs,
                        markDeliveredTs,
                        eventTs,
                        sanitizedFailure,
                        notificationId
                },
                new int[]{
                        Types.VARCHAR,
                        Types.VARCHAR,
                        Types.BOOLEAN,
                        Types.TIMESTAMP,
                        Types.BOOLEAN,
                        Types.TIMESTAMP,
                        Types.VARCHAR,
                        Types.BIGINT
                }
        );

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("reconciledEventId", ev.id());
        details.put("reconciledEventDedupKey", ev.eventDedupKey());
        details.put("previousStatus", currentStatus.name());
        details.put("newStatus", targetStatus.name());

        auditService.recordWebhookAudit(
                null,
                "WHATSAPP_WEBHOOK_APPLIED",
                "NOTIFICATION",
                notificationId,
                ev.providerMessageId(),
                ev.webhookStatus(),
                ev.providerEventAt(),
                ev.bizOpaqueRef(),
                reconciledDedupKey,
                details
        );

        log.debug("Reconciled webhook eventId={} notificationId={} {} -> {}",
                ev.id(), notificationId, currentStatus, targetStatus);
        return true;
    }

    private TransitionDecision evaluateTransition(
            NotificationStatus currentStatus,
            WhatsAppMode deliveryMode,
            Instant existingSentAt,
            WebhookEventRow ev
    ) {
        if (deliveryMode == WhatsAppMode.MOCK) {
            return TransitionDecision.ignore("MOCK_MODE_NO_WEBHOOKS");
        }
        if (currentStatus == NotificationStatus.SKIPPED_NO_CONSENT
                || currentStatus == NotificationStatus.MOCK_GENERATED
                || currentStatus == NotificationStatus.PENDING
                || currentStatus == NotificationStatus.UNAVAILABLE) {
            return TransitionDecision.ignore("NON_RECONCILABLE_STATUS");
        }

        NotificationStatus incoming = normalizeIncomingStatus(ev.webhookStatus());
        if (incoming == null) {
            return TransitionDecision.ignore("UNRECOGNIZED_WEBHOOK_STATUS");
        }

        return switch (currentStatus) {
            case READ -> TransitionDecision.ignore("TERMINAL_READ_NO_DOWNGRADE");
            case DELIVERED -> incoming == NotificationStatus.READ
                    ? TransitionDecision.apply(NotificationStatus.READ)
                    : TransitionDecision.ignore("DELIVERED_CANNOT_DOWNGRADE");
            case FAILED -> TransitionDecision.ignore("FAILED_REQUIRES_RETRY");
            case SENT -> switch (incoming) {
                case DELIVERED -> TransitionDecision.apply(NotificationStatus.DELIVERED);
                case READ -> TransitionDecision.apply(NotificationStatus.READ);
                case FAILED -> {
                    if (existingSentAt != null
                            && ev.providerEventAt() != null
                            && ev.providerEventAt().isBefore(existingSentAt)) {
                        yield TransitionDecision.ignore("OLDER_FAILED_EVENT_PREDATES_SENT");
                    }
                    yield TransitionDecision.apply(NotificationStatus.FAILED);
                }
                default -> TransitionDecision.ignore("DUPLICATE_OR_NON_PROGRESSING");
            };
            case QUEUED, SENDING, ACCEPTED_BY_PROVIDER, DELIVERY_UNKNOWN -> switch (incoming) {
                case SENT -> TransitionDecision.apply(NotificationStatus.SENT);
                case DELIVERED -> TransitionDecision.apply(NotificationStatus.DELIVERED);
                case READ -> TransitionDecision.apply(NotificationStatus.READ);
                case FAILED -> TransitionDecision.apply(NotificationStatus.FAILED);
                case ACCEPTED_BY_PROVIDER -> currentStatus == NotificationStatus.ACCEPTED_BY_PROVIDER
                        ? TransitionDecision.ignore("DUPLICATE_ACCEPTED")
                        : TransitionDecision.apply(NotificationStatus.ACCEPTED_BY_PROVIDER);
                default -> TransitionDecision.ignore("UNSUPPORTED_TARGET");
            };
            default -> TransitionDecision.ignore("NON_RECONCILABLE_STATUS");
        };
    }

    static NotificationStatus normalizeIncomingStatus(String rawStatus) {
        if (!StringUtils.hasText(rawStatus)) {
            return null;
        }
        return switch (rawStatus.trim().toUpperCase(Locale.ROOT)) {
            case "ACCEPTED", "ACCEPTED_BY_PROVIDER" -> NotificationStatus.ACCEPTED_BY_PROVIDER;
            case "SENT" -> NotificationStatus.SENT;
            case "DELIVERED" -> NotificationStatus.DELIVERED;
            case "READ" -> NotificationStatus.READ;
            case "FAILED" -> NotificationStatus.FAILED;
            default -> null;
        };
    }

    private String extractFailureReason(String detailsJson, String fallbackStatus) {
        if (StringUtils.hasText(detailsJson)) {
            try {
                JsonNode node = jsonMapper.readTree(detailsJson);
                String code = node.hasNonNull("errorCode") ? node.get("errorCode").asString() : null;
                String msg = node.hasNonNull("errorDetail") ? node.get("errorDetail").asString() : null;
                if (StringUtils.hasText(msg) && StringUtils.hasText(code)) {
                    return NotificationService.sanitizeFailureReason("Webhook FAILED [" + code + "]: " + msg);
                }
                if (StringUtils.hasText(msg)) {
                    return NotificationService.sanitizeFailureReason("Webhook FAILED: " + msg);
                }
                if (StringUtils.hasText(code)) {
                    return "Webhook FAILED [" + code + "]";
                }
            } catch (RuntimeException ignored) {
                // Fall back to static safe message below
            }
        }
        return "Webhook reported provider status " + (StringUtils.hasText(fallbackStatus) ? fallbackStatus : "FAILED");
    }

    private record WebhookEventRow(
            long id,
            String providerMessageId,
            String webhookStatus,
            Instant providerEventAt,
            String bizOpaqueRef,
            String eventDedupKey,
            String details
    ) {
    }

    private record TransitionDecision(boolean apply, NotificationStatus targetStatus, String reason) {
        static TransitionDecision apply(NotificationStatus target) {
            return new TransitionDecision(true, target, null);
        }

        static TransitionDecision ignore(String reason) {
            return new TransitionDecision(false, null, reason);
        }
    }
}
