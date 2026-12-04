package com.cinepulse.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "cities")
public class City {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "state", nullable = false, length = 100)
    private String state;

    @Column(name = "is_popular", nullable = false)
    private boolean popular;

    protected City() {
    }

    public City(String name, String state, boolean popular) {
        this.name = name;
        this.state = state;
        this.popular = popular;
    }

    public void update(String name, String state, boolean popular) {
        this.name = name;
        this.state = state;
        this.popular = popular;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getState() {
        return state;
    }

    public boolean isPopular() {
        return popular;
    }
}
