package com.cinepulse.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "seats")
public class Seat {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "screen_id", nullable = false)
    private Screen screen;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "seat_category_id", nullable = false)
    private SeatCategory seatCategory;

    @Column(name = "seat_number", nullable = false, length = 16)
    private String seatNumber;

    @Column(name = "seat_row", nullable = false, length = 8)
    private String seatRow;

    @Column(name = "seat_col", nullable = false)
    private Integer seatCol;

    @Column(name = "is_active", nullable = false)
    private boolean active;

    protected Seat() {
    }

    public Seat(
            Screen screen,
            SeatCategory seatCategory,
            String seatNumber,
            String seatRow,
            Integer seatCol,
            boolean active
    ) {
        this.screen = screen;
        this.seatCategory = seatCategory;
        this.seatNumber = seatNumber;
        this.seatRow = seatRow;
        this.seatCol = seatCol;
        this.active = active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public Long getId() {
        return id;
    }

    public Screen getScreen() {
        return screen;
    }

    public SeatCategory getSeatCategory() {
        return seatCategory;
    }

    public String getSeatNumber() {
        return seatNumber;
    }

    public String getSeatRow() {
        return seatRow;
    }

    public Integer getSeatCol() {
        return seatCol;
    }

    public boolean isActive() {
        return active;
    }
}
