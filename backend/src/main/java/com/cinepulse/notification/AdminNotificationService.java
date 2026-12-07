package com.cinepulse.notification;

import com.cinepulse.common.AuditService;
import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.ConflictException;
import com.cinepulse.common.NotFoundException;
import com.cinepulse.common.PageResponse;
import com.cinepulse.common.WhatsAppMode;
import com.cinepulse.config.AppProperties;
import com.cinepulse.notification.AdminNotificationDtos.AdminConfigSummary;
import com.cinepulse.notification.AdminNotificationDtos.AdminNotificationItemDto;
import com.cinepulse.notification.AdminNotificationDtos.AdminNotificationsResponse;
import com.cinepulse.notification.AdminNotificationDtos.AdminRetryRequest;
import com.cinepulse.notification.AdminNotificationDtos.AdminRetryResponse;
import com.cinepulse.notification.AdminNotificationDtos.LastProviderResponseSummary;
import com.cinepulse.notification.AdminNotificationDtos.NotificationAttemptDto;
import com.cinepulse.notification.OutboxWorker.ClaimedNotification;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Administrator notification monitoring and manual retry service featuring set-based metric queries,
 * reconciliation-first retry protection, {@code confirmDuplicateRisk} guard for {@code DELIVERY_UNKNOWN},
 * monotonic sequence reservation, and strict redaction of {@code lease_token} and credentials.
 */
@Service
@Profile("!foundation-smoke")
public class AdminNotificationService {

    private static final int MAX_PAGE_SIZE = 100;

    private static final String ADMIN_BASE_FROM = """
            FROM public.notifications n
            LEFT JOIN public.bookings b ON b.id = n.booking_id
            WHERE 1 = 1
            """;

    private static final String ADMIN_COUNT_SQL = "SELECT COUNT(*) " + ADMIN_BASE_FROM;

    private static final String ADMIN_SELECT_SQL = """
            SELECT n.id, n.user_id, n.booking_id, b.booking_reference, n.event_type, n.channel,
                   n.delivery_mode, n.destination_masked, n.template_name, n.status, n.in_app_read,
                   n.is_auto_retry_safe, n.provider_message_id, n.last_reserved_attempt_seq,
                   n.retry_count, n.locked_by, n.locked_until, n.next_retry_at, n.failure_reason,
                   n.created_at, n.updated_at, n.sent_at, n.delivered_at,
                   (n.status = 'SENDING' AND n.locked_until IS NOT NULL AND n.locked_until < NOW()) AS currently_lease_expired
            """ + ADMIN_BASE_FROM;

    private static final String GLOBAL_UNMATCHED_WEBHOOK_COUNT_SQL = """
            SELECT COUNT(*)
            FROM public.audit_logs ev
            WHERE ev.action = 'WHATSAPP_WEBHOOK_EVENT'
              AND ev.event_dedup_key IS NOT NULL
              AND NOT EXISTS (
                  SELECT 1 FROM public.audit_logs rec
                  WHERE rec.event_dedup_key = 'WA_RECONCILED:' || ev.event_dedup_key
              )
            """;

    private static final String BATCH_ATTEMPTS_SQL = """
            SELECT id, notification_id, attempt_number, delivery_mode, http_status,
                   provider_status, provider_message_id, error_code, error_detail, attempted_at
            FROM public.notification_delivery_attempts
            WHERE notification_id = ANY(?)
            ORDER BY notification_id ASC, attempt_number ASC
            """;

    private static final String BATCH_AUDIT_METRICS_SQL = """
            SELECT entity_id AS notification_id,
                   COUNT(*) FILTER (WHERE action = 'NOTIFICATION_ADMIN_RETRY') AS manual_retry_count,
                   BOOL_OR(action = 'NOTIFICATION_SENDING_LEASE_EXPIRED') AS had_lease_expired
            FROM public.audit_logs
            WHERE entity_type = 'NOTIFICATION'
              AND entity_id = ANY(?)
              AND action IN ('NOTIFICATION_ADMIN_RETRY', 'NOTIFICATION_SENDING_LEASE_EXPIRED')
            GROUP BY entity_id
            """;

