package com.cinepulse.booking;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface BookingStatusHistoryRepository extends JpaRepository<BookingStatusHistory, Long> {

    List<BookingStatusHistory> findAllByBookingIdOrderByChangedAtAscIdAsc(Long bookingId);
}
