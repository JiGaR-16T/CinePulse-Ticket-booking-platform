package com.cinepulse.catalog;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface FormatRepository extends JpaRepository<Format, Long> {

    Optional<Format> findByCodeIgnoreCase(String code);

    List<Format> findAllByOrderByNameAscIdAsc();

    boolean existsByCodeIgnoreCase(String code);

    boolean existsByCodeIgnoreCaseAndIdNot(String code, Long id);

    boolean existsByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCaseAndIdNot(String name, Long id);

    List<Format> findByIdIn(Collection<Long> ids);
}
