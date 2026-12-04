package com.cinepulse.catalog;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SeatCategoryRepository extends JpaRepository<SeatCategory, Long> {

    List<SeatCategory> findAllByOrderByDisplayOrderAscIdAsc();

    boolean existsByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCaseAndIdNot(String name, Long id);
}
