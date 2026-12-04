package com.cinepulse.catalog;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface MovieGenreRepository extends JpaRepository<MovieGenre, MovieGenreId> {

    @Query("""
            SELECT mg FROM MovieGenre mg
            JOIN FETCH mg.genre g
            WHERE mg.id.movieId IN :movieIds
            ORDER BY g.name ASC, g.id ASC
            """)
    List<MovieGenre> findWithGenreByMovieIds(@Param("movieIds") Collection<Long> movieIds);

    @Modifying
    @Query("DELETE FROM MovieGenre mg WHERE mg.id.movieId = :movieId")
    void deleteByMovieId(@Param("movieId") Long movieId);
}
