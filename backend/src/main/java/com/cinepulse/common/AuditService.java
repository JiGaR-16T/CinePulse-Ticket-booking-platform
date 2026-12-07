package com.cinepulse.common;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Types;
import java.util.Map;

/**
 * Append-only audit writer inserting into {@code public.audit_logs} via the primary
 * ({@code cinepulse_app}) DataSource with optional {@code uq_al_dedup_key} deduplication.
 */
@Service
@Profile("!foundation-smoke")
public class AuditService {

    private static final String INSERT_SQL = """
            INSERT INTO public.audit_logs (
                actor_user_id, action, entity_type, entity_id,
                provider_message_id, webhook_status, provider_event_at,
                biz_opaque_ref, event_dedup_key, details
            )
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (event_dedup_key) WHERE event_dedup_key IS NOT NULL DO NOTHING
            """;

    private static final int[] ARG_TYPES = {
            Types.BIGINT,
            Types.VARCHAR,
            Types.VARCHAR,
            Types.BIGINT,
            Types.VARCHAR,
            Types.VARCHAR,
            Types.TIMESTAMP,
            Types.VARCHAR,
            Types.VARCHAR,
            Types.VARCHAR
    };

    private final JdbcTemplate jdbcTemplate;
    private final JsonMapper jsonMapper;

    public AuditService(JdbcTemplate jdbcTemplate, JsonMapper jsonMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.jsonMapper = jsonMapper;
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public boolean record(
            Long actorUserId,
            String action,
            String entityType,
            Long entityId,
            Map<String, ?> details
    ) {
        return insertAuditRow(actorUserId, action, entityType, entityId, details, null);
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public boolean record(
            Long actorUserId,
            String action,
            String entityType,
            Long entityId,
            Map<String, ?> details,
            String dedupKey
    ) {
        return insertAuditRow(actorUserId, action, entityType, entityId, details, dedupKey);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean recordInNewTransaction(
            Long actorUserId,
            String action,
            String entityType,
            Long entityId,
            Map<String, ?> details
    ) {
        return insertAuditRow(actorUserId, action, entityType, entityId, details, null);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean recordInNewTransaction(
            Long actorUserId,
            String action,
            String entityType,
            Long entityId,
            Map<String, ?> details,
            String dedupKey
    ) {
        return insertAuditRow(actorUserId, action, entityType, entityId, details, dedupKey);
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public boolean recordWebhookAudit(
            Long actorUserId,
            String action,
            String entityType,
            Long entityId,
            String providerMessageId,
            String webhookStatus,
            java.time.Instant providerEventAt,
            String bizOpaqueRef,
            String dedupKey,
            Map<String, ?> details
    ) {
        return insertAuditRow(
                actorUserId,
                action,
                entityType,
                entityId,
                providerMessageId,
                webhookStatus,
                providerEventAt,
                bizOpaqueRef,
                details,
                dedupKey
        );
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public boolean recordWithProviderContext(
            Long actorUserId,
            String action,
            String entityType,
            Long entityId,
            String providerMessageId,
            String bizOpaqueRef,
            Map<String, ?> details
    ) {
        return insertAuditRow(actorUserId, action, entityType, entityId, providerMessageId, null, null, bizOpaqueRef, details, null);
    }

    private boolean insertAuditRow(
            Long actorUserId,
            String action,
            String entityType,
            Long entityId,
            Map<String, ?> details,
            String dedupKey
    ) {
        return insertAuditRow(actorUserId, action, entityType, entityId, null, null, null, null, details, dedupKey);
    }

    private boolean insertAuditRow(
            Long actorUserId,
            String action,
            String entityType,
            Long entityId,
            String providerMessageId,
            String webhookStatus,
            java.time.Instant providerEventAt,
            String bizOpaqueRef,
            Map<String, ?> details,
            String dedupKey
    ) {
        String serializedDetails = serializeDetails(details);
        java.sql.Timestamp ts = providerEventAt == null ? null : java.sql.Timestamp.from(providerEventAt);
        int affected = jdbcTemplate.update(
                INSERT_SQL,
                new Object[]{
                        actorUserId,
                        action,
                        entityType,
                        entityId,
                        providerMessageId,
                        webhookStatus,
                        ts,
                        bizOpaqueRef,
                        dedupKey,
                        serializedDetails
                },
                ARG_TYPES
        );
        return affected > 0;
    }

    private String serializeDetails(Map<String, ?> details) {
        if (details == null || details.isEmpty()) {
            return null;
        }
        return jsonMapper.writeValueAsString(details);
    }
}
