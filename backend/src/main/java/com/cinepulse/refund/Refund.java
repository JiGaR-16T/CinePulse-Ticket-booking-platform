package com.cinepulse.refund;

import com.cinepulse.booking.Booking;
import com.cinepulse.common.PaymentMode;
import com.cinepulse.payment.Payment;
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

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Full refund entity mapped to {@code public.refunds} (supports {@code MOCK}, {@code STRIPE},
 * and historical {@code YOUPI} rows).
 */
@Entity
@Table(name = "refunds")
public class Refund {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "payment_id", nullable = false, updatable = false)
    private Payment payment;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "booking_id", nullable = false, updatable = false)
    private Booking booking;

    @Enumerated(EnumType.STRING)
    @Column(name = "refund_mode", nullable = false, length = 16, updatable = false)
    private PaymentMode refundMode;

    @Column(name = "amount", nullable = false, precision = 10, scale = 2, updatable = false)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "refund_status", nullable = false, length = 16)
    private RefundStatus refundStatus;

    @Column(name = "reason", length = 255)
    private String reason;

    @Column(name = "refund_ref", nullable = false, unique = true, length = 64, updatable = false)
    private String refundRef;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "initiated_by_user_id", updatable = false)
    private User initiatedByUser;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    protected Refund() {
    }

    public Refund(
            Payment payment,
            Booking booking,
            BigDecimal amount,
            String reason,
            String refundRef,
            User initiatedByUser,
            Instant createdAt
    ) {
        this(payment, booking, PaymentMode.MOCK, amount, reason, refundRef, initiatedByUser, createdAt);
    }

    public Refund(
            Payment payment,
            Booking booking,
            PaymentMode refundMode,
            BigDecimal amount,
            String reason,
            String refundRef,
            User initiatedByUser,
            Instant createdAt
    ) {
        this.payment = payment;
        this.booking = booking;
        this.refundMode = refundMode == null ? PaymentMode.MOCK : refundMode;
        this.amount = amount;
        this.refundStatus = RefundStatus.INITIATED;
        this.reason = reason;
        this.refundRef = refundRef;
        this.initiatedByUser = initiatedByUser;
        this.createdAt = createdAt;
        this.completedAt = null;
    }

    public void markProcessed(Instant completedAt) {
        this.refundStatus = RefundStatus.PROCESSED;
        this.completedAt = completedAt;
    }

    public void markFailed() {
        this.refundStatus = RefundStatus.FAILED;
        this.completedAt = null;
    }

    public Long getId() {
        return id;
    }

    public Payment getPayment() {
        return payment;
    }

    public Booking getBooking() {
        return booking;
    }

    public PaymentMode getRefundMode() {
        return refundMode;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public RefundStatus getRefundStatus() {
        return refundStatus;
    }

    public String getReason() {
        return reason;
    }

    public String getRefundRef() {
        return refundRef;
    }

    public User getInitiatedByUser() {
        return initiatedByUser;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }
}
