package com.cinepulse.booking;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface BookingSeatRepository extends JpaRepository<BookingSeat, BookingSeatId> {

    @Query("SELECT bs FROM BookingSeat bs WHERE bs.id.bookingId = :bookingId ORDER BY bs.id.seatId ASC")
    List<BookingSeat> findAllByBookingIdOrderBySeatIdAsc(@Param("bookingId") Long bookingId);

    @Query("SELECT bs FROM BookingSeat bs WHERE bs.id.bookingId IN :bookingIds ORDER BY bs.id.bookingId ASC, bs.id.seatId ASC")
    List<BookingSeat> findAllByBookingIdsOrderBySeatIdAsc(@Param("bookingIds") Collection<Long> bookingIds);
}
