package com.cinepulse.show;

import com.cinepulse.catalog.Screen;
import com.cinepulse.catalog.Seat;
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

/**
 * Per-show seat inventory mapped to {@code public.show_seats}.
 * Per V1 K1 column grants, {@code show_id}, {@code seat_id}, and
 * {@code screen_id} are non-updatable.
 */
@Entity
@Table(name = "show_seats")
public class ShowSeat {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "show_id", nullable = false, updatable = false)
    private Show show;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "seat_id", nullable = false, updatable = false)
    private Seat seat;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "screen_id", nullable = false, updatable = false)
    private Screen screen;

    @Column(name = "price", nullable = false, precision = 10, scale = 2, updatable = false)
    private BigDecimal price;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private ShowSeatStatus status;

    @Column(name = "held_by_user_id")
    private Long heldByUserId;

    @Column(name = "hold_expires_at")
    private Instant holdExpiresAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected ShowSeat() {
    }

    public void holdFor(long userId, Instant expiresAt) {
        this.status = ShowSeatStatus.HOLD;
        this.heldByUserId = userId;
        this.holdExpiresAt = expiresAt;
    }

    public void releaseHold() {
        this.status = ShowSeatStatus.AVAILABLE;
        this.heldByUserId = null;
        this.holdExpiresAt = null;
    }

    public Long getId() {
        return id;
    }

    public Show getShow() {
        return show;
    }

    public Seat getSeat() {
        return seat;
    }

    public Screen getScreen() {
        return screen;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public ShowSeatStatus getStatus() {
        return status;
    }

    public Long getHeldByUserId() {
        return heldByUserId;
    }

    public Instant getHoldExpiresAt() {
        return holdExpiresAt;
    }

    public Long getVersion() {
        return version;
    }
}