    private static final String BATCH_WEBHOOK_METRICS_SQL = """
            SELECT n.id AS notification_id,
                   COUNT(ev.id) AS webhook_event_count,
                   COUNT(ev.id) FILTER (
                       WHERE ev.event_dedup_key IS NOT NULL
                         AND NOT EXISTS (
                             SELECT 1 FROM public.audit_logs rec
                             WHERE rec.event_dedup_key = 'WA_RECONCILED:' || ev.event_dedup_key
                         )
                   ) AS unmatched_webhook_count
            FROM public.notifications n
            INNER JOIN public.audit_logs ev
              ON ev.action = 'WHATSAPP_WEBHOOK_EVENT'
             AND (
                 (n.provider_message_id IS NOT NULL AND ev.provider_message_id = n.provider_message_id)
                 OR ev.biz_opaque_ref LIKE ('CP_NOTIF:' || n.id || ':%')
             )
            WHERE n.id = ANY(?)
            GROUP BY n.id
            """;

    private static final String PRE_CHECK_NOTIFICATION_SQL = """
            SELECT id, channel, delivery_mode
            FROM public.notifications
            WHERE id = ?
            """;

    private static final String LOCK_AND_VALIDATE_FOR_RETRY_SQL = """
            SELECT id, user_id, booking_id, channel, delivery_mode, template_name,
                   rendered_message, status, retry_count, last_reserved_attempt_seq
            FROM public.notifications
            WHERE id = ?
            FOR UPDATE
            """;

    private static final String CLAIM_MANUAL_RETRY_SQL = """
            UPDATE public.notifications
            SET status = 'SENDING',
                is_auto_retry_safe = FALSE,
                locked_by = ?,
                locked_until = NOW() + (? * INTERVAL '1 second'),
                lease_token = gen_random_uuid(),
                next_retry_at = NULL,
                updated_at = NOW()
            WHERE id = ?
            RETURNING lease_token
            """;

    private static final String READ_UPDATED_AFTER_RETRY_SQL = """
            SELECT id, status, last_reserved_attempt_seq, provider_message_id, failure_reason, updated_at
            FROM public.notifications
            WHERE id = ?
            """;

    private final JdbcTemplate jdbcTemplate;
    private final AppProperties appProperties;
    private final AuditService auditService;
    private final WhatsAppWebhookReconciler reconciler;
    private final OutboxWorker outboxWorker;
    private final TransactionTemplate readOnlyTx;
    private final TransactionTemplate writeTx;

    public AdminNotificationService(
            JdbcTemplate jdbcTemplate,
            AppProperties appProperties,
            AuditService auditService,
            WhatsAppWebhookReconciler reconciler,
            OutboxWorker outboxWorker,
            PlatformTransactionManager transactionManager
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.appProperties = appProperties;
        this.auditService = auditService;
        this.reconciler = reconciler;
        this.outboxWorker = outboxWorker;
        this.readOnlyTx = new TransactionTemplate(transactionManager);
        this.readOnlyTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.readOnlyTx.setReadOnly(true);

        this.writeTx = new TransactionTemplate(transactionManager);
        this.writeTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public AdminNotificationsResponse listAdminNotifications(
            String deliveryModeParam,
            String statusParam,
            String bookingReferenceParam,
            int page,
            int size
    ) {
        return listAdminNotifications(deliveryModeParam, statusParam, null, bookingReferenceParam, page, size);
    }

    public AdminNotificationsResponse listAdminNotifications(
            String deliveryModeParam,
            String statusParam,
            String channelParam,
            String bookingReferenceParam,
            int page,
            int size
    ) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new BadRequestException(
                    "INVALID_PAGINATION",
                    "page must be >= 0 and size must be between 1 and " + MAX_PAGE_SIZE
            );
        }
        WhatsAppMode modeFilter = parseEnumOptional(deliveryModeParam, WhatsAppMode.class, "INVALID_DELIVERY_MODE");
        NotificationStatus statusFilter = parseEnumOptional(statusParam, NotificationStatus.class, "INVALID_NOTIFICATION_STATUS");
        NotificationChannel channelFilter = parseEnumOptional(channelParam, NotificationChannel.class, "INVALID_NOTIFICATION_CHANNEL");
        String refFilter = StringUtils.hasText(bookingReferenceParam) ? bookingReferenceParam.trim() : null;

