package com.cinepulse.booking;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BookingRepository extends JpaRepository<Booking, Long> {

    @Query(value = "SELECT NOW()", nativeQuery = true)
    Instant selectDbNow();

    @Query("""
            SELECT b
            FROM Booking b
            JOIN FETCH b.user u
            JOIN FETCH b.show sh
            WHERE b.idempotencyKey = :idempotencyKey
            """)
    Optional<Booking> findByIdempotencyKeyWithRelations(@Param("idempotencyKey") UUID idempotencyKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT b
            FROM Booking b
            JOIN FETCH b.user u
            JOIN FETCH b.show sh
            WHERE b.id = :id
            """)
    Optional<Booking> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT b
            FROM Booking b
            JOIN FETCH b.user u
            WHERE b.id IN :ids
            ORDER BY b.id ASC
            """)
    List<Booking> findAllByIdInOrderByIdAscForUpdate(@Param("ids") Collection<Long> ids);

    @Query("""
            SELECT DISTINCT b.id
            FROM BookingSeat bs
            JOIN Booking b ON b.id = bs.id.bookingId
            WHERE bs.showId = :showId
              AND bs.id.seatId IN :seatIds
              AND b.status = com.cinepulse.booking.BookingStatus.HOLD
              AND b.holdExpiresAt <= :dbNow
            ORDER BY b.id ASC
            """)
    List<Long> findCandidateExpiredHoldBookingIds(
            @Param("showId") Long showId,
            @Param("seatIds") Collection<Long> seatIds,
            @Param("dbNow") Instant dbNow
    );
}
