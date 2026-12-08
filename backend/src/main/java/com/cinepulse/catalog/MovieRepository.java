package com.cinepulse.catalog;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface MovieRepository extends JpaRepository<Movie, Long> {

    Optional<Movie> findByTmdbId(Long tmdbId);

    Optional<Movie> findFirstByTitleIgnoreCase(String title);

    @Query("""
            SELECT m FROM Movie m
            WHERE (:pattern IS NULL OR LOWER(m.title) LIKE :pattern ESCAPE '\\')
            """)
    Page<Movie> searchAdmin(@Param("pattern") String pattern, Pageable pageable);
}
