package com.cinepulse.catalog;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface SeatRepository extends JpaRepository<Seat, Long> {

    @Query("""
            SELECT s FROM Seat s
            JOIN FETCH s.seatCategory sc
            WHERE s.screen.id = :screenId
            ORDER BY s.seatRow ASC, s.seatCol ASC, s.id ASC
            """)
    List<Seat> findWithCategoryByScreenId(@Param("screenId") Long screenId);

    @Query("""
            SELECT s FROM Seat s
            JOIN FETCH s.seatCategory sc
            WHERE s.screen.id = :screenId AND s.active = TRUE
            ORDER BY s.seatRow ASC, s.seatCol ASC, s.id ASC
            """)
    List<Seat> findActiveWithCategoryByScreenId(@Param("screenId") Long screenId);

    @Query("""
            SELECT COUNT(s) FROM Seat s
            WHERE s.screen.id = :screenId AND s.active = TRUE
            """)
    long countActiveByScreenId(@Param("screenId") Long screenId);

    boolean existsByScreenIdAndSeatRowAndSeatCol(Long screenId, String seatRow, Integer seatCol);

    @Query("""
            SELECT COUNT(s) FROM Seat s
            WHERE s.screen.id = :screenId
              AND s.seatRow = :seatRow
              AND s.seatCol BETWEEN :colFrom AND :colTo
            """)
    long countOverlappingInRow(
            @Param("screenId") Long screenId,
            @Param("seatRow") String seatRow,
            @Param("colFrom") Integer colFrom,
            @Param("colTo") Integer colTo
    );
}
