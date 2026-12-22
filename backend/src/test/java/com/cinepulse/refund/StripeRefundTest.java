package com.cinepulse.refund;

import com.cinepulse.booking.Booking;
import com.cinepulse.booking.BookingRepository;
import com.cinepulse.common.AuditService;
import com.cinepulse.common.PaymentMode;
import com.cinepulse.common.StripeRefundPort;
import com.cinepulse.common.StripeRefundPort.StripeRefundResult;
import com.cinepulse.payment.Payment;
import com.cinepulse.payment.PaymentMethod;
import com.cinepulse.payment.PaymentProviderCode;
import com.cinepulse.payment.PaymentRepository;
import com.cinepulse.payment.PaymentStatus;
import com.cinepulse.refund.RefundDtos.AdminRefundDto;
import com.cinepulse.refund.RefundDtos.CancellationRefundResult;
import com.cinepulse.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StripeRefundTest {

    private RefundRepository refundRepository;
    private PaymentRepository paymentRepository;
    private BookingRepository bookingRepository;
    private StripeRefundPort stripeRefundPort;
    private JdbcTemplate jdbcTemplate;
    private RefundService refundService;
    private final Instant now = Instant.parse("2026-12-23T10:00:00Z");

    @BeforeEach
    void setUp() {
        refundRepository = mock(RefundRepository.class);
        paymentRepository = mock(PaymentRepository.class);
        bookingRepository = mock(BookingRepository.class);
        stripeRefundPort = mock(StripeRefundPort.class);
        jdbcTemplate = mock(JdbcTemplate.class);
        PlatformTransactionManager tx = mock(PlatformTransactionManager.class);
        when(tx.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(bookingRepository.selectDbNow()).thenReturn(now);

        refundService = new RefundService(
                refundRepository,
                paymentRepository,
                bookingRepository,
                new MockRefundProvider(),
                mock(AuditService.class),
                jdbcTemplate,
                tx,
                stripeRefundPort
        );
    }

    @Test
    void executesRealStripeRefundForCancellationAndHandlesFailureAndRetry() {
        User user = mock(User.class);
        when(user.getId()).thenReturn(5L);
        when(user.getEmail()).thenReturn("aarav@cinepulse.local");
        Booking booking = mock(Booking.class);
        when(booking.getId()).thenReturn(10L);
        when(booking.getBookingReference()).thenReturn("CP-REF-1");
        when(booking.getUser()).thenReturn(user);

        Payment payment = new Payment(
                booking, UUID.randomUUID(), PaymentMode.STRIPE, PaymentProviderCode.STRIPE,
                new BigDecimal("220.00"), PaymentMethod.CARD, "STR-TXN-1", now
        );
        payment.attachExternalOrder("pi_refund_1", null);
        payment.markOutcome(PaymentStatus.SUCCESS, now);
        ReflectionTestUtils.setField(payment, "id", 77L);

        when(refundRepository.existsByPaymentIdAndRefundStatusIn(eq(77L), any())).thenReturn(false);
        when(refundRepository.saveAndFlush(any(Refund.class))).thenAnswer(inv -> {
            Refund r = inv.getArgument(0);
            if (r.getId() == null) {
                ReflectionTestUtils.setField(r, "id", 900L);
            }
            return r;
        });

        // 1. Failure recorded as FAILED
        when(stripeRefundPort.createStripeRefund(eq("pi_refund_1"), eq(22000L), anyString(), anyString()))
                .thenReturn(new StripeRefundResult(null, "failed", 22000L, "inr", "temporary_error"));

        CancellationRefundResult failedRes = refundService.executeFullRefundForCancellation(
                booking, payment, user, "User cancelled", now
        );
        assertThat(failedRes.refundMode()).isEqualTo(PaymentMode.STRIPE);
        assertThat(failedRes.refundStatus()).isEqualTo("FAILED");
        assertThat(failedRes.refundRef()).startsWith("STR-REF-");

        // 2. Admin retry succeeds -> PROCESSED
        Refund failedRefund = new Refund(payment, booking, PaymentMode.STRIPE, new BigDecimal("220.00"), "User cancelled", failedRes.refundRef(), user, now);
        ReflectionTestUtils.setField(failedRefund, "id", 900L);
        failedRefund.markFailed();

        when(jdbcTemplate.queryForList(anyString(), eq(Long.class), eq(900L))).thenReturn(List.of(77L));
        when(paymentRepository.findByIdForUpdate(77L)).thenReturn(Optional.of(payment));
        when(refundRepository.findByIdForUpdate(900L)).thenReturn(Optional.of(failedRefund));
        when(stripeRefundPort.createStripeRefund(eq("pi_refund_1"), eq(22000L), anyString(), anyString()))
                .thenReturn(new StripeRefundResult("re_123", "succeeded", 22000L, "inr", null));

        AdminRefundDto retried = refundService.retryRefund(1L, 900L);
        assertThat(retried.refundStatus()).isEqualTo(RefundStatus.PROCESSED);
        assertThat(retried.refundMode()).isEqualTo(PaymentMode.STRIPE);
        assertThat(retried.completedAt()).isEqualTo(now);
    }

    @Test
    void refundsLateNeedsRefundStripePaymentAndMarksRefunded() {
        User user = mock(User.class);
        Booking booking = mock(Booking.class);
        when(booking.getUser()).thenReturn(user);
        Payment payment = new Payment(
                booking, UUID.randomUUID(), PaymentMode.STRIPE, PaymentProviderCode.STRIPE,
                new BigDecimal("200.00"), PaymentMethod.CARD, "STR-LATE-1", now
        );
        payment.attachExternalOrder("pi_late_refund", null);
        payment.markOutcome(PaymentStatus.NEEDS_REFUND, now);
        ReflectionTestUtils.setField(payment, "id", 88L);

        when(paymentRepository.findByIdForUpdate(88L)).thenReturn(Optional.of(payment));
        when(refundRepository.existsByPaymentIdAndRefundStatusIn(eq(88L), any())).thenReturn(false);
        when(refundRepository.saveAndFlush(any(Refund.class))).thenAnswer(inv -> {
            Refund r = inv.getArgument(0);
            if (r.getId() == null) ReflectionTestUtils.setField(r, "id", 901L);
            return r;
        });
        when(stripeRefundPort.createStripeRefund(eq("pi_late_refund"), eq(20000L), anyString(), anyString()))
                .thenReturn(new StripeRefundResult("re_late_1", "succeeded", 20000L, "inr", null));

        CancellationRefundResult result = refundService.refundLateStripePayment(88L, "Hold expired");
        assertThat(result).isNotNull();
        assertThat(result.refundStatus()).isEqualTo("PROCESSED");
        assertThat(result.refundMode()).isEqualTo(PaymentMode.STRIPE);
        assertThat(payment.getSettlementState()).isEqualTo("REFUNDED");
        verify(paymentRepository).saveAndFlush(payment);
    }
}
