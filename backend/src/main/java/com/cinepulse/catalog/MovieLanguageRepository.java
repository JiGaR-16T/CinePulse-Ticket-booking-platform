package com.cinepulse.catalog;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface MovieLanguageRepository extends JpaRepository<MovieLanguage, MovieLanguageId> {

    List<MovieLanguage> findByIdMovieId(Long movieId);

    @Query("""
            SELECT ml FROM MovieLanguage ml
            JOIN FETCH ml.language l
            WHERE ml.id.movieId IN :movieIds
            ORDER BY l.name ASC, l.id ASC
            """)
    List<MovieLanguage> findWithLanguageByMovieIds(@Param("movieIds") Collection<Long> movieIds);

    @Modifying
    @Query("DELETE FROM MovieLanguage ml WHERE ml.id.movieId = :movieId")
    void deleteByMovieId(@Param("movieId") Long movieId);
}
