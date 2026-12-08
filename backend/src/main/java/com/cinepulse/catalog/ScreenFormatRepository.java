package com.cinepulse.catalog;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface ScreenFormatRepository extends JpaRepository<ScreenFormat, ScreenFormatId> {

    List<ScreenFormat> findByIdScreenId(Long screenId);

    @Query("""
            SELECT sf FROM ScreenFormat sf
            JOIN FETCH sf.format f
            WHERE sf.id.screenId IN :screenIds
            ORDER BY f.name ASC, f.id ASC
            """)
    List<ScreenFormat> findWithFormatByScreenIds(@Param("screenIds") Collection<Long> screenIds);

    @Modifying
    @Query("DELETE FROM ScreenFormat sf WHERE sf.id.screenId = :screenId AND sf.id.formatId IN :formatIds")
    void deleteByScreenIdAndFormatIdIn(@Param("screenId") Long screenId, @Param("formatIds") Collection<Long> formatIds);

    @Modifying
    @Query("DELETE FROM ScreenFormat sf WHERE sf.id.screenId = :screenId")
    void deleteByScreenId(@Param("screenId") Long screenId);
}
