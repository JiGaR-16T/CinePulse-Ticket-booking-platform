package com.cinepulse.notification;

import com.cinepulse.common.AuditService;
import com.cinepulse.common.BadRequestException;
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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Handles verified Meta WhatsApp Cloud API webhook payload parsing, deterministic
 * {@code event_dedup_key} construction, synchronous durable persistence into {@code audit_logs}
 * before HTTP 200, and immediate invocation of {@link WhatsAppWebhookReconciler}.
 */
@Service
@Profile("!foundation-smoke")
public class WhatsAppWebhookService {

    private static final Logger log = LoggerFactory.getLogger(WhatsAppWebhookService.class);
    private static final Pattern BIZ_OPAQUE_PATTERN = Pattern.compile("^CP_NOTIF:(\\d+):(\\d+)$");

    private static final String FIND_NOTIFICATION_BY_WAMID_SQL = """
            SELECT id
            FROM public.notifications
            WHERE provider_message_id = ?
            """;

    private static final String EXISTS_NOTIFICATION_BY_ID_SQL = """
            SELECT id
            FROM public.notifications
            WHERE id = ?
            """;

    private final JsonMapper jsonMapper;
    private final AuditService auditService;
    private final JdbcTemplate jdbcTemplate;
    private final WhatsAppWebhookReconciler reconciler;
    private final ObjectProvider<WebhookPersistenceHook> persistenceHookProvider;
    private final TransactionTemplate writeTx;

