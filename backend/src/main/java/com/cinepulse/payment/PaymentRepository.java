package com.cinepulse.payment;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    @Query("""
            SELECT p
            FROM Payment p
            JOIN FETCH p.booking b
            JOIN FETCH b.user u
            WHERE p.idempotencyKey = :idempotencyKey
            """)
    Optional<Payment> findByIdempotencyKeyWithBooking(@Param("idempotencyKey") UUID idempotencyKey);

    @Query("""
            SELECT p
            FROM Payment p
            JOIN FETCH p.booking b
            JOIN FETCH b.user u
            WHERE p.id = :id
            """)
    Optional<Payment> findByIdWithBookingAndUser(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Payment p WHERE p.id = :id")
    Optional<Payment> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT p
            FROM Payment p
            WHERE p.booking.id = :bookingId
              AND p.paymentStatus = com.cinepulse.payment.PaymentStatus.SUCCESS
            """)
    Optional<Payment> findSuccessByBookingIdForUpdate(@Param("bookingId") Long bookingId);

    Optional<Payment> findTopByBookingIdOrderByCreatedAtDescIdDesc(Long bookingId);
}
