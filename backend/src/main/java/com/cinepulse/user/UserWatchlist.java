package com.cinepulse.user;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "user_watchlist")
public class UserWatchlist {

    @EmbeddedId
    private UserWatchlistId id;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected UserWatchlist() {
    }

    public UserWatchlistId getId() {
        return id;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
