package com.cinepulse.payment.stripe;

import com.cinepulse.booking.Booking;
import com.cinepulse.booking.BookingRepository;
import com.cinepulse.booking.BookingSeat;
import com.cinepulse.booking.BookingSeatId;
import com.cinepulse.booking.BookingSeatRepository;
import com.cinepulse.booking.BookingStatus;
import com.cinepulse.booking.BookingStatusHistoryRepository;
import com.cinepulse.booking.RedisSeatLockService;
import com.cinepulse.common.AuditService;
import com.cinepulse.common.ForbiddenException;
import com.cinepulse.common.IdempotencyKeyValidator;
import com.cinepulse.common.PaymentMode;
import com.cinepulse.common.StripePaymentEvents.LateStripePaymentRefundEvent;
import com.cinepulse.common.TicketDeliveryMode;
import com.cinepulse.config.AppProperties;
import com.cinepulse.coupon.CouponRepository;
import com.cinepulse.coupon.CouponService;
import com.cinepulse.notification.BookingNotificationOutbox;
import com.cinepulse.payment.Payment;
import com.cinepulse.payment.PaymentMethod;
import com.cinepulse.payment.PaymentProviderCode;
import com.cinepulse.payment.PaymentRepository;
import com.cinepulse.payment.PaymentSettlementSteps;
import com.cinepulse.payment.PaymentStatus;
import com.cinepulse.payment.stripe.StripeGatewayClient.CreateIntentCommand;
import com.cinepulse.payment.stripe.StripeGatewayClient.StripeCheckoutSessionSnapshot;
import com.cinepulse.payment.stripe.StripeGatewayClient.StripeIntentSnapshot;
import com.cinepulse.payment.stripe.StripeGatewayClient.VerifiedWebhookEvent;
import com.cinepulse.payment.stripe.StripePaymentDtos.CreateStripeCheckoutSessionRequest;
import com.cinepulse.payment.stripe.StripePaymentDtos.CreateStripeCheckoutSessionResponse;
import com.cinepulse.payment.stripe.StripePaymentDtos.CreateStripeIntentRequest;
import com.cinepulse.payment.stripe.StripePaymentDtos.CreateStripeIntentResponse;
import com.cinepulse.payment.stripe.StripePaymentDtos.StripeWebhookAckResponse;
import com.cinepulse.pricing.PricingService;
import com.cinepulse.catalog.Seat;
import com.cinepulse.show.Show;
import com.cinepulse.show.ShowSeat;
import com.cinepulse.show.ShowSeatRepository;
import com.cinepulse.show.ShowSeatStatus;
import com.cinepulse.ticket.QrTokenService;
import com.cinepulse.ticket.Ticket;
import com.cinepulse.ticket.TicketRepository;
import com.cinepulse.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StripePaymentServiceTest {

    private StripeGatewayClient stripeGatewayClient;
    private PaymentRepository paymentRepository;
    private BookingRepository bookingRepository;
    private BookingSeatRepository bookingSeatRepository;
    private BookingStatusHistoryRepository bookingStatusHistoryRepository;
    private ShowSeatRepository showSeatRepository;
    private CouponRepository couponRepository;
    private CouponService couponService;
    private PricingService pricingService;
    private QrTokenService qrTokenService;
    private TicketRepository ticketRepository;
    private PaymentSettlementSteps settlementSteps;
    private ApplicationEventPublisher eventPublisher;
    private RedisSeatLockService redisSeatLockService;
    private AuditService auditService;
    private JdbcTemplate jdbcTemplate;
    private StripePaymentService service;

    private final Instant now = Instant.parse("2026-12-23T10:00:00Z");

    @BeforeEach
    void setUp() {
        stripeGatewayClient = mock(StripeGatewayClient.class);
        paymentRepository = mock(PaymentRepository.class);
        bookingRepository = mock(BookingRepository.class);
        bookingSeatRepository = mock(BookingSeatRepository.class);
        bookingStatusHistoryRepository = mock(BookingStatusHistoryRepository.class);
        showSeatRepository = mock(ShowSeatRepository.class);
        couponRepository = mock(CouponRepository.class);
        couponService = mock(CouponService.class);
        pricingService = new PricingService();
        qrTokenService = mock(QrTokenService.class);
        ticketRepository = mock(TicketRepository.class);
        settlementSteps = mock(PaymentSettlementSteps.class);
        eventPublisher = mock(ApplicationEventPublisher.class);
        redisSeatLockService = mock(RedisSeatLockService.class);
        auditService = mock(AuditService.class);
        jdbcTemplate = mock(JdbcTemplate.class);

        PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());

        AppProperties props = new AppProperties(
                new AppProperties.Booking(10, 10, 2, new BigDecimal("0.10"), new BigDecimal("150.00"), 7),
                new AppProperties.Payment("STRIPE", new AppProperties.Stripe(
                        "sk_test_dummy_123",
                        "pk_test_dummy_123",
                        "whsec_dummy_123"
                )),
                new AppProperties.Whatsapp("MOCK", false, false, "", "", "", "", "", false, "tpl", 5000, 20000, 120),
                new AppProperties.Security(
                        "test-jwt-secret-minimum-32-bytes-long-ok",
                        "test-refresh-pepper-min-32-bytes-long-ok",
                        Map.of(1, "test-ticket-hmac-key-min-32-bytes-long-ok"),
                        1,
                        List.of("http://localhost:5173"),
                        List.of("https://localhost"),
                        true, 15, 7, 60, 10, 5
                )
        );

        service = new StripePaymentService(
                stripeGatewayClient,
                paymentRepository,
                bookingRepository,
                bookingSeatRepository,
                bookingStatusHistoryRepository,
                showSeatRepository,
                couponRepository,
                couponService,
                pricingService,
                qrTokenService,
                ticketRepository,
                settlementSteps,
                eventPublisher,
                redisSeatLockService,
                new IdempotencyKeyValidator(),
                auditService,
                props,
                jdbcTemplate,
                txManager
        );

        when(bookingRepository.selectDbNow()).thenReturn(now);
    }

    @Test
    void rejectsBadWebhookSignatureAndAudits() {
        byte[] payload = "{\"id\":\"evt_bad\"}".getBytes(StandardCharsets.UTF_8);
        when(stripeGatewayClient.verifyWebhookEvent(payload, "t=1,v1=bad"))
                .thenThrow(new ForbiddenException("INVALID_STRIPE_SIGNATURE", "Invalid Stripe webhook signature"));

        assertThatThrownBy(() -> service.handleWebhook(payload, "t=1,v1=bad"))
                .isInstanceOf(ForbiddenException.class)
                .hasMessageContaining("Invalid Stripe webhook signature");

        verify(auditService).record(eq(null), eq("INVALID_STRIPE_SIGNATURE"), eq("PAYMENT"), eq(null), any());
        verify(stripeGatewayClient, never()).retrievePaymentIntent(anyString());
    }

    @Test
    void deduplicatesAlreadyProcessedStripeWebhookEvent() {
        Booking booking = buildBooking(10L, 5L, BookingStatus.HOLD, now.plusSeconds(300), new BigDecimal("220.00"));
        Payment payment = buildPayment(77L, booking, "pi_dup_1", new BigDecimal("220.00"));

        byte[] payload = "{\"id\":\"evt_dup_1\"}".getBytes(StandardCharsets.UTF_8);
        when(stripeGatewayClient.verifyWebhookEvent(payload, "sig_ok"))
                .thenReturn(new VerifiedWebhookEvent("evt_dup_1", "payment_intent.succeeded", "pi_dup_1"));
        when(stripeGatewayClient.retrievePaymentIntent("pi_dup_1"))
                .thenReturn(new StripeIntentSnapshot("pi_dup_1", "cs", "succeeded", 22000L, "inr", null));
        when(paymentRepository.findByExternalPaymentIdWithBooking("pi_dup_1"))
                .thenReturn(Optional.of(payment));
        when(jdbcTemplate.update(anyString(), eq("evt_dup_1"), eq("payment_intent.succeeded"), eq("pi_dup_1"), eq("RECEIVED")))
                .thenReturn(0);

        StripeWebhookAckResponse ack = service.handleWebhook(payload, "sig_ok");
        assertThat(ack.received()).isTrue();
        assertThat(ack.duplicate()).isTrue();
        assertThat(ack.outcome()).isEqualTo("DUPLICATE_EVENT");
        verify(settlementSteps, never()).markPaymentSucceeded(any(), any());
    }

    @Test
    void confirmsBookingAtomicallyOnValidSucceededWebhook() {
        Booking booking = buildBooking(10L, 5L, BookingStatus.HOLD, now.plusSeconds(300), new BigDecimal("220.00"));
        Payment payment = buildPayment(77L, booking, "pi_ok_1", new BigDecimal("220.00"));
        BookingSeat bs = buildBookingSeat(booking, 1L);
        ShowSeat ss = buildShowSeat(100L, 1L, ShowSeatStatus.HOLD, 5L);

        byte[] payload = "{\"id\":\"evt_ok_1\"}".getBytes(StandardCharsets.UTF_8);
        when(stripeGatewayClient.verifyWebhookEvent(payload, "sig_ok"))
                .thenReturn(new VerifiedWebhookEvent("evt_ok_1", "payment_intent.succeeded", "pi_ok_1"));
        when(stripeGatewayClient.retrievePaymentIntent("pi_ok_1"))
                .thenReturn(new StripeIntentSnapshot("pi_ok_1", "cs", "succeeded", 22000L, "inr", null));
        when(paymentRepository.findByExternalPaymentIdWithBooking("pi_ok_1")).thenReturn(Optional.of(payment));
        when(jdbcTemplate.update(anyString(), any(), any(), any(), any())).thenReturn(1);
        when(bookingRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(booking));
        when(bookingSeatRepository.findAllByBookingIdOrderBySeatIdAsc(10L)).thenReturn(List.of(bs));
        when(showSeatRepository.findLockedForUpdateWithSeatAndCategory(anyLong(), eq(List.of(1L)))).thenReturn(List.of(ss));
        when(paymentRepository.findByExternalPaymentIdForUpdate("pi_ok_1")).thenReturn(Optional.of(payment));
        when(paymentRepository.findSuccessByBookingIdForUpdate(10L)).thenReturn(Optional.empty());
        when(settlementSteps.markPaymentSucceeded(payment, now)).thenReturn(payment);
        when(settlementSteps.confirmBooking(booking, now)).thenReturn(booking);
        when(qrTokenService.generate(10L)).thenReturn(new QrTokenService.GeneratedTicketToken("TKT-1", "nonce", 1, "payload", "hash"));
        when(settlementSteps.insertActiveTicket(any(Ticket.class))).thenAnswer(inv -> inv.getArgument(0));
        when(settlementSteps.writeConfirmationHistoryAndOutbox(booking, now))
                .thenReturn(mock(BookingNotificationOutbox.OutboxResult.class));

        StripeWebhookAckResponse ack = service.handleWebhook(payload, "sig_ok");
        assertThat(ack.received()).isTrue();
        assertThat(ack.duplicate()).isFalse();
        assertThat(ack.outcome()).isEqualTo("CONFIRMED");

        verify(settlementSteps).markPaymentSucceeded(payment, now);
        verify(settlementSteps).confirmBooking(booking, now);
        verify(settlementSteps).bookShowSeats(List.of(100L));
        verify(settlementSteps).insertActiveTicket(any(Ticket.class));
        verify(eventPublisher, never()).publishEvent(any(LateStripePaymentRefundEvent.class));
    }

    @Test
    void handlesPaymentFailedWebhookAndKeepsHoldForRetry() {
        Booking booking = buildBooking(10L, 5L, BookingStatus.HOLD, now.plusSeconds(300), new BigDecimal("220.00"));
        Payment payment = buildPayment(77L, booking, "pi_fail_1", new BigDecimal("220.00"));

        byte[] payload = "{\"id\":\"evt_fail_1\"}".getBytes(StandardCharsets.UTF_8);
        when(stripeGatewayClient.verifyWebhookEvent(payload, "sig_ok"))
                .thenReturn(new VerifiedWebhookEvent("evt_fail_1", "payment_intent.payment_failed", "pi_fail_1"));
        when(stripeGatewayClient.retrievePaymentIntent("pi_fail_1"))
                .thenReturn(new StripeIntentSnapshot("pi_fail_1", "cs", "requires_payment_method", 22000L, "inr", "Your card was declined."));
        when(paymentRepository.findByExternalPaymentIdWithBooking("pi_fail_1")).thenReturn(Optional.of(payment));
        when(jdbcTemplate.update(anyString(), any(), any(), any(), any())).thenReturn(1);
        when(bookingRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(booking));
        when(paymentRepository.findByExternalPaymentIdForUpdate("pi_fail_1")).thenReturn(Optional.of(payment));
        when(paymentRepository.saveAndFlush(payment)).thenReturn(payment);

        StripeWebhookAckResponse ack = service.handleWebhook(payload, "sig_ok");
        assertThat(ack.outcome()).isEqualTo("FAILED");
        assertThat(payment.getPaymentStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(payment.getPaidAt()).isNull();
        assertThat(booking.getStatus()).isEqualTo(BookingStatus.HOLD);
        verify(settlementSteps, never()).confirmBooking(any(), any());
    }

    @Test
    void handlesPaymentCanceledWebhookAndKeepsHoldForRetry() {
        Booking booking = buildBooking(10L, 5L, BookingStatus.HOLD, now.plusSeconds(300), new BigDecimal("220.00"));
        Payment payment = buildPayment(77L, booking, "pi_cancel_1", new BigDecimal("220.00"));

        byte[] payload = "{\"id\":\"evt_cancel_1\"}".getBytes(StandardCharsets.UTF_8);
        when(stripeGatewayClient.verifyWebhookEvent(payload, "sig_ok"))
                .thenReturn(new VerifiedWebhookEvent("evt_cancel_1", "payment_intent.canceled", "pi_cancel_1"));
        when(stripeGatewayClient.retrievePaymentIntent("pi_cancel_1"))
                .thenReturn(new StripeIntentSnapshot("pi_cancel_1", "cs", "canceled", 22000L, "inr", null));
        when(paymentRepository.findByExternalPaymentIdWithBooking("pi_cancel_1")).thenReturn(Optional.of(payment));
        when(jdbcTemplate.update(anyString(), any(), any(), any(), any())).thenReturn(1);
        when(bookingRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(booking));
        when(paymentRepository.findByExternalPaymentIdForUpdate("pi_cancel_1")).thenReturn(Optional.of(payment));
        when(paymentRepository.saveAndFlush(payment)).thenReturn(payment);

        StripeWebhookAckResponse ack = service.handleWebhook(payload, "sig_ok");
        assertThat(ack.outcome()).isEqualTo("CANCELLED");
        assertThat(payment.getPaymentStatus()).isEqualTo(PaymentStatus.CANCELLED);
        assertThat(payment.getPaidAt()).isNull();
        assertThat(booking.getStatus()).isEqualTo(BookingStatus.HOLD);
        verify(settlementSteps, never()).confirmBooking(any(), any());
    }

    @Test
    void marksLatePaymentAfterHoldExpiryAsNeedsRefundAndTriggersAutomaticRefund() {
        Booking booking = buildBooking(10L, 5L, BookingStatus.EXPIRED, now.minusSeconds(60), new BigDecimal("220.00"));
        Payment payment = buildPayment(77L, booking, "pi_late_1", new BigDecimal("220.00"));

        byte[] payload = "{\"id\":\"evt_late_1\"}".getBytes(StandardCharsets.UTF_8);
        when(stripeGatewayClient.verifyWebhookEvent(payload, "sig_ok"))
                .thenReturn(new VerifiedWebhookEvent("evt_late_1", "payment_intent.succeeded", "pi_late_1"));
        when(stripeGatewayClient.retrievePaymentIntent("pi_late_1"))
                .thenReturn(new StripeIntentSnapshot("pi_late_1", "cs", "succeeded", 22000L, "inr", null));
        when(paymentRepository.findByExternalPaymentIdWithBooking("pi_late_1")).thenReturn(Optional.of(payment));
        when(jdbcTemplate.update(anyString(), any(), any(), any(), any())).thenReturn(1);
        when(bookingRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(booking));
        when(bookingSeatRepository.findAllByBookingIdOrderBySeatIdAsc(10L)).thenReturn(List.of());
        when(paymentRepository.findByExternalPaymentIdForUpdate("pi_late_1")).thenReturn(Optional.of(payment));
        when(paymentRepository.findSuccessByBookingIdForUpdate(10L)).thenReturn(Optional.empty());
        when(paymentRepository.saveAndFlush(payment)).thenReturn(payment);

        StripeWebhookAckResponse ack = service.handleWebhook(payload, "sig_ok");
        assertThat(ack.outcome()).isEqualTo("NEEDS_REFUND");
        assertThat(payment.getPaymentStatus()).isEqualTo(PaymentStatus.NEEDS_REFUND);
        assertThat(payment.getPaidAt()).isEqualTo(now);
        verify(settlementSteps, never()).confirmBooking(any(), any());
        ArgumentCaptor<LateStripePaymentRefundEvent> eventCaptor = ArgumentCaptor.forClass(LateStripePaymentRefundEvent.class);
        verify(eventPublisher).publishEvent(eventCaptor.capture());
        assertThat(eventCaptor.getValue().paymentId()).isEqualTo(77L);
    }

    @Test
    void createIntentComputesPaiseOnServerAndChecksOwnership() {
        Booking booking = buildBooking(10L, 5L, BookingStatus.HOLD, now.plusSeconds(300), new BigDecimal("220.00"));
        BookingSeat bs = buildBookingSeat(booking, 1L);
        ShowSeat ss = buildShowSeat(100L, 1L, ShowSeatStatus.HOLD, 5L);
        String idemKey = UUID.randomUUID().toString();

        when(paymentRepository.findByIdempotencyKeyWithBooking(any())).thenReturn(Optional.empty());
        when(bookingRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(booking));
        when(bookingSeatRepository.findAllByBookingIdOrderBySeatIdAsc(10L)).thenReturn(List.of(bs));
        when(showSeatRepository.findLockedForUpdateWithSeatAndCategory(anyLong(), eq(List.of(1L)))).thenReturn(List.of(ss));
        when(paymentRepository.findPendingStripeByBookingIdOrderByCreatedAtDesc(10L)).thenReturn(List.of());
        when(paymentRepository.countByBookingIdAndProviderCode(10L, PaymentProviderCode.STRIPE)).thenReturn(0L);
        when(stripeGatewayClient.createPaymentIntent(any())).thenReturn(
                new StripeIntentSnapshot("pi_new_1", "pi_new_1_secret_abc", "requires_payment_method", 22000L, "inr", null)
        );
        when(settlementSteps.insertPendingPayment(any(Payment.class))).thenAnswer(inv -> {
            Payment p = inv.getArgument(0);
            ReflectionTestUtils.setField(p, "id", 88L);
            return p;
        });

        CreateStripeIntentResponse res = service.createIntent(5L, idemKey, new CreateStripeIntentRequest(10L, null, null));
        assertThat(res.paymentIntentId()).isEqualTo("pi_new_1");
        assertThat(res.amountPaise()).isEqualTo(22000L);
        assertThat(res.currency()).isEqualTo("inr");
        assertThat(res.paymentMode()).isEqualTo(PaymentMode.STRIPE);
        assertThat(res.providerCode()).isEqualTo(PaymentProviderCode.STRIPE);

        ArgumentCaptor<CreateIntentCommand> captor = ArgumentCaptor.forClass(CreateIntentCommand.class);
        verify(stripeGatewayClient).createPaymentIntent(captor.capture());
        assertThat(captor.getValue().amountPaise()).isEqualTo(22000L);
        assertThat(captor.getValue().currency()).isEqualTo("inr");
        assertThat(captor.getValue().idempotencyKey()).isEqualTo(idemKey);

        // Wrong owner rejected
        assertThatThrownBy(() -> service.createIntent(999L, UUID.randomUUID().toString(), new CreateStripeIntentRequest(10L, null, null)))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void confirmsBookingOnCheckoutSessionCompletedWhenPaidAndMetadataMatches() {
        Booking booking = buildBooking(10L, 5L, BookingStatus.HOLD, now.plusSeconds(300), new BigDecimal("220.00"));
        Payment payment = buildPayment(77L, booking, "pi_chk_1", new BigDecimal("220.00"));
        BookingSeat bs = buildBookingSeat(booking, 1L);
        ShowSeat ss = buildShowSeat(100L, 1L, ShowSeatStatus.HOLD, 5L);

        byte[] payload = "{\"id\":\"evt_cs_ok\"}".getBytes(StandardCharsets.UTF_8);
        when(stripeGatewayClient.verifyWebhookEvent(payload, "sig_ok"))
                .thenReturn(new VerifiedWebhookEvent("evt_cs_ok", "checkout.session.completed", "pi_chk_1", "cs_test_ok", "paid"));
        when(stripeGatewayClient.retrieveCheckoutSession("cs_test_ok"))
                .thenReturn(new StripeCheckoutSessionSnapshot(
                        "cs_test_ok", "https://checkout.stripe.com/c/pay/cs_test_ok", "complete", "paid",
                        "pi_chk_1", 22000L, "inr", Map.of("booking_id", "10", "payment_id", "77")
                ));
        when(jdbcTemplate.update(anyString(), any(), any(), any(), any())).thenReturn(1);
        when(paymentRepository.findByIdForUpdate(77L)).thenReturn(Optional.of(payment));
        when(bookingRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(booking));
        when(bookingSeatRepository.findAllByBookingIdOrderBySeatIdAsc(10L)).thenReturn(List.of(bs));
        when(showSeatRepository.findLockedForUpdateWithSeatAndCategory(anyLong(), eq(List.of(1L)))).thenReturn(List.of(ss));
        when(paymentRepository.findSuccessByBookingIdForUpdate(10L)).thenReturn(Optional.empty());
        when(settlementSteps.markPaymentSucceeded(payment, now)).thenReturn(payment);
        when(settlementSteps.confirmBooking(booking, now)).thenReturn(booking);
        when(qrTokenService.generate(10L)).thenReturn(new QrTokenService.GeneratedTicketToken("TKT-CS-1", "nonce", 1, "payload", "hash"));
        when(settlementSteps.insertActiveTicket(any(Ticket.class))).thenAnswer(inv -> inv.getArgument(0));
        when(settlementSteps.writeConfirmationHistoryAndOutbox(booking, now))
                .thenReturn(mock(BookingNotificationOutbox.OutboxResult.class));

        StripeWebhookAckResponse ack = service.handleWebhook(payload, "sig_ok");
        assertThat(ack.outcome()).isEqualTo("CONFIRMED");
        assertThat(ack.duplicate()).isFalse();
        verify(settlementSteps).confirmBooking(booking, now);
        verify(paymentRepository, never()).saveAndFlush(any(Payment.class));
    }

    @Test
    void createCheckoutSessionInsertsPendingPaymentOnceWithoutPendingToPendingUpdate() {
        Booking booking = buildBooking(10L, 5L, BookingStatus.HOLD, now.plusSeconds(300), new BigDecimal("220.00"));
        BookingSeat bs = buildBookingSeat(booking, 1L);
        ShowSeat ss = buildShowSeat(100L, 1L, ShowSeatStatus.HOLD, 5L);
        String idemKey = UUID.randomUUID().toString();

        when(paymentRepository.findByIdempotencyKeyWithBooking(any())).thenReturn(Optional.empty());
        when(bookingRepository.findById(10L)).thenReturn(Optional.of(booking));
        when(bookingRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(booking));
        when(bookingSeatRepository.findAllByBookingIdOrderBySeatIdAsc(10L)).thenReturn(List.of(bs));
        when(showSeatRepository.findLockedForUpdateWithSeatAndCategory(anyLong(), eq(List.of(1L)))).thenReturn(List.of(ss));
        when(paymentRepository.findPendingStripeByBookingIdOrderByCreatedAtDesc(10L)).thenReturn(List.of());
        when(paymentRepository.countByBookingIdAndProviderCode(10L, PaymentProviderCode.STRIPE)).thenReturn(0L);
        when(stripeGatewayClient.createCheckoutSession(any())).thenReturn(
                new StripeCheckoutSessionSnapshot(
                        "cs_test_once",
                        "https://checkout.stripe.com/c/pay/cs_test_once",
                        "open",
                        "unpaid",
                        null,
                        22000L,
                        "inr",
                        Map.of("booking_id", "10", "idempotency_key", idemKey)
                )
        );
        when(settlementSteps.insertPendingPayment(any(Payment.class))).thenAnswer(inv -> {
            Payment p = inv.getArgument(0);
            ReflectionTestUtils.setField(p, "id", 91L);
            return p;
        });

        CreateStripeCheckoutSessionResponse res = service.createCheckoutSession(
                5L,
                idemKey,
                new CreateStripeCheckoutSessionRequest(10L, null, TicketDeliveryMode.M_TICKET, "https://cinepulse-ticket-booking-platform.vercel.app")
        );

        assertThat(res.paymentId()).isEqualTo(91L);
        assertThat(res.sessionId()).isEqualTo("cs_test_once");
        assertThat(res.checkoutUrl()).isEqualTo("https://checkout.stripe.com/c/pay/cs_test_once");
        verify(settlementSteps).insertPendingPayment(any(Payment.class));
        verify(paymentRepository, never()).saveAndFlush(any(Payment.class));
    }

    @Test
    void doesNotConfirmCheckoutSessionWhenUnpaidOrDuplicateOrFailedOrExpired() {
        Booking booking = buildBooking(10L, 5L, BookingStatus.HOLD, now.plusSeconds(300), new BigDecimal("220.00"));
        Payment payment = buildPayment(77L, booking, "pi_chk_2", new BigDecimal("220.00"));

        // 1. Unpaid completed event stays awaiting payment
        byte[] pUnpaid = "{\"id\":\"evt_cs_unpaid\"}".getBytes(StandardCharsets.UTF_8);
        when(stripeGatewayClient.verifyWebhookEvent(pUnpaid, "sig_ok"))
                .thenReturn(new VerifiedWebhookEvent("evt_cs_unpaid", "checkout.session.completed", "pi_chk_2", "cs_test_unpaid", "unpaid"));
        when(stripeGatewayClient.retrieveCheckoutSession("cs_test_unpaid"))
                .thenReturn(new StripeCheckoutSessionSnapshot(
                        "cs_test_unpaid", "https://checkout.stripe.com/c/pay/cs_test_unpaid", "open", "unpaid",
                        "pi_chk_2", 22000L, "inr", Map.of("booking_id", "10", "payment_id", "77")
                ));
        when(jdbcTemplate.update(anyString(), eq("evt_cs_unpaid"), any(), any(), any())).thenReturn(1);
        assertThat(service.handleWebhook(pUnpaid, "sig_ok").outcome()).isEqualTo("AWAITING_PAYMENT");
        verify(settlementSteps, never()).confirmBooking(any(), any());

        // 2. Duplicate event ignored
        byte[] pDup = "{\"id\":\"evt_cs_dup\"}".getBytes(StandardCharsets.UTF_8);
        when(stripeGatewayClient.verifyWebhookEvent(pDup, "sig_ok"))
                .thenReturn(new VerifiedWebhookEvent("evt_cs_dup", "checkout.session.completed", "pi_chk_2", "cs_test_unpaid", "paid"));
        when(jdbcTemplate.update(anyString(), eq("evt_cs_dup"), any(), any(), any())).thenReturn(0);
        assertThat(service.handleWebhook(pDup, "sig_ok").duplicate()).isTrue();

        // 3. Async payment failed marks FAILED and retains HOLD
        byte[] pFail = "{\"id\":\"evt_cs_fail\"}".getBytes(StandardCharsets.UTF_8);
        when(stripeGatewayClient.verifyWebhookEvent(pFail, "sig_ok"))
                .thenReturn(new VerifiedWebhookEvent("evt_cs_fail", "checkout.session.async_payment_failed", "pi_chk_2", "cs_test_fail", "unpaid"));
        when(stripeGatewayClient.retrieveCheckoutSession("cs_test_fail"))
                .thenReturn(new StripeCheckoutSessionSnapshot(
                        "cs_test_fail", "https://checkout.stripe.com/c/pay/cs_test_fail", "complete", "unpaid",
                        "pi_chk_2", 22000L, "inr", Map.of("booking_id", "10", "payment_id", "77")
                ));
        when(jdbcTemplate.update(anyString(), eq("evt_cs_fail"), any(), any(), any())).thenReturn(1);
        when(bookingRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(booking));
        when(paymentRepository.findByIdForUpdate(77L)).thenReturn(Optional.of(payment));
        when(paymentRepository.saveAndFlush(payment)).thenReturn(payment);
        assertThat(service.handleWebhook(pFail, "sig_ok").outcome()).isEqualTo("FAILED");
        assertThat(payment.getPaymentStatus()).isEqualTo(PaymentStatus.FAILED);

        // 4. Expired session marks CANCELLED
        Payment pExpEntity = buildPayment(78L, booking, "pi_chk_3", new BigDecimal("220.00"));
        byte[] pExp = "{\"id\":\"evt_cs_exp\"}".getBytes(StandardCharsets.UTF_8);
        when(stripeGatewayClient.verifyWebhookEvent(pExp, "sig_ok"))
                .thenReturn(new VerifiedWebhookEvent("evt_cs_exp", "checkout.session.expired", "pi_chk_3", "cs_test_exp", "unpaid"));
        when(stripeGatewayClient.retrieveCheckoutSession("cs_test_exp"))
                .thenReturn(new StripeCheckoutSessionSnapshot(
                        "cs_test_exp", "https://checkout.stripe.com/c/pay/cs_test_exp", "expired", "unpaid",
                        "pi_chk_3", 22000L, "inr", Map.of("booking_id", "10", "payment_id", "78")
                ));
        when(jdbcTemplate.update(anyString(), eq("evt_cs_exp"), any(), any(), any())).thenReturn(1);
        when(paymentRepository.findByIdForUpdate(78L)).thenReturn(Optional.of(pExpEntity));
        when(paymentRepository.saveAndFlush(pExpEntity)).thenReturn(pExpEntity);
        assertThat(service.handleWebhook(pExp, "sig_ok").outcome()).isEqualTo("CANCELLED");
        assertThat(pExpEntity.getPaymentStatus()).isEqualTo(PaymentStatus.CANCELLED);
    }

    @Test
    void marksLatePaidCheckoutSessionAsNeedsRefund() {
        Booking booking = buildBooking(10L, 5L, BookingStatus.EXPIRED, now.minusSeconds(60), new BigDecimal("220.00"));
        Payment payment = buildPayment(77L, booking, "pi_chk_late", new BigDecimal("220.00"));

        byte[] payload = "{\"id\":\"evt_cs_late\"}".getBytes(StandardCharsets.UTF_8);
        when(stripeGatewayClient.verifyWebhookEvent(payload, "sig_ok"))
                .thenReturn(new VerifiedWebhookEvent("evt_cs_late", "checkout.session.async_payment_succeeded", "pi_chk_late", "cs_test_late", "paid"));
        when(stripeGatewayClient.retrieveCheckoutSession("cs_test_late"))
                .thenReturn(new StripeCheckoutSessionSnapshot(
                        "cs_test_late", "https://checkout.stripe.com/c/pay/cs_test_late", "complete", "paid",
                        "pi_chk_late", 22000L, "inr", Map.of("booking_id", "10", "payment_id", "77")
                ));
        when(jdbcTemplate.update(anyString(), any(), any(), any(), any())).thenReturn(1);
        when(paymentRepository.findByIdForUpdate(77L)).thenReturn(Optional.of(payment));
        when(bookingRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(booking));
        when(bookingSeatRepository.findAllByBookingIdOrderBySeatIdAsc(10L)).thenReturn(List.of());
        when(paymentRepository.findSuccessByBookingIdForUpdate(10L)).thenReturn(Optional.empty());
        when(paymentRepository.saveAndFlush(payment)).thenReturn(payment);

        assertThat(service.handleWebhook(payload, "sig_ok").outcome()).isEqualTo("NEEDS_REFUND");
        assertThat(payment.getPaymentStatus()).isEqualTo(PaymentStatus.NEEDS_REFUND);
        verify(eventPublisher).publishEvent(any(LateStripePaymentRefundEvent.class));
    }

    private Booking buildBooking(long id, long userId, BookingStatus status, Instant holdExpiresAt, BigDecimal total) {
        User user = mock(User.class);
        when(user.getId()).thenReturn(userId);
        when(user.isWhatsappOptIn()).thenReturn(true);
        when(user.getWhatsappNumber()).thenReturn("+919876543210");

        Show show = mock(Show.class);
        when(show.getId()).thenReturn(50L);

        Booking booking = new Booking(
                "CP-TEST-1",
                user,
                show,
                new BigDecimal("200.00"),
                new BigDecimal("20.00"),
                BigDecimal.ZERO.setScale(2),
                total,
                status,
                UUID.randomUUID(),
                now,
                holdExpiresAt
        );
        ReflectionTestUtils.setField(booking, "id", id);
        return booking;
    }

    private Payment buildPayment(long id, Booking booking, String intentId, BigDecimal amount) {
        Payment p = new Payment(booking, UUID.randomUUID(), PaymentMode.STRIPE, PaymentProviderCode.STRIPE, amount, PaymentMethod.CARD, "STR-REF-1", now);
        p.attachExternalOrder(intentId, null);
        ReflectionTestUtils.setField(p, "id", id);
        return p;
    }

    private BookingSeat buildBookingSeat(Booking booking, long seatId) {
        BookingSeat bs = mock(BookingSeat.class);
        when(bs.getId()).thenReturn(new BookingSeatId(booking.getId(), seatId));
        return bs;
    }

    private ShowSeat buildShowSeat(long showSeatId, long seatId, ShowSeatStatus status, Long heldByUserId) {
        Seat seat = mock(Seat.class);
        when(seat.getId()).thenReturn(seatId);
        ShowSeat ss = mock(ShowSeat.class);
        when(ss.getId()).thenReturn(showSeatId);
        when(ss.getSeat()).thenReturn(seat);
        when(ss.getStatus()).thenReturn(status);
        when(ss.getHeldByUserId()).thenReturn(heldByUserId);
        return ss;
    }
}
