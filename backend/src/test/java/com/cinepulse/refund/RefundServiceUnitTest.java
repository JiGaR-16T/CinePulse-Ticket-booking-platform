package com.cinepulse.refund;

import com.cinepulse.booking.Booking;
import com.cinepulse.booking.BookingRepository;
import com.cinepulse.booking.BookingStatus;
import com.cinepulse.common.AuditService;
import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.ConflictException;
import com.cinepulse.common.PaymentMode;
import com.cinepulse.payment.Payment;
import com.cinepulse.payment.PaymentMethod;
import com.cinepulse.payment.PaymentProviderCode;
import com.cinepulse.payment.PaymentRepository;
import com.cinepulse.payment.PaymentStatus;
import com.cinepulse.refund.RefundDtos.AdminRefundDto;
import com.cinepulse.refund.RefundDtos.CancellationRefundResult;
import com.cinepulse.refund.RefundProvider.RefundExecutionResult;
import com.cinepulse.show.Show;
import com.cinepulse.user.User;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RefundServiceUnitTest {

    @Test
    void mockRefundProviderReturnsProcessedAndRejectsInvalidInputs() {
        MockRefundProvider provider = new MockRefundProvider();

        RefundExecutionResult res = provider.process(new BigDecimal("250.00"), "SIM-REF-ABC123DEF456");
        assertThat(res.status()).isEqualTo(RefundStatus.PROCESSED);

        assertThatThrownBy(() -> provider.process(BigDecimal.ZERO, "SIM-REF-ABC123DEF456"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> provider.process(new BigDecimal("-5.00"), "SIM-REF-ABC123DEF456"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> provider.process(null, "SIM-REF-ABC123DEF456"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> provider.process(new BigDecimal("10.00"), "  "))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void zeroAmountPaymentSkipsRefundCreationAndProviderInvocation() throws Exception {
        RefundRepository refundRepo = mock(RefundRepository.class);
        RefundProvider provider = mock(RefundProvider.class);
        RefundService service = newRefundService(refundRepo, mock(PaymentRepository.class), mock(BookingRepository.class),
                provider, mock(AuditService.class), mock(JdbcTemplate.class));

        Booking booking = booking(10L, 100L, "CP-20261206-ZERO11");
        Payment zeroPayment = payment(20L, booking, new BigDecimal("0.00"), PaymentStatus.SUCCESS);

        CancellationRefundResult result = service.executeFullRefundForCancellation(
                booking, zeroPayment, booking.getUser(), "Test #71", Instant.now());

        assertThat(result.refundId()).isNull();
        assertThat(result.refundRef()).isNull();
        assertThat(result.refundMode()).isEqualTo(PaymentMode.MOCK);
        assertThat(result.refundStatus()).isEqualTo(RefundService.NOT_APPLICABLE_ZERO_AMOUNT);
        assertThat(result.refundAmount()).isEqualByComparingTo("0.00");
        verify(refundRepo, never()).saveAndFlush(any());
        verify(provider, never()).process(any(), anyString());
    }

    @Test
    void nonSuccessPaymentAndDuplicateActiveRefundAreRejected() throws Exception {
        RefundRepository refundRepo = mock(RefundRepository.class);
        RefundService service = newRefundService(refundRepo, mock(PaymentRepository.class), mock(BookingRepository.class),
                new MockRefundProvider(), mock(AuditService.class), mock(JdbcTemplate.class));

        Booking booking = booking(11L, 101L, "CP-20261206-FAIL11");
        Payment failedPayment = payment(21L, booking, new BigDecimal("220.00"), PaymentStatus.FAILED);
        assertThatThrownBy(() -> service.executeFullRefundForCancellation(
                booking, failedPayment, booking.getUser(), "Cancel", Instant.now()))
                .isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("PAYMENT_NOT_SETTLED");

        Payment successPayment = payment(22L, booking, new BigDecimal("220.00"), PaymentStatus.SUCCESS);
        when(refundRepo.existsByPaymentIdAndRefundStatusIn(eq(22L), any())).thenReturn(true);
        assertThatThrownBy(() -> service.executeFullRefundForCancellation(
                booking, successPayment, booking.getUser(), "Cancel", Instant.now()))
                .isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("REFUND_ALREADY_EXISTS");
    }

    @Test
    void refundInitiatedIsPersistedBeforeTransitioningToProcessedAndRetryFollowsGlobalLockOrder() throws Exception {
        RefundRepository refundRepo = mock(RefundRepository.class);
        PaymentRepository paymentRepo = mock(PaymentRepository.class);
        BookingRepository bookingRepo = mock(BookingRepository.class);
        AuditService auditService = mock(AuditService.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        MockRefundProvider provider = new MockRefundProvider();

        RefundService service = newRefundService(refundRepo, paymentRepo, bookingRepo, provider, auditService, jdbc);

        Booking booking = booking(12L, 102L, "CP-20261206-GOOD11");
        Payment successPayment = payment(23L, booking, new BigDecimal("330.00"), PaymentStatus.SUCCESS);
        when(refundRepo.existsByPaymentIdAndRefundStatusIn(eq(23L), any())).thenReturn(false);

        List<RefundStatus> statusesAtFlush = new java.util.ArrayList<>();
        when(refundRepo.saveAndFlush(any(Refund.class))).thenAnswer(inv -> {
            Refund r = inv.getArgument(0);
            statusesAtFlush.add(r.getRefundStatus());
            if (r.getId() == null) {
                setField(r, "id", 55L);
            }
            return r;
        });

        CancellationRefundResult result = service.executeFullRefundForCancellation(
                booking, successPayment, booking.getUser(), "Plan changed", Instant.now());

        assertThat(statusesAtFlush).containsExactly(RefundStatus.INITIATED, RefundStatus.PROCESSED);
        assertThat(result.refundStatus()).isEqualTo("PROCESSED");
        assertThat(result.refundAmount()).isEqualByComparingTo("330.00");
        assertThat(result.refundRef()).startsWith("SIM-REF-");

        // Retry rejects PROCESSED & acquires payments -> refunds in exact global lock order
        Refund failedRefund = new Refund(successPayment, booking, new BigDecimal("330.00"),
                "Retry test", "SIM-REF-RETRY000001", booking.getUser(), Instant.now());
        setField(failedRefund, "id", 77L);
        failedRefund.markFailed();
        when(jdbc.queryForList(anyString(), eq(Long.class), eq(77L))).thenReturn(List.of(23L));
        when(paymentRepo.findByIdForUpdate(23L)).thenReturn(Optional.of(successPayment));
        when(refundRepo.findByIdForUpdate(77L)).thenReturn(Optional.of(failedRefund));
        when(bookingRepo.selectDbNow()).thenReturn(Instant.now());

        AdminRefundDto retried = service.retryRefund(1L, 77L);
        assertThat(retried.refundStatus()).isEqualTo(RefundStatus.PROCESSED);

        InOrder order = inOrder(paymentRepo, refundRepo);
        order.verify(paymentRepo).findByIdForUpdate(23L);
        order.verify(refundRepo).findByIdForUpdate(77L);
    }

    private static RefundService newRefundService(
            RefundRepository refundRepo,
            PaymentRepository paymentRepo,
            BookingRepository bookingRepo,
            RefundProvider provider,
            AuditService auditService,
            JdbcTemplate jdbc
    ) {
        PlatformTransactionManager tx = mock(PlatformTransactionManager.class);
        when(tx.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        return new RefundService(refundRepo, paymentRepo, bookingRepo, provider, auditService, jdbc, tx);
    }

    private static Booking booking(long bookingId, long userId, String ref) throws Exception {
        User user = mock(User.class);
        when(user.getId()).thenReturn(userId);
        when(user.getEmail()).thenReturn("u" + userId + "@cinepulse.local");
        Show show = mock(Show.class);
        Booking b = new Booking(
                ref, user, show,
                new BigDecimal("300.00"), new BigDecimal("30.00"), BigDecimal.ZERO.setScale(2), new BigDecimal("330.00"),
                BookingStatus.CONFIRMED, UUID.randomUUID(), Instant.now(), Instant.now().plusSeconds(600)
        );
        setField(b, "id", bookingId);
        return b;
    }

    private static Payment payment(long paymentId, Booking booking, BigDecimal amount, PaymentStatus status) throws Exception {
        Payment p = new Payment(
                booking, UUID.randomUUID(), PaymentMode.MOCK, PaymentProviderCode.MOCK_GATEWAY,
                amount, PaymentMethod.UPI, "SIM-TXN-" + paymentId, Instant.now()
        );
        setField(p, "id", paymentId);
        p.markOutcome(status, status == PaymentStatus.SUCCESS ? Instant.now() : null);
        return p;
    }

    private static void setField(Object target, String fieldName, Object value) throws Exception {
        Field f = target.getClass().getDeclaredField(fieldName);
        f.setAccessible(true);
        f.set(target, value);
    }
}
