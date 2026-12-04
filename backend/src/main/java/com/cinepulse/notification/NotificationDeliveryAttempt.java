package com.cinepulse.notification;

import com.cinepulse.common.WhatsAppMode;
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
import org.hibernate.annotations.Immutable;

import java.time.Instant;

/**
 * Append-only external HTTP delivery attempt log mapped to {@code public.notification_delivery_attempts}.
 */
@Entity
@Immutable
@Table(name = "notification_delivery_attempts")
public class NotificationDeliveryAttempt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "notification_id", nullable = false, updatable = false)
    private Notification notification;

    @Column(name = "attempt_number", nullable = false, updatable = false)
    private Integer attemptNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "delivery_mode", nullable = false, length = 16, updatable = false)
    private WhatsAppMode deliveryMode;

    @Column(name = "http_status", updatable = false)
    private Integer httpStatus;

    @Column(name = "provider_status", length = 32, updatable = false)
    private String providerStatus;

    @Column(name = "provider_message_id", length = 128, updatable = false)
    private String providerMessageId;

    @Column(name = "error_code", length = 64, updatable = false)
    private String errorCode;

    @Column(name = "error_detail", columnDefinition = "text", updatable = false)
    private String errorDetail;

    @Column(name = "attempted_at", nullable = false, updatable = false)
    private Instant attemptedAt;

    protected NotificationDeliveryAttempt() {
    }

    public Long getId() {
        return id;
    }

    public Notification getNotification() {
        return notification;
    }

    public Integer getAttemptNumber() {
        return attemptNumber;
    }

    public WhatsAppMode getDeliveryMode() {
        return deliveryMode;
    }

    public Integer getHttpStatus() {
        return httpStatus;
    }

    public String getProviderStatus() {
        return providerStatus;
    }

    public String getProviderMessageId() {
        return providerMessageId;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getErrorDetail() {
        return errorDetail;
    }

    public Instant getAttemptedAt() {
        return attemptedAt;
    }
}
