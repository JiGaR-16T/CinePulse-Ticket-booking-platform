package com.cinepulse.show;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface ShowSeatRepository extends JpaRepository<ShowSeat, Long> {

    @Query("SELECT COUNT(ss) FROM ShowSeat ss WHERE ss.show.id = :showId AND ss.seat.id IN :seatIds")
    long countByShowIdAndSeatIds(@Param("showId") Long showId, @Param("seatIds") Collection<Long> seatIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT ss
            FROM ShowSeat ss
            JOIN FETCH ss.seat s
            JOIN FETCH s.seatCategory sc
            WHERE ss.show.id = :showId
              AND ss.seat.id IN :seatIds
            ORDER BY ss.show.id ASC, ss.seat.id ASC
            """)
    List<ShowSeat> findLockedForUpdateWithSeatAndCategory(
            @Param("showId") Long showId,
            @Param("seatIds") Collection<Long> seatIds
    );

    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query("""
            UPDATE ShowSeat ss
            SET ss.status = com.cinepulse.show.ShowSeatStatus.BOOKED,
                ss.heldByUserId = null,
                ss.holdExpiresAt = null,
                ss.version = ss.version + 1L
            WHERE ss.id IN :showSeatIds
              AND ss.status = com.cinepulse.show.ShowSeatStatus.HOLD
            """)
    int bookHeldShowSeatsByIds(@Param("showSeatIds") Collection<Long> showSeatIds);

    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query("""
            UPDATE ShowSeat ss
            SET ss.status = com.cinepulse.show.ShowSeatStatus.AVAILABLE,
                ss.heldByUserId = null,
                ss.holdExpiresAt = null,
                ss.version = ss.version + 1L
            WHERE ss.id IN :showSeatIds
              AND ss.status = com.cinepulse.show.ShowSeatStatus.HOLD
            """)
    int releaseHeldShowSeatsByIds(@Param("showSeatIds") Collection<Long> showSeatIds);

    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query("""
            UPDATE ShowSeat ss
            SET ss.status = com.cinepulse.show.ShowSeatStatus.AVAILABLE,
                ss.heldByUserId = null,
                ss.holdExpiresAt = null,
                ss.version = ss.version + 1L
            WHERE ss.id IN :showSeatIds
              AND ss.status = com.cinepulse.show.ShowSeatStatus.BOOKED
            """)
    int releaseBookedShowSeatsByIds(@Param("showSeatIds") Collection<Long> showSeatIds);

    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query("""
            UPDATE ShowSeat ss
            SET ss.status = com.cinepulse.show.ShowSeatStatus.HOLD,
                ss.heldByUserId = :userId,
                ss.holdExpiresAt = :holdExpiresAt,
                ss.version = ss.version + 1L
            WHERE ss.show.id = :showId
              AND ss.seat.id IN :seatIds
              AND ss.status = com.cinepulse.show.ShowSeatStatus.AVAILABLE
            """)
    int assignHoldForAvailableSeats(
            @Param("showId") Long showId,
            @Param("seatIds") Collection<Long> seatIds,
            @Param("userId") Long userId,
            @Param("holdExpiresAt") Instant holdExpiresAt
    );
}
