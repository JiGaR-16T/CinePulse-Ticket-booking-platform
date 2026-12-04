package com.cinepulse.catalog;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface CityRepository extends JpaRepository<City, Long> {

    List<City> findAllByOrderByNameAscStateAscIdAsc();

    boolean existsByNameIgnoreCaseAndStateIgnoreCase(String name, String state);

    boolean existsByNameIgnoreCaseAndStateIgnoreCaseAndIdNot(String name, String state, Long id);

    @Query("""
            SELECT c FROM City c
            WHERE (:pattern IS NULL OR LOWER(c.name) LIKE :pattern ESCAPE '\\' OR LOWER(c.state) LIKE :pattern ESCAPE '\\')
            """)
    Page<City> search(@Param("pattern") String pattern, Pageable pageable);
}
