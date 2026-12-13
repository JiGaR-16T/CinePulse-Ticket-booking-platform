package com.cinepulse.payment.youpi;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Durable webhook delivery deduplication record mapped to {@code public.youpi_webhook_deliveries}.
 */
@Entity
@Table(name = "youpi_webhook_deliveries")
public class YoupiWebhookDelivery {

    @Id
    @Column(name = "delivery_id", nullable = false, length = 64, updatable = false)
    private String deliveryId;

    @Column(name = "external_payment_id", nullable = false, length = 64, updatable = false)
    private String externalPaymentId;

    @Column(name = "event_type", nullable = false, length = 32, updatable = false)
    private String eventType;

    @Column(name = "outcome_status", nullable = false, length = 32, updatable = false)
    private String outcomeStatus;

    @Column(name = "received_at", nullable = false, updatable = false)
    private Instant receivedAt;

    protected YoupiWebhookDelivery() {
    }

    public String getDeliveryId() {
        return deliveryId;
    }

    public String getExternalPaymentId() {
        return externalPaymentId;
    }

    public String getEventType() {
        return eventType;
    }

    public String getOutcomeStatus() {
        return outcomeStatus;
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }
}
