package com.cinepulse.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;

@Entity
@Table(name = "seat_categories")
public class SeatCategory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "name", nullable = false, unique = true, length = 32)
    private String name;

    @Column(name = "default_multiplier", nullable = false, precision = 4, scale = 2)
    private BigDecimal defaultMultiplier;

    @Column(name = "display_order", nullable = false)
    private Integer displayOrder;

    protected SeatCategory() {
    }

    public SeatCategory(String name, BigDecimal defaultMultiplier, Integer displayOrder) {
        this.name = name;
        this.defaultMultiplier = defaultMultiplier;
        this.displayOrder = displayOrder;
    }

    public void update(String name, BigDecimal defaultMultiplier, Integer displayOrder) {
        this.name = name;
        this.defaultMultiplier = defaultMultiplier;
        this.displayOrder = displayOrder;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public BigDecimal getDefaultMultiplier() {
        return defaultMultiplier;
    }

    public Integer getDisplayOrder() {
        return displayOrder;
    }
}
