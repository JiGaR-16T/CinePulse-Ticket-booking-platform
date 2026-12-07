package com.cinepulse.booking;

import com.cinepulse.coupon.Coupon;
import com.cinepulse.show.Show;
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
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Ticket booking entity mapped to {@code public.bookings}.
 */
@Entity
@Table(name = "bookings")
public class Booking {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "booking_reference", nullable = false, unique = true, length = 24, updatable = false)
    private String bookingReference;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "show_id", nullable = false, updatable = false)
    private Show show;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "coupon_id")
    private Coupon coupon;

    @Column(name = "ticket_subtotal", nullable = false, precision = 10, scale = 2)
    private BigDecimal ticketSubtotal;

    @Column(name = "convenience_fee", nullable = false, precision = 10, scale = 2)
    private BigDecimal convenienceFee;

    @Column(name = "discount_amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal discountAmount;

    @Column(name = "total_price", nullable = false, precision = 10, scale = 2)
    private BigDecimal totalPrice;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private BookingStatus status;

    @Column(name = "idempotency_key", nullable = false, unique = true, updatable = false)
    private UUID idempotencyKey;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "hold_expires_at", updatable = false)
    private Instant holdExpiresAt;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected Booking() {
    }

    public Booking(
            String bookingReference,
            User user,
            Show show,
            BigDecimal ticketSubtotal,
            BigDecimal convenienceFee,
            BigDecimal discountAmount,
            BigDecimal totalPrice,
            BookingStatus status,
            UUID idempotencyKey,
            Instant createdAt,
            Instant holdExpiresAt
    ) {
        this.bookingReference = bookingReference;
        this.user = user;
        this.show = show;
        this.ticketSubtotal = ticketSubtotal;
        this.convenienceFee = convenienceFee;
        this.discountAmount = discountAmount;
        this.totalPrice = totalPrice;
        this.status = status;
        this.idempotencyKey = idempotencyKey;
        this.createdAt = createdAt;
        this.holdExpiresAt = holdExpiresAt;
    }

    public void markExpired() {
        this.status = BookingStatus.EXPIRED;
    }

    public void markFailed() {
        this.status = BookingStatus.FAILED;
    }

    public void markConfirmed(Instant confirmedAt) {
        this.status = BookingStatus.CONFIRMED;
        this.confirmedAt = confirmedAt;
    }

    public void markCancelled(Instant cancelledAt) {
        this.status = BookingStatus.CANCELLED;
        this.cancelledAt = cancelledAt;
    }

    public void applyCoupon(Coupon coupon, BigDecimal discountAmount, BigDecimal totalPrice) {
        this.coupon = coupon;
        this.discountAmount = discountAmount;
        this.totalPrice = totalPrice;
    }

    public void clearCoupon(BigDecimal totalPrice) {
        this.coupon = null;
        this.discountAmount = BigDecimal.ZERO.setScale(2, java.math.RoundingMode.HALF_UP);
        this.totalPrice = totalPrice;
    }

    public Long getId() {
        return id;
    }

    public String getBookingReference() {
        return bookingReference;
    }

    public User getUser() {
        return user;
    }

    public Show getShow() {
        return show;
    }

    public Coupon getCoupon() {
        return coupon;
    }

    public BigDecimal getTicketSubtotal() {
        return ticketSubtotal;
    }

    public BigDecimal getConvenienceFee() {
        return convenienceFee;
    }

    public BigDecimal getDiscountAmount() {
        return discountAmount;
    }

    public BigDecimal getTotalPrice() {
        return totalPrice;
    }

    public BookingStatus getStatus() {
        return status;
    }

    public UUID getIdempotencyKey() {
        return idempotencyKey;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getHoldExpiresAt() {
        return holdExpiresAt;
    }

    public Instant getConfirmedAt() {
        return confirmedAt;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public Long getVersion() {
        return version;
    }
}
