package com.cinepulse.show;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface ShowRepository extends JpaRepository<Show, Long> {

    @Query("""
            SELECT sh FROM Show sh
            JOIN FETCH sh.movie m
            JOIN FETCH sh.screen sc
            JOIN FETCH sc.theater t
            JOIN FETCH sh.language l
            JOIN FETCH sh.format f
            WHERE sh.id = :id
            """)
    Optional<Show> findByIdWithRelations(@Param("id") Long id);
}
