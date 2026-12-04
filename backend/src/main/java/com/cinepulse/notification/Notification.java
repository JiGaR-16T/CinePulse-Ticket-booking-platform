package com.cinepulse.notification;

import com.cinepulse.booking.Booking;
import com.cinepulse.common.WhatsAppMode;
import com.cinepulse.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Outbox and in-app notification entity mapped to {@code public.notifications}.
 */
@Entity
@Table(name = "notifications")
public class Notification {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "booking_id", updatable = false)
    private Booking booking;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 32, updatable = false)
    private NotificationEventType eventType;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, length = 16, updatable = false)
    private NotificationChannel channel;

    @Enumerated(EnumType.STRING)
    @Column(name = "delivery_mode", nullable = false, length = 16)
    private WhatsAppMode deliveryMode;

    @Column(name = "destination_masked", length = 32)
    private String destinationMasked;

    @Column(name = "template_name", length = 64)
    private String templateName;

    @Column(name = "rendered_message", nullable = false, columnDefinition = "text")
    private String renderedMessage;

    @Column(name = "idempotency_key", nullable = false, unique = true, length = 80, updatable = false)
    private String idempotencyKey;

    @Column(name = "in_app_read", nullable = false)
    private boolean inAppRead;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    private NotificationStatus status;

    @Column(name = "is_auto_retry_safe", nullable = false)
    private boolean autoRetrySafe;

    @Column(name = "provider_message_id", length = 128)
    private String providerMessageId;

    @Column(name = "last_reserved_attempt_seq", nullable = false)
    private Integer lastReservedAttemptSeq;

    @Column(name = "retry_count", nullable = false)
    private Integer retryCount;

    @Column(name = "locked_by", length = 64)
    private String lockedBy;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "lease_token")
    private UUID leaseToken;

    @Column(name = "next_retry_at")
    private Instant nextRetryAt;

    @Column(name = "failure_reason", columnDefinition = "text")
    private String failureReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    protected Notification() {
    }

    public Long getId() {
        return id;
    }

    public User getUser() {
        return user;
    }

    public Booking getBooking() {
        return booking;
    }

    public NotificationEventType getEventType() {
        return eventType;
    }

    public NotificationChannel getChannel() {
        return channel;
    }

    public WhatsAppMode getDeliveryMode() {
        return deliveryMode;
    }

    public String getDestinationMasked() {
        return destinationMasked;
    }

    public String getTemplateName() {
        return templateName;
    }

    public String getRenderedMessage() {
        return renderedMessage;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public boolean isInAppRead() {
        return inAppRead;
    }

    public NotificationStatus getStatus() {
        return status;
    }

    public boolean isAutoRetrySafe() {
        return autoRetrySafe;
    }

    public String getProviderMessageId() {
        return providerMessageId;
    }

    public Integer getLastReservedAttemptSeq() {
        return lastReservedAttemptSeq;
    }

    public Integer getRetryCount() {
        return retryCount;
    }

    public String getLockedBy() {
        return lockedBy;
    }

    public Instant getLockedUntil() {
        return lockedUntil;
    }

    public UUID getLeaseToken() {
        return leaseToken;
    }

    public Instant getNextRetryAt() {
        return nextRetryAt;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getSentAt() {
        return sentAt;
    }

    public Instant getDeliveredAt() {
        return deliveredAt;
    }
}
