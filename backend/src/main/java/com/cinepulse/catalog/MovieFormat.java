package com.cinepulse.catalog;

import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "movie_formats")
public class MovieFormat {

    @EmbeddedId
    private MovieFormatId id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "movie_id", nullable = false, insertable = false, updatable = false)
    private Movie movie;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "format_id", nullable = false, insertable = false, updatable = false)
    private Format format;

    protected MovieFormat() {
    }

    public MovieFormat(Movie movie, Format format) {
        this.id = new MovieFormatId(movie.getId(), format.getId());
        this.movie = movie;
        this.format = format;
    }

    public MovieFormatId getId() {
        return id;
    }

    public Movie getMovie() {
        return movie;
    }

    public Format getFormat() {
        return format;
    }
}
