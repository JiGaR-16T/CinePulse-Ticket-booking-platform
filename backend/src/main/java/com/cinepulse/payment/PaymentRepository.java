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

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT p
            FROM Payment p
            WHERE p.externalPaymentId = :externalPaymentId
            """)
    Optional<Payment> findByExternalPaymentIdForUpdate(@Param("externalPaymentId") String externalPaymentId);

    @Query("""
            SELECT p
            FROM Payment p
            JOIN FETCH p.booking b
            JOIN FETCH b.user u
            WHERE p.externalPaymentId = :externalPaymentId
            """)
    Optional<Payment> findByExternalPaymentIdWithBooking(@Param("externalPaymentId") String externalPaymentId);

    @Query("""
            SELECT p
            FROM Payment p
            WHERE p.booking.id = :bookingId
              AND p.providerCode = com.cinepulse.payment.PaymentProviderCode.STRIPE
              AND p.paymentStatus = com.cinepulse.payment.PaymentStatus.PENDING
            ORDER BY p.createdAt DESC, p.id DESC
            """)
    java.util.List<Payment> findPendingStripeByBookingIdOrderByCreatedAtDesc(@Param("bookingId") Long bookingId);

    @Query("""
            SELECT p
            FROM Payment p
            WHERE p.booking.id = :bookingId
              AND p.providerCode = com.cinepulse.payment.PaymentProviderCode.STRIPE
              AND p.paymentStatus IN (
                  com.cinepulse.payment.PaymentStatus.PENDING,
                  com.cinepulse.payment.PaymentStatus.CANCELLED
              )
              AND p.externalPaymentId IS NOT NULL
            ORDER BY p.createdAt DESC, p.id DESC
            """)
    java.util.List<Payment> findStripeWithIntentByBookingId(@Param("bookingId") Long bookingId);

    long countByBookingIdAndProviderCode(Long bookingId, PaymentProviderCode providerCode);
}
