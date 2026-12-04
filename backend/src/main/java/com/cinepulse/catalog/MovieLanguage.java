package com.cinepulse.catalog;

import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "movie_languages")
public class MovieLanguage {

    @EmbeddedId
    private MovieLanguageId id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "movie_id", nullable = false, insertable = false, updatable = false)
    private Movie movie;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "language_id", nullable = false, insertable = false, updatable = false)
    private Language language;

    protected MovieLanguage() {
    }

    public MovieLanguage(Movie movie, Language language) {
        this.id = new MovieLanguageId(movie.getId(), language.getId());
        this.movie = movie;
        this.language = language;
    }

    public MovieLanguageId getId() {
        return id;
    }

    public Movie getMovie() {
        return movie;
    }

    public Language getLanguage() {
        return language;
    }
}
