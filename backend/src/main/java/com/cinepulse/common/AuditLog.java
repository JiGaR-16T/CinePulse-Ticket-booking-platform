package com.cinepulse.common;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import java.time.Instant;

/**
 * Append-only audit log entry mapped to {@code public.audit_logs}.
 */
@Entity
@Immutable
@Table(name = "audit_logs")
public class AuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "actor_user_id", updatable = false)
    private Long actorUserId;

    @Column(name = "action", nullable = false, length = 64, updatable = false)
    private String action;

    @Column(name = "entity_type", nullable = false, length = 64, updatable = false)
    private String entityType;

    @Column(name = "entity_id", updatable = false)
    private Long entityId;

    @Column(name = "provider_message_id", length = 128, updatable = false)
    private String providerMessageId;

    @Column(name = "webhook_status", length = 32, updatable = false)
    private String webhookStatus;

    @Column(name = "provider_event_at", updatable = false)
    private Instant providerEventAt;

    @Column(name = "biz_opaque_ref", length = 128, updatable = false)
    private String bizOpaqueRef;

    @Column(name = "event_dedup_key", length = 128, updatable = false)
    private String eventDedupKey;

    @Column(name = "details", columnDefinition = "text", updatable = false)
    private String details;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected AuditLog() {
    }

    public Long getId() {
        return id;
    }

    public Long getActorUserId() {
        return actorUserId;
    }

    public String getAction() {
        return action;
    }

    public String getEntityType() {
        return entityType;
    }

    public Long getEntityId() {
        return entityId;
    }

    public String getProviderMessageId() {
        return providerMessageId;
    }

    public String getWebhookStatus() {
        return webhookStatus;
    }

    public Instant getProviderEventAt() {
        return providerEventAt;
    }

    public String getBizOpaqueRef() {
        return bizOpaqueRef;
    }

    public String getEventDedupKey() {
        return eventDedupKey;
    }

    public String getDetails() {
        return details;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
