package com.cinepulse.admin;

import java.time.Instant;
import java.util.Map;

/**
 * Sanitized read-only DTO for {@code GET /api/v1/admin/audit-logs}.
 */
public record AuditLogDto(
        long id,
        Long actorUserId,
        String actorEmail,
        String action,
        String entityType,
        Long entityId,
        String providerMessageId,
        String webhookStatus,
        Instant providerEventAt,
        String bizOpaqueRef,
        String eventDedupKey,
        Map<String, Object> details,
        Instant createdAt
) {
}
