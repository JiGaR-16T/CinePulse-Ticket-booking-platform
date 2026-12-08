package com.cinepulse.catalog;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ScreenRepository extends JpaRepository<Screen, Long> {

    List<Screen> findByTheaterIdOrderByIdAsc(Long theaterId);

    @Query("""
            SELECT s FROM Screen s
            JOIN FETCH s.theater t
            JOIN FETCH t.city c
            WHERE s.id = :id
            """)
    Optional<Screen> findByIdWithTheater(@Param("id") Long id);

    boolean existsByTheaterIdAndNameIgnoreCase(Long theaterId, String name);

    boolean existsByTheaterIdAndNameIgnoreCaseAndIdNot(Long theaterId, String name, Long id);

    @Query(
            value = """
                    SELECT s FROM Screen s
                    JOIN FETCH s.theater t
                    WHERE (:theaterId IS NULL OR t.id = :theaterId)
                    """,
            countQuery = """
                    SELECT COUNT(s) FROM Screen s
                    WHERE (:theaterId IS NULL OR s.theater.id = :theaterId)
                    """
    )
    Page<Screen> searchAdmin(@Param("theaterId") Long theaterId, Pageable pageable);
}
