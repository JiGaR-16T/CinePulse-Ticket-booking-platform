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
@Table(name = "screens")
public class Screen {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "theater_id", nullable = false)
    private Theater theater;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "total_seats", nullable = false)
    private Integer totalSeats;

    @Column(name = "sound_type", length = 64)
    private String soundType;

    protected Screen() {
    }

    public Screen(Theater theater, String name, Integer totalSeats, String soundType) {
        this.theater = theater;
        this.name = name;
        this.totalSeats = totalSeats;
        this.soundType = soundType;
    }

    public void update(Theater theater, String name, String soundType) {
        this.theater = theater;
        this.name = name;
        this.soundType = soundType;
    }

    public void setTotalSeats(Integer totalSeats) {
        this.totalSeats = totalSeats;
    }

    public Long getId() {
        return id;
    }

    public Theater getTheater() {
        return theater;
    }

    public String getName() {
        return name;
    }

    public Integer getTotalSeats() {
        return totalSeats;
    }

    public String getSoundType() {
        return soundType;
    }
}
