package com.cinepulse.booking;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;

/**
 * Append-only seat snapshot row mapped to {@code public.booking_seats}.
 */
@Entity
@Immutable
@Table(name = "booking_seats")
public class BookingSeat {

    @EmbeddedId
    private BookingSeatId id;

    @Column(name = "show_id", nullable = false, updatable = false)
    private Long showId;

    @Column(name = "seat_price", nullable = false, precision = 10, scale = 2, updatable = false)
    private BigDecimal seatPrice;

    @Column(name = "seat_number_snapshot", nullable = false, length = 16, updatable = false)
    private String seatNumberSnapshot;

    @Column(name = "seat_category_snapshot", nullable = false, length = 32, updatable = false)
    private String seatCategorySnapshot;

    protected BookingSeat() {
    }

    public BookingSeatId getId() {
        return id;
    }

    public Long getShowId() {
        return showId;
    }

    public BigDecimal getSeatPrice() {
        return seatPrice;
    }

    public String getSeatNumberSnapshot() {
        return seatNumberSnapshot;
    }

    public String getSeatCategorySnapshot() {
        return seatCategorySnapshot;
    }
}