        AdminConfigSummary configSummary = buildConfigSummary();

        return readOnlyTx.execute(txStatus -> {
            StringBuilder whereClause = new StringBuilder();
            List<Object> params = new ArrayList<>();
            if (modeFilter != null) {
                whereClause.append(" AND n.delivery_mode = ?");
                params.add(modeFilter.name());
            }
            if (statusFilter != null) {
                whereClause.append(" AND n.status = ?");
                params.add(statusFilter.name());
            }
            if (channelFilter != null) {
                whereClause.append(" AND n.channel = ?");
                params.add(channelFilter.name());
            }
            if (refFilter != null) {
                whereClause.append(" AND b.booking_reference ILIKE ? ESCAPE '\\'");
                params.add("%" + escapeLike(refFilter) + "%");
            }

            Long unmatchedGlobal = jdbcTemplate.queryForObject(GLOBAL_UNMATCHED_WEBHOOK_COUNT_SQL, Long.class);
            long globalUnmatchedCount = unmatchedGlobal == null ? 0L : unmatchedGlobal;

            Long total = jdbcTemplate.queryForObject(
                    ADMIN_COUNT_SQL + whereClause,
                    Long.class,
                    params.toArray()
            );
            long totalElements = total == null ? 0L : total;
            if (totalElements == 0) {
                return new AdminNotificationsResponse(
                        configSummary,
                        globalUnmatchedCount,
                        new PageResponse<>(List.of(), page, size, 0L, 0, true)
                );
            }

            List<Object> pageParams = new ArrayList<>(params);
            pageParams.add(size);
            pageParams.add((long) page * size);

            List<Map<String, Object>> baseRows = jdbcTemplate.queryForList(
                    ADMIN_SELECT_SQL + whereClause + " ORDER BY n.created_at DESC, n.id DESC LIMIT ? OFFSET ?",
                    pageParams.toArray()
            );

            Long[] idsArray = baseRows.stream()
                    .map(r -> ((Number) r.get("id")).longValue())
                    .toArray(Long[]::new);

            Map<Long, List<NotificationAttemptDto>> attemptsByNotif = loadAttemptsBatch(idsArray);
            Map<Long, AuditMetrics> auditByNotif = loadAuditMetricsBatch(idsArray);
            Map<Long, WebhookMetrics> webhookByNotif = loadWebhookMetricsBatch(idsArray);

            List<AdminNotificationItemDto> content = new ArrayList<>(baseRows.size());
            for (Map<String, Object> row : baseRows) {
                content.add(mapAdminItem(row, attemptsByNotif, auditByNotif, webhookByNotif));
            }

            int totalPages = (int) Math.ceil((double) totalElements / size);
            boolean isLast = totalPages == 0 || page >= totalPages - 1;
            return new AdminNotificationsResponse(
                    configSummary,
                    globalUnmatchedCount,
                    new PageResponse<>(content, page, size, totalElements, totalPages, isLast)
            );
        });
    }

    public AdminRetryResponse manualRetry(long adminUserId, long notificationId, AdminRetryRequest request) {
        if (request == null || !StringUtils.hasText(request.reason())) {
            throw new BadRequestException("RETRY_REASON_REQUIRED", "A non-blank reason is required for manual retry");
        }
        String cleanReason = request.reason().trim();

        // Fail fast before reconciliation on missing or non-external MOCK notifications
        List<Map<String, Object>> preCheck = jdbcTemplate.queryForList(PRE_CHECK_NOTIFICATION_SQL, notificationId);
        if (preCheck.isEmpty()) {
            throw new NotFoundException("NOTIFICATION_NOT_FOUND", "Notification not found");
        }
        Map<String, Object> pre = preCheck.getFirst();
        if (WhatsAppMode.valueOf((String) pre.get("delivery_mode")) == WhatsAppMode.MOCK
                || NotificationChannel.valueOf((String) pre.get("channel")) != NotificationChannel.WHATSAPP) {
            throw new BadRequestException(
                    "MOCK_OR_IN_APP_NOT_RETRYABLE",
                    "MOCK or IN_APP notifications cannot be dispatched externally"
            );
        }

        // Spec requirement: always run sequential webhook reconciliation BEFORE manual retry
        reconciler.reconcileAllForNotification(notificationId, null);

        String workerId = truncateWorkerId("admin-retry-" + adminUserId);
        ClaimedNotification claimed = writeTx.execute(txStatus -> {
            List<Map<String, Object>> lockedRows = jdbcTemplate.queryForList(LOCK_AND_VALIDATE_FOR_RETRY_SQL, notificationId);
            if (lockedRows.isEmpty()) {
                throw new NotFoundException("NOTIFICATION_NOT_FOUND", "Notification not found");
            }
            Map<String, Object> row = lockedRows.getFirst();
            WhatsAppMode mode = WhatsAppMode.valueOf((String) row.get("delivery_mode"));
            NotificationChannel channel = NotificationChannel.valueOf((String) row.get("channel"));
            if (mode == WhatsAppMode.MOCK || channel != NotificationChannel.WHATSAPP) {
                throw new BadRequestException(
                        "MOCK_OR_IN_APP_NOT_RETRYABLE",
                        "MOCK or IN_APP notifications cannot be dispatched externally"
                );
            }

            NotificationStatus currentStatus = NotificationStatus.valueOf((String) row.get("status"));
            if (currentStatus != NotificationStatus.FAILED
                    && currentStatus != NotificationStatus.DELIVERY_UNKNOWN
                    && currentStatus != NotificationStatus.UNAVAILABLE) {
                throw new ConflictException(
                        "NOTIFICATION_NOT_RETRYABLE",
                        "Notification cannot be retried in status " + currentStatus.name()
                );
            }

            if (currentStatus == NotificationStatus.DELIVERY_UNKNOWN
                    && !Boolean.TRUE.equals(request.confirmDuplicateRisk())) {
                throw new BadRequestException(
                        "CONFIRM_DUPLICATE_RISK_REQUIRED",
                        "Retrying a DELIVERY_UNKNOWN notification requires confirmDuplicateRisk=true"
                );
            }

            assertTestDispatchConfigured();

            int leaseSeconds = appProperties.whatsapp().outboxLeaseSeconds();
            UUID freshLeaseToken = jdbcTemplate.queryForObject(
                    CLAIM_MANUAL_RETRY_SQL,
                    UUID.class,
                    workerId,
                    leaseSeconds,
                    notificationId
            );

            Map<String, Object> auditDetails = new LinkedHashMap<>();
            auditDetails.put("previousStatus", currentStatus.name());
            auditDetails.put("confirmDuplicateRisk", Boolean.TRUE.equals(request.confirmDuplicateRisk()));
            auditDetails.put("reason", cleanReason);
            auditService.record(
                    adminUserId,
                    "NOTIFICATION_ADMIN_RETRY",
                    "NOTIFICATION",
                    notificationId,
                    auditDetails
            );

            return new ClaimedNotification(
                    notificationId,
                    ((Number) row.get("user_id")).longValue(),
                    row.get("booking_id") == null ? null : ((Number) row.get("booking_id")).longValue(),
                    mode,
                    (String) row.get("template_name"),
                    (String) row.get("rendered_message"),
                    freshLeaseToken,
                    ((Number) row.get("retry_count")).intValue(),
                    currentStatus,
                    true
            );
        });

        outboxWorker.dispatchClaimed(claimed, workerId);

        Map<String, Object> updated = jdbcTemplate.queryForMap(READ_UPDATED_AFTER_RETRY_SQL, notificationId);
        return new AdminRetryResponse(
                ((Number) updated.get("id")).longValue(),
                NotificationStatus.valueOf((String) updated.get("status")),
                ((Number) updated.get("last_reserved_attempt_seq")).intValue(),
                (String) updated.get("provider_message_id"),
                NotificationService.sanitizeFailureReason((String) updated.get("failure_reason")),
                ((Timestamp) updated.get("updated_at")).toInstant()
        );
    }

    private AdminConfigSummary buildConfigSummary() {
        AppProperties.Whatsapp wa = appProperties.whatsapp();
        String mode = wa.mode() == null ? "MOCK" : wa.mode().trim().toUpperCase(Locale.ROOT);
        String graphVersion = StringUtils.hasText(wa.graphApiVersion()) ? wa.graphApiVersion().trim() : "";
        return new AdminConfigSummary(
                mode,
                appProperties.payment().mode(),
                graphVersion,
                wa.testEnabled(),
                wa.liveEnabled()
        );
    }

    private void assertTestDispatchConfigured() {
        AppProperties.Whatsapp wa = appProperties.whatsapp();
        String mode = wa.mode() == null ? "" : wa.mode().trim().toUpperCase(Locale.ROOT);
        if (wa.liveEnabled() || !"TEST".equals(mode) || !wa.testEnabled()) {
            throw new BadRequestException(
                    "WHATSAPP_TEST_DISABLED",
                    "Manual external WhatsApp retry requires WHATSAPP_MODE=TEST and WHATSAPP_TEST_ENABLED=true"
            );
        }
    }

    private Map<Long, List<NotificationAttemptDto>> loadAttemptsBatch(Long[] notificationIds) {
        Map<Long, List<NotificationAttemptDto>> map = new HashMap<>();
        jdbcTemplate.query(
                BATCH_ATTEMPTS_SQL,
                rs -> {
                    long notifId = rs.getLong("notification_id");
                    Integer httpStatus = rs.getObject("http_status", Integer.class);
                    NotificationAttemptDto dto = new NotificationAttemptDto(
                            rs.getLong("id"),
                            rs.getInt("attempt_number"),
                            WhatsAppMode.valueOf(rs.getString("delivery_mode")),
                            httpStatus,
                            rs.getString("provider_status"),
                            rs.getString("provider_message_id"),
                            rs.getString("error_code"),
                            NotificationService.sanitizeFailureReason(rs.getString("error_detail")),
                            rs.getTimestamp("attempted_at").toInstant()
                    );
                    map.computeIfAbsent(notifId, k -> new ArrayList<>()).add(dto);
                },
                (Object) notificationIds
        );
        return map;
    }

    private record AuditMetrics(int manualRetryCount, boolean hadLeaseExpired) {
    }

    private Map<Long, AuditMetrics> loadAuditMetricsBatch(Long[] notificationIds) {
        Map<Long, AuditMetrics> map = new HashMap<>();
        jdbcTemplate.query(
                BATCH_AUDIT_METRICS_SQL,
                rs -> {
                    long notifId = rs.getLong("notification_id");
                    int manualRetries = rs.getInt("manual_retry_count");
                    boolean hadExpired = rs.getBoolean("had_lease_expired");
                    map.put(notifId, new AuditMetrics(manualRetries, hadExpired));
                },
                (Object) notificationIds
        );
        return map;
    }

    private record WebhookMetrics(int webhookEventCount, int unmatchedWebhookCount) {
    }

    private Map<Long, WebhookMetrics> loadWebhookMetricsBatch(Long[] notificationIds) {
        Map<Long, WebhookMetrics> map = new HashMap<>();
        jdbcTemplate.query(
                BATCH_WEBHOOK_METRICS_SQL,
                rs -> {
                    long notifId = rs.getLong("notification_id");
                    int count = rs.getInt("webhook_event_count");
                    int unmatched = rs.getInt("unmatched_webhook_count");
                    map.put(notifId, new WebhookMetrics(count, unmatched));
                },
                (Object) notificationIds
        );
        return map;
    }

    private AdminNotificationItemDto mapAdminItem(
            Map<String, Object> row,
            Map<Long, List<NotificationAttemptDto>> attemptsByNotif,
            Map<Long, AuditMetrics> auditByNotif,
            Map<Long, WebhookMetrics> webhookByNotif
    ) {
        long id = ((Number) row.get("id")).longValue();
        NotificationStatus status = NotificationStatus.valueOf((String) row.get("status"));
        WhatsAppMode deliveryMode = WhatsAppMode.valueOf((String) row.get("delivery_mode"));
        boolean autoRetrySafe = Boolean.TRUE.equals(row.get("is_auto_retry_safe"));
        boolean currentlyExpired = Boolean.TRUE.equals(row.get("currently_lease_expired"));

        List<NotificationAttemptDto> attempts = attemptsByNotif.getOrDefault(id, List.of());
        AuditMetrics auditMetrics = auditByNotif.getOrDefault(id, new AuditMetrics(0, false));
        WebhookMetrics webhookMetrics = webhookByNotif.getOrDefault(id, new WebhookMetrics(0, 0));

        NotificationAttemptDto latestAttempt = attempts.isEmpty() ? null : attempts.getLast();
        Instant lastAttemptAt = latestAttempt == null ? null : latestAttempt.attemptedAt();
        LastProviderResponseSummary lastProviderResponse = latestAttempt == null ? null : new LastProviderResponseSummary(
                latestAttempt.httpStatus(),
                latestAttempt.providerStatus(),
                latestAttempt.providerMessageId(),
                latestAttempt.errorCode(),
                latestAttempt.errorDetail(),
                latestAttempt.attemptedAt()
        );

        boolean requiresAdminIntervention = !autoRetrySafe
                && (status == NotificationStatus.FAILED
                || status == NotificationStatus.DELIVERY_UNKNOWN
                || status == NotificationStatus.UNAVAILABLE);

        boolean leaseExpired = currentlyExpired
                || (auditMetrics.hadLeaseExpired() && status == NotificationStatus.DELIVERY_UNKNOWN);

        return new AdminNotificationItemDto(
                id,
                ((Number) row.get("user_id")).longValue(),
                row.get("booking_id") == null ? null : ((Number) row.get("booking_id")).longValue(),
                (String) row.get("booking_reference"),
                NotificationEventType.valueOf((String) row.get("event_type")),
                NotificationChannel.valueOf((String) row.get("channel")),
                deliveryMode,
                (String) row.get("destination_masked"),
                (String) row.get("template_name"),
                status,
                Boolean.TRUE.equals(row.get("in_app_read")),
                (String) row.get("provider_message_id"),
                ((Number) row.get("last_reserved_attempt_seq")).intValue(),
                attempts.size(),
                ((Number) row.get("retry_count")).intValue(),
                auditMetrics.manualRetryCount(),
                webhookMetrics.webhookEventCount(),
                webhookMetrics.unmatchedWebhookCount() > 0,
                lastAttemptAt,
                lastProviderResponse,
                NotificationService.sanitizeFailureReason((String) row.get("failure_reason")),
                autoRetrySafe,
                requiresAdminIntervention,
                leaseExpired,
                (String) row.get("locked_by"),
                toInstant(row.get("locked_until")),
                toInstant(row.get("next_retry_at")),
                toInstant(row.get("created_at")),
                toInstant(row.get("updated_at")),
                toInstant(row.get("sent_at")),
                toInstant(row.get("delivered_at")),
                attempts
        );
    }

    private static Instant toInstant(Object value) {
        return value instanceof Timestamp ts ? ts.toInstant() : null;
    }

    private static String escapeLike(String raw) {
        return raw.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static String truncateWorkerId(String raw) {
        return raw.length() <= 64 ? raw : raw.substring(0, 64);
    }

    private static <E extends Enum<E>> E parseEnumOptional(String raw, Class<E> enumClass, String errorCode) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        try {
            return Enum.valueOf(enumClass, raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException(errorCode, "Invalid filter value: " + raw);
        }
    }
}
