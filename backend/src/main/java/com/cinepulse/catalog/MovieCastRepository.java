package com.cinepulse.catalog;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface MovieCastRepository extends JpaRepository<MovieCast, Long> {

    List<MovieCast> findByMovieIdOrderByDisplayOrderAscIdAsc(Long movieId);

    @Query("""
            SELECT mc FROM MovieCast mc
            WHERE mc.movie.id IN :movieIds
            ORDER BY mc.displayOrder ASC, mc.id ASC
            """)
    List<MovieCast> findByMovieIdInOrdered(@Param("movieIds") Collection<Long> movieIds);

    @Modifying
    @Query("DELETE FROM MovieCast mc WHERE mc.movie.id = :movieId")
    void deleteByMovieId(@Param("movieId") Long movieId);
}
