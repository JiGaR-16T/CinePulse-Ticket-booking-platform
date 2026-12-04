package com.cinepulse.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.io.Serializable;
import java.util.Objects;

@Embeddable
public class MovieLanguageId implements Serializable {

    @Column(name = "movie_id", nullable = false)
    private Long movieId;

    @Column(name = "language_id", nullable = false)
    private Long languageId;

    protected MovieLanguageId() {
    }

    public MovieLanguageId(Long movieId, Long languageId) {
        this.movieId = movieId;
        this.languageId = languageId;
    }

    public Long getMovieId() {
        return movieId;
    }

    public Long getLanguageId() {
        return languageId;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof MovieLanguageId that)) return false;
        return Objects.equals(movieId, that.movieId) && Objects.equals(languageId, that.languageId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(movieId, languageId);
    }
}
