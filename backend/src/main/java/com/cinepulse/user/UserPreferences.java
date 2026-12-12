package com.cinepulse.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "user_preferences")
public class UserPreferences {

    @Id
    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "theme_id", nullable = false, length = 40)
    private String themeId = "midnight-cinema";

    @Column(name = "preferred_genres", columnDefinition = "text")
    private String preferredGenres;

    @Column(name = "preferred_languages", columnDefinition = "text")
    private String preferredLanguages;

    @Column(name = "ambient_glow_enabled", nullable = false)
    private boolean ambientGlowEnabled = true;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected UserPreferences() {
    }

    public Long getUserId() {
        return userId;
    }

    public String getThemeId() {
        return themeId;
    }

    public String getPreferredGenres() {
        return preferredGenres;
    }

    public String getPreferredLanguages() {
        return preferredLanguages;
    }

    public boolean isAmbientGlowEnabled() {
        return ambientGlowEnabled;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
