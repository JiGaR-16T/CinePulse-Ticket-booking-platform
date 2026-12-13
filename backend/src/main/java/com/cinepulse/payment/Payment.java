package com.cinepulse.payment;

import com.cinepulse.booking.Booking;
import com.cinepulse.common.PaymentMode;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Simulated payment record mapped to {@code public.payments} (MOCK_GATEWAY only).
 */
@Entity
@Table(name = "payments")
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "booking_id", nullable = false, updatable = false)
    private Booking booking;

    @Column(name = "idempotency_key", nullable = false, unique = true, updatable = false)
    private UUID idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_mode", nullable = false, length = 16, updatable = false)
    private PaymentMode paymentMode;

    @Enumerated(EnumType.STRING)
    @Column(name = "provider_code", nullable = false, length = 32, updatable = false)
    private PaymentProviderCode providerCode;

    @Column(name = "amount", nullable = false, precision = 10, scale = 2, updatable = false)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", nullable = false, length = 24, updatable = false)
    private PaymentMethod paymentMethod;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_status", nullable = false, length = 16)
    private PaymentStatus paymentStatus;

    @Column(name = "transaction_ref", nullable = false, unique = true, length = 64, updatable = false)
    private String transactionRef;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "paid_at")
    private Instant paidAt;

    @Column(name = "external_payment_id", length = 64)
    private String externalPaymentId;

    @Column(name = "utr", length = 64)
    private String utr;

    @Column(name = "settlement_state", length = 32)
    private String settlementState;

    @Column(name = "checkout_url", columnDefinition = "TEXT")
    private String checkoutUrl;

    @Column(name = "last_webhook_delivery_id", length = 64)
    private String lastWebhookDeliveryId;

    protected Payment() {
    }

    public Payment(
            Booking booking,
            UUID idempotencyKey,
            PaymentMode paymentMode,
            PaymentProviderCode providerCode,
            BigDecimal amount,
            PaymentMethod paymentMethod,
            String transactionRef,
            Instant createdAt
    ) {
        this.booking = booking;
        this.idempotencyKey = idempotencyKey;
        this.paymentMode = paymentMode;
        this.providerCode = providerCode;
        this.amount = amount;
        this.paymentMethod = paymentMethod;
        this.paymentStatus = PaymentStatus.PENDING;
        this.transactionRef = transactionRef;
        this.createdAt = createdAt;
        this.paidAt = null;
    }

    public void markOutcome(PaymentStatus terminalStatus, Instant paidAt) {
        this.paymentStatus = terminalStatus;
        this.paidAt = paidAt;
    }

    public void attachExternalOrder(String externalPaymentId, String checkoutUrl) {
        this.externalPaymentId = externalPaymentId;
        this.checkoutUrl = checkoutUrl;
    }

    public void updateYoupiMetadata(String utr, String settlementState, String deliveryId) {
        if (utr != null && !utr.isBlank()) {
            this.utr = utr;
        }
        if (settlementState != null && !settlementState.isBlank()) {
            this.settlementState = settlementState;
        }
        if (deliveryId != null && !deliveryId.isBlank()) {
            this.lastWebhookDeliveryId = deliveryId;
        }
    }

    public Long getId() {
        return id;
    }

    public Booking getBooking() {
        return booking;
    }

    public UUID getIdempotencyKey() {
        return idempotencyKey;
    }

    public PaymentMode getPaymentMode() {
        return paymentMode;
    }

    public PaymentProviderCode getProviderCode() {
        return providerCode;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public PaymentMethod getPaymentMethod() {
        return paymentMethod;
    }

    public PaymentStatus getPaymentStatus() {
        return paymentStatus;
    }

    public String getTransactionRef() {
        return transactionRef;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getPaidAt() {
        return paidAt;
    }

    public String getExternalPaymentId() {
        return externalPaymentId;
    }

    public String getUtr() {
        return utr;
    }

    public String getSettlementState() {
        return settlementState;
    }

    public String getCheckoutUrl() {
        return checkoutUrl;
    }

    public String getLastWebhookDeliveryId() {
        return lastWebhookDeliveryId;
    }
}
