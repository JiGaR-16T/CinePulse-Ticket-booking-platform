package com.cinepulse.catalog;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TheaterRepository extends JpaRepository<Theater, Long> {

    @Query(
            value = """
                    SELECT t FROM Theater t
                    JOIN FETCH t.city c
                    WHERE (:cityId IS NULL OR c.id = :cityId)
                      AND (:pattern IS NULL OR LOWER(t.name) LIKE :pattern ESCAPE '\\' OR LOWER(COALESCE(t.area, '')) LIKE :pattern ESCAPE '\\')
                    """,
            countQuery = """
                    SELECT COUNT(t) FROM Theater t
                    WHERE (:cityId IS NULL OR t.city.id = :cityId)
                      AND (:pattern IS NULL OR LOWER(t.name) LIKE :pattern ESCAPE '\\' OR LOWER(COALESCE(t.area, '')) LIKE :pattern ESCAPE '\\')
                    """
    )
    Page<Theater> searchAdmin(
            @Param("cityId") Long cityId,
            @Param("pattern") String pattern,
            Pageable pageable
    );
}
