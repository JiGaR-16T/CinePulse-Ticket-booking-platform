package com.cinepulse.show;

import com.cinepulse.catalog.Format;
import com.cinepulse.catalog.Language;
import com.cinepulse.catalog.Movie;
import com.cinepulse.catalog.Screen;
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

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "shows")
public class Show {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "movie_id", nullable = false)
    private Movie movie;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "screen_id", nullable = false)
    private Screen screen;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "language_id", nullable = false)
    private Language language;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "format_id", nullable = false)
    private Format format;

    @Column(name = "start_at", nullable = false)
    private Instant startAt;

    @Column(name = "end_at", nullable = false)
    private Instant endAt;

    @Column(name = "buffer_minutes", nullable = false)
    private Integer bufferMinutes;

    @Column(name = "cleaning_end_at", nullable = false)
    private Instant cleaningEndAt;

    @Column(name = "base_price", nullable = false, precision = 10, scale = 2)
    private BigDecimal basePrice;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private ShowStatus status;

    protected Show() {
    }

    public Show(
            Movie movie,
            Screen screen,
            Language language,
            Format format,
            Instant startAt,
            Instant endAt,
            Integer bufferMinutes,
            Instant cleaningEndAt,
            BigDecimal basePrice,
            ShowStatus status
    ) {
        this.movie = movie;
        this.screen = screen;
        this.language = language;
        this.format = format;
        this.startAt = startAt;
        this.endAt = endAt;
        this.bufferMinutes = bufferMinutes;
        this.cleaningEndAt = cleaningEndAt;
        this.basePrice = basePrice;
        this.status = status;
    }

    public Long getId() {
        return id;
    }

    public Movie getMovie() {
        return movie;
    }

    public Screen getScreen() {
        return screen;
    }

    public Language getLanguage() {
        return language;
    }

    public Format getFormat() {
        return format;
    }

    public Instant getStartAt() {
        return startAt;
    }

    public Instant getEndAt() {
        return endAt;
    }

    public Integer getBufferMinutes() {
        return bufferMinutes;
    }

    public Instant getCleaningEndAt() {
        return cleaningEndAt;
    }

    public BigDecimal getBasePrice() {
        return basePrice;
    }

    public ShowStatus getStatus() {
        return status;
    }

    public void markCancelled() {
        this.status = ShowStatus.CANCELLED;
    }
}
