package com.cinepulse.catalog;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface MovieFormatRepository extends JpaRepository<MovieFormat, MovieFormatId> {

    List<MovieFormat> findByIdMovieId(Long movieId);

    @Query("""
            SELECT mf FROM MovieFormat mf
            JOIN FETCH mf.format f
            WHERE mf.id.movieId IN :movieIds
            ORDER BY f.name ASC, f.id ASC
            """)
    List<MovieFormat> findWithFormatByMovieIds(@Param("movieIds") Collection<Long> movieIds);

    @Modifying
    @Query("DELETE FROM MovieFormat mf WHERE mf.id.movieId = :movieId")
    void deleteByMovieId(@Param("movieId") Long movieId);
}
