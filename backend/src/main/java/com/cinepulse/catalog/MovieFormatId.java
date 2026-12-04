package com.cinepulse.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.io.Serializable;
import java.util.Objects;

@Embeddable
public class MovieFormatId implements Serializable {

    @Column(name = "movie_id", nullable = false)
    private Long movieId;

    @Column(name = "format_id", nullable = false)
    private Long formatId;

    protected MovieFormatId() {
    }

    public MovieFormatId(Long movieId, Long formatId) {
        this.movieId = movieId;
        this.formatId = formatId;
    }

    public Long getMovieId() {
        return movieId;
    }

    public Long getFormatId() {
        return formatId;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof MovieFormatId that)) return false;
        return Objects.equals(movieId, that.movieId) && Objects.equals(formatId, that.formatId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(movieId, formatId);
    }
}