    public WhatsAppWebhookService(
            JsonMapper jsonMapper,
            AuditService auditService,
            JdbcTemplate jdbcTemplate,
            WhatsAppWebhookReconciler reconciler,
            ObjectProvider<WebhookPersistenceHook> persistenceHookProvider,
            PlatformTransactionManager transactionManager
    ) {
        this.jsonMapper = jsonMapper;
        this.auditService = auditService;
        this.jdbcTemplate = jdbcTemplate;
        this.reconciler = reconciler;
        this.persistenceHookProvider = persistenceHookProvider;
        this.writeTx = new TransactionTemplate(transactionManager);
        this.writeTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public record ParsedStatusEvent(
            String providerMessageId,
            String webhookStatus,
            Instant providerEventAt,
            String bizOpaqueRef,
            String eventDedupKey,
            Map<String, Object> safeDetails
    ) {
    }

    public void ingestAndReconcile(byte[] rawBody) {
        List<ParsedStatusEvent> events = parseStatusEvents(rawBody);
        if (events.isEmpty()) {
            return;
        }

        // Phase 1: Synchronously persist all status events BEFORE HTTP 200 (DB failure -> HTTP 500)
        try {
            writeTx.executeWithoutResult(status -> {
                WebhookPersistenceHook hook = persistenceHookProvider.getIfAvailable();
                for (ParsedStatusEvent ev : events) {
                    if (hook != null) {
                        hook.beforeEventPersist(ev.eventDedupKey());
                    }
                    auditService.recordWebhookAudit(
                            null,
                            "WHATSAPP_WEBHOOK_EVENT",
                            "NOTIFICATION",
                            null,
                            ev.providerMessageId(),
                            ev.webhookStatus(),
                            ev.providerEventAt(),
                            ev.bizOpaqueRef(),
                            ev.eventDedupKey(),
                            ev.safeDetails()
                    );
                }
            });
        } catch (RuntimeException ex) {
            log.error("Failed persisting verified WhatsApp webhook event batch cleanly: {}",
                    ex.getClass().getSimpleName());
            throw new WebhookPersistenceException("Failed to durably persist WhatsApp webhook events");
        }

        // Phase 2: Correlate and replay sequential one-event-at-a-time reconciliation per affected notification
        Map<Long, String> targetNotifications = resolveAffectedNotifications(events);
        for (Map.Entry<Long, String> entry : targetNotifications.entrySet()) {
            try {
                reconciler.reconcileAllForNotification(entry.getKey(), entry.getValue());
            } catch (RuntimeException ex) {
                log.warn("Post-persistence webhook reconciliation failed for notificationId={}: {}; event stays persisted for retry",
                        entry.getKey(), ex.getClass().getSimpleName());
            }
        }
    }

    List<ParsedStatusEvent> parseStatusEvents(byte[] rawBody) {
        if (rawBody == null || rawBody.length == 0) {
            throw new BadRequestException("EMPTY_WEBHOOK_PAYLOAD", "Webhook body must not be empty");
        }
        JsonNode root;
        try {
            root = jsonMapper.readTree(rawBody);
        } catch (RuntimeException ex) {
            throw new BadRequestException("INVALID_WEBHOOK_JSON", "Invalid webhook JSON payload");
        }
        if (root == null || !root.isObject()) {
            throw new BadRequestException("INVALID_WEBHOOK_JSON", "Webhook payload must be a JSON object");
        }

        List<ParsedStatusEvent> parsed = new ArrayList<>();
        JsonNode entries = root.path("entry");
        if (!entries.isArray()) {
            return parsed;
        }

        for (JsonNode entry : entries) {
            JsonNode changes = entry.path("changes");
            if (!changes.isArray()) {
                continue;
            }
            for (JsonNode change : changes) {
                JsonNode value = change.path("value");
                JsonNode statuses = value.path("statuses");
                if (!statuses.isArray()) {
                    continue;
                }
                for (JsonNode statusNode : statuses) {
                    ParsedStatusEvent event = parseSingleStatusNode(statusNode);
                    if (event != null) {
                        parsed.add(event);
                    }
                }
            }
        }
        return parsed;
    }

    private ParsedStatusEvent parseSingleStatusNode(JsonNode statusNode) {
        String wamid = textOrNull(statusNode.path("id"), 128);
        String rawStatus = textOrNull(statusNode.path("status"), 32);
        if (!StringUtils.hasText(wamid) || !StringUtils.hasText(rawStatus)) {
            return null;
        }
        String normalizedStatus = rawStatus.toUpperCase(Locale.ROOT);
        String rawTimestamp = rawTimestampString(statusNode.path("timestamp"));
        Instant eventInstant = parseMetaTimestamp(rawTimestamp);
        String recipientId = textOrNull(statusNode.path("recipient_id"), 32);
        String bizOpaqueRef = textOrNull(statusNode.path("biz_opaque_callback_data"), 128);

        String errorCode = null;
        String errorDetail = null;
        JsonNode errors = statusNode.path("errors");
        if (errors.isArray() && !errors.isEmpty()) {
            JsonNode firstErr = errors.get(0);
            if (firstErr.hasNonNull("code")) {
                errorCode = truncate(String.valueOf(firstErr.get("code").asString()), 64);
            }
            String errMsg = textOrNull(firstErr.path("message"), 300);
            if (!StringUtils.hasText(errMsg)) {
                errMsg = textOrNull(firstErr.path("title"), 200);
            }
            if (StringUtils.hasText(errMsg)) {
                errorDetail = NotificationService.sanitizeFailureReason(errMsg);
            }
        }

        String dedupKey = buildDeterministicDedupKey(
                wamid,
                normalizedStatus,
                rawTimestamp,
                recipientId,
                errorCode,
                bizOpaqueRef
        );

        Map<String, Object> safeDetails = new LinkedHashMap<>();
        if (StringUtils.hasText(errorCode)) {
            safeDetails.put("errorCode", errorCode);
        }
        if (StringUtils.hasText(errorDetail)) {
            safeDetails.put("errorDetail", errorDetail);
        }

        return new ParsedStatusEvent(
                wamid,
                normalizedStatus,
                eventInstant,
                bizOpaqueRef,
                dedupKey,
                safeDetails
        );
    }

    private Map<Long, String> resolveAffectedNotifications(List<ParsedStatusEvent> events) {
        Map<Long, String> targets = new LinkedHashMap<>();
        for (ParsedStatusEvent ev : events) {
            List<Long> matchedIds = jdbcTemplate.queryForList(
                    FIND_NOTIFICATION_BY_WAMID_SQL,
                    Long.class,
                    ev.providerMessageId()
            );
            for (Long id : matchedIds) {
                targets.putIfAbsent(id, ev.providerMessageId());
            }
            if (matchedIds.isEmpty() && StringUtils.hasText(ev.bizOpaqueRef())) {
                Matcher matcher = BIZ_OPAQUE_PATTERN.matcher(ev.bizOpaqueRef());
                if (matcher.matches()) {
                    long candidateId = Long.parseLong(matcher.group(1));
                    List<Long> exists = jdbcTemplate.queryForList(
                            EXISTS_NOTIFICATION_BY_ID_SQL,
                            Long.class,
                            candidateId
                    );
                    if (!exists.isEmpty()) {
                        targets.putIfAbsent(candidateId, ev.providerMessageId());
                    }
                }
            }
        }
        return targets;
    }

    /**
     * Builds deterministic 71-char {@code event_dedup_key} ({@code "WA_EVT:" + sha256Hex(...)})
     * within {@code audit_logs.event_dedup_key VARCHAR(128)} without leaking phone PII.
     */
    public static String buildDeterministicDedupKey(
            String providerMessageId,
            String normalizedStatus,
            String rawTimestamp,
            String recipientId,
            String errorCode,
            String bizOpaqueRef
    ) {
        String canonical = String.join(
                "|",
                nullToEmpty(providerMessageId),
                nullToEmpty(normalizedStatus),
                nullToEmpty(rawTimestamp),
                nullToEmpty(recipientId),
                nullToEmpty(errorCode),
                nullToEmpty(bizOpaqueRef)
        );
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(canonical.getBytes(StandardCharsets.UTF_8));
            return "WA_EVT:" + HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static String rawTimestampString(JsonNode tsNode) {
        if (tsNode == null || tsNode.isMissingNode() || tsNode.isNull()) {
            return null;
        }
        String value = tsNode.asString();
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private static Instant parseMetaTimestamp(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        try {
            long epochSeconds = Long.parseLong(raw);
            return Instant.ofEpochSecond(epochSeconds);
        } catch (NumberFormatException ignored) {
            try {
                return Instant.parse(raw);
            } catch (DateTimeParseException ignoredIso) {
                return null;
            }
        }
    }

    private static String textOrNull(JsonNode node, int maxLen) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        String raw = node.asString();
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        return truncate(raw.trim(), maxLen);
    }

    private static String truncate(String val, int maxLen) {
        return val.length() <= maxLen ? val : val.substring(0, maxLen);
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }
}
