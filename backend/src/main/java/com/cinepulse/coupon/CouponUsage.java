package com.cinepulse.coupon;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
 * Coupon redemption ledger row mapped to {@code public.coupon_usage}.
 * Uses scalar {@code userId} and {@code bookingId} to preserve an acyclic module DAG.
 */
@Entity
@Table(name = "coupon_usage")
public class CouponUsage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "coupon_id", nullable = false, updatable = false)
    private Coupon coupon;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Column(name = "booking_id", nullable = false, unique = true, updatable = false)
    private Long bookingId;

    @Column(name = "discount_applied", nullable = false, precision = 10, scale = 2, updatable = false)
    private BigDecimal discountApplied;

    @Column(name = "used_at", nullable = false, updatable = false)
    private Instant usedAt;

    protected CouponUsage() {
    }

    public CouponUsage(
            Coupon coupon,
            Long userId,
            Long bookingId,
            BigDecimal discountApplied,
            Instant usedAt
    ) {
        this.coupon = coupon;
        this.userId = userId;
        this.bookingId = bookingId;
        this.discountApplied = discountApplied;
        this.usedAt = usedAt;
    }

    public Long getId() {
        return id;
    }

    public Coupon getCoupon() {
        return coupon;
    }

    public Long getUserId() {
        return userId;
    }

    public Long getBookingId() {
        return bookingId;
    }

    public BigDecimal getDiscountApplied() {
        return discountApplied;
    }

    public Instant getUsedAt() {
        return usedAt;
    }
}
