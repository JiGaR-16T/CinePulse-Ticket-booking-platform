package com.cinepulse.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "movies")
public class Movie {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "title", nullable = false, length = 255)
    private String title;

    @Column(name = "description", columnDefinition = "text")
    private String description;

    @Column(name = "duration_minutes", nullable = false)
    private Integer durationMinutes;

    @Column(name = "certification", nullable = false, length = 16)
    private String certification;

    @Column(name = "rating", nullable = false, precision = 3, scale = 1)
    private BigDecimal rating;

    @Column(name = "votes_count", nullable = false)
    private Integer votesCount;

    @Column(name = "release_date", nullable = false)
    private LocalDate releaseDate;

    @Column(name = "poster_url", columnDefinition = "text")
    private String posterUrl;

    @Column(name = "trailer_url", columnDefinition = "text")
    private String trailerUrl;

    @Column(name = "is_active", nullable = false)
    private boolean active;

    protected Movie() {
    }

    public Movie(
            String title,
            String description,
            Integer durationMinutes,
            String certification,
            BigDecimal rating,
            Integer votesCount,
            LocalDate releaseDate,
            String posterUrl,
            String trailerUrl,
            boolean active
    ) {
        this.title = title;
        this.description = description;
        this.durationMinutes = durationMinutes;
        this.certification = certification;
        this.rating = rating;
        this.votesCount = votesCount;
        this.releaseDate = releaseDate;
        this.posterUrl = posterUrl;
        this.trailerUrl = trailerUrl;
        this.active = active;
    }

    public void updateMetadata(
            String title,
            String description,
            Integer durationMinutes,
            String certification,
            LocalDate releaseDate,
            String posterUrl,
            String trailerUrl,
            boolean active
    ) {
        this.title = title;
        this.description = description;
        this.durationMinutes = durationMinutes;
        this.certification = certification;
        this.releaseDate = releaseDate;
        this.posterUrl = posterUrl;
        this.trailerUrl = trailerUrl;
        this.active = active;
    }

    public Long getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public Integer getDurationMinutes() {
        return durationMinutes;
    }

    public String getCertification() {
        return certification;
    }

    public BigDecimal getRating() {
        return rating;
    }

    public Integer getVotesCount() {
        return votesCount;
    }

    public LocalDate getReleaseDate() {
        return releaseDate;
    }

    public String getPosterUrl() {
        return posterUrl;
    }

    public String getTrailerUrl() {
        return trailerUrl;
    }

    public boolean isActive() {
        return active;
    }
}
