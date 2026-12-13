package com.cinepulse.payment.youpi;

import com.cinepulse.booking.Booking;
import com.cinepulse.booking.BookingRepository;
import com.cinepulse.booking.BookingSeat;
import com.cinepulse.booking.BookingSeatRepository;
import com.cinepulse.booking.BookingStatus;
import com.cinepulse.booking.BookingStatusHistoryRepository;
import com.cinepulse.booking.RedisSeatLockService;
import com.cinepulse.common.AuditService;
import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.ConflictException;
import com.cinepulse.common.ForbiddenException;
import com.cinepulse.common.IdempotencyKeyValidator;
import com.cinepulse.common.PaymentMode;
import com.cinepulse.common.TicketDeliveryMode;
import com.cinepulse.config.AppProperties;
import com.cinepulse.coupon.CouponRepository;
import com.cinepulse.coupon.CouponService;
import com.cinepulse.notification.BookingNotificationOutbox.OutboxResult;
import com.cinepulse.payment.Payment;
import com.cinepulse.payment.PaymentMethod;
import com.cinepulse.payment.PaymentProviderCode;
import com.cinepulse.payment.PaymentRepository;
import com.cinepulse.payment.PaymentSettlementSteps;
import com.cinepulse.payment.PaymentStatus;
import com.cinepulse.payment.youpi.YoupiGatewayClient.YoupiOrderResponse;
import com.cinepulse.payment.youpi.YoupiGatewayClient.YoupiRemotePayment;
import com.cinepulse.payment.youpi.YoupiPaymentDtos.CreateYoupiOrderRequest;
import com.cinepulse.payment.youpi.YoupiPaymentDtos.CreateYoupiOrderResponse;
import com.cinepulse.payment.youpi.YoupiPaymentDtos.YoupiWebhookAckResponse;
import com.cinepulse.pricing.PricingService;
import com.cinepulse.catalog.Seat;
import com.cinepulse.show.Show;
import com.cinepulse.show.ShowSeat;
import com.cinepulse.show.ShowSeatRepository;
import com.cinepulse.show.ShowSeatStatus;
import com.cinepulse.ticket.QrTokenService;
import com.cinepulse.ticket.QrTokenService.GeneratedTicketToken;
import com.cinepulse.ticket.Ticket;
import com.cinepulse.ticket.TicketRepository;
import com.cinepulse.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class YoupiPaymentServiceTest {

    private static final String WEBHOOK_SECRET = "test-youpi-webhook-secret-minimum-32-bytes";
    private static final Instant NOW = Instant.parse("2026-12-13T10:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private YoupiGatewayClient youpiGatewayClient;
    private PaymentRepository paymentRepository;
    private BookingRepository bookingRepository;
    private BookingSeatRepository bookingSeatRepository;
    private BookingStatusHistoryRepository historyRepository;
    private ShowSeatRepository showSeatRepository;
    private CouponRepository couponRepository;
    private CouponService couponService;
    private PricingService pricingService;
    private QrTokenService qrTokenService;
    private TicketRepository ticketRepository;
    private PaymentSettlementSteps settlementSteps;
    private RedisSeatLockService redisSeatLockService;
    private AuditService auditService;
    private JdbcTemplate jdbcTemplate;
    private JsonMapper jsonMapper;

    private YoupiPaymentService service;

    @BeforeEach
    void setup() {
        youpiGatewayClient = mock(YoupiGatewayClient.class);
        paymentRepository = mock(PaymentRepository.class);
        bookingRepository = mock(BookingRepository.class);
        bookingSeatRepository = mock(BookingSeatRepository.class);
        historyRepository = mock(BookingStatusHistoryRepository.class);
        showSeatRepository = mock(ShowSeatRepository.class);
        couponRepository = mock(CouponRepository.class);
        couponService = mock(CouponService.class);
        pricingService = new PricingService();
        qrTokenService = mock(QrTokenService.class);
        ticketRepository = mock(TicketRepository.class);
        settlementSteps = mock(PaymentSettlementSteps.class);
        redisSeatLockService = mock(RedisSeatLockService.class);
        auditService = mock(AuditService.class);
        jdbcTemplate = mock(JdbcTemplate.class);
        jsonMapper = JsonMapper.builder().build();

        PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());

        service = new YoupiPaymentService(
                youpiGatewayClient,
                paymentRepository,
                bookingRepository,
                bookingSeatRepository,
                historyRepository,
                showSeatRepository,
                couponRepository,
                couponService,
                pricingService,
                qrTokenService,
                ticketRepository,
                settlementSteps,
                redisSeatLockService,
                new IdempotencyKeyValidator(),
                auditService,
                buildProperties(true, true),
                jdbcTemplate,
                jsonMapper,
                FIXED_CLOCK,
                txManager
        );
    }

    @Test
    void validWebhookVerifiesServerToServerAndConfirmsBookingAtomically() {
        Booking booking = buildHoldBooking(10L, 100L, new BigDecimal("220.00"), NOW.plusSeconds(300));
        ShowSeat showSeat = buildShowSeat(500L, 1L, 100L, ShowSeatStatus.HOLD, 100L);
        Payment pending = buildYoupiPayment(77L, booking, "yp-ext-1", new BigDecimal("220.00"));
        stubHeldBookingGraph(booking, showSeat, pending);

        when(jdbcTemplate.update(anyString(), eq("deliv-valid-1"), eq("yp-ext-1"), eq("OBSERVED_SUCCESS"), eq("RECEIVED")))
                .thenReturn(1);
        when(youpiGatewayClient.getPayment("yp-ext-1")).thenReturn(new YoupiRemotePayment(
                "yp-ext-1", "CP-BK-10-A1", "220.00", 22000L, "INR",
                "OBSERVED_SUCCESS", "NOT_RECONCILED", "UPI", NOW.toString(), "ANDROID_OBSERVER"
        ));
        when(settlementSteps.markPaymentSucceeded(eq(pending), eq(NOW))).thenAnswer(inv -> {
            pending.markOutcome(PaymentStatus.SUCCESS, NOW);
            return pending;
        });
        when(settlementSteps.confirmBooking(eq(booking), eq(NOW))).thenAnswer(inv -> {
            booking.markConfirmed(NOW);
            return booking;
        });
        when(qrTokenService.generate(10L)).thenReturn(new GeneratedTicketToken("TCK-10", "nonce", 1, "hash", "signed"));
        when(settlementSteps.writeConfirmationHistoryAndOutbox(booking, NOW))
                .thenReturn(new OutboxResult(com.cinepulse.common.WhatsAppMode.MOCK, com.cinepulse.notification.NotificationStatus.PENDING));

        byte[] raw = """
                {"event":"OBSERVED_SUCCESS","deliveryId":"deliv-valid-1","paymentId":"yp-ext-1","orderId":"CP-BK-10-A1","amountPaise":22000,"currency":"INR","utr":"432198765432","settlementState":"NOT_RECONCILED"}
                """.trim().getBytes(StandardCharsets.UTF_8);
        long ts = NOW.toEpochMilli();

        YoupiWebhookAckResponse ack = service.handleWebhook(
                raw,
                YoupiWebhookVerifier.signV1(WEBHOOK_SECRET, raw),
                YoupiWebhookVerifier.signV2(WEBHOOK_SECRET, ts, raw),
                "deliv-valid-1",
                String.valueOf(ts)
        );

        assertThat(ack.received()).isTrue();
        assertThat(ack.duplicate()).isFalse();
        assertThat(ack.status()).isEqualTo("CONFIRMED");
        assertThat(pending.getPaymentStatus()).isEqualTo(PaymentStatus.SUCCESS);
        assertThat(pending.getUtr()).isEqualTo("432198765432");
        assertThat(booking.getStatus()).isEqualTo(BookingStatus.CONFIRMED);
        verify(settlementSteps).insertActiveTicket(any(Ticket.class));
        verify(settlementSteps).bookShowSeats(List.of(500L));
        verify(redisSeatLockService).compareAndDeleteQuietly(anyString(), anyString());
    }

    @Test
    void replayedDeliveryIdIsIdempotentAndDoesNotConfirmTwice() {
        byte[] raw = """
                {"event":"OBSERVED_SUCCESS","deliveryId":"deliv-dup-1","paymentId":"yp-ext-1","amountPaise":22000,"currency":"INR"}
                """.trim().getBytes(StandardCharsets.UTF_8);
        long ts = NOW.toEpochMilli();

        Booking booking = buildHoldBooking(10L, 100L, new BigDecimal("220.00"), NOW.plusSeconds(300));
        Payment pending = buildYoupiPayment(77L, booking, "yp-ext-1", new BigDecimal("220.00"));
        when(paymentRepository.findByExternalPaymentIdWithBooking("yp-ext-1")).thenReturn(Optional.of(pending));
        when(youpiGatewayClient.getPayment("yp-ext-1")).thenReturn(new YoupiRemotePayment(
                "yp-ext-1", "CP-BK-10-A1", "220.00", 22000L, "INR",
                "OBSERVED_SUCCESS", "NOT_RECONCILED", "UPI", NOW.toString(), "ANDROID_OBSERVER"
        ));
        // Conflict on insert -> already processed deliveryId
        when(jdbcTemplate.update(anyString(), eq("deliv-dup-1"), eq("yp-ext-1"), eq("OBSERVED_SUCCESS"), eq("RECEIVED")))
                .thenReturn(0);

        YoupiWebhookAckResponse ack = service.handleWebhook(
                raw,
                YoupiWebhookVerifier.signV1(WEBHOOK_SECRET, raw),
                YoupiWebhookVerifier.signV2(WEBHOOK_SECRET, ts, raw),
                "deliv-dup-1",
                String.valueOf(ts)
        );

        assertThat(ack.received()).isTrue();
        assertThat(ack.duplicate()).isTrue();
        assertThat(ack.status()).isEqualTo("DUPLICATE_DELIVERY");
        verify(settlementSteps, never()).confirmBooking(any(), any());
        verify(settlementSteps, never()).insertActiveTicket(any());
    }

    @Test
    void rejectsAmountMismatchWithoutConfirmingBooking() {
        Booking booking = buildHoldBooking(10L, 100L, new BigDecimal("220.00"), NOW.plusSeconds(300));
        ShowSeat showSeat = buildShowSeat(500L, 1L, 100L, ShowSeatStatus.HOLD, 100L);
        Payment pending = buildYoupiPayment(77L, booking, "yp-ext-1", new BigDecimal("220.00"));
        stubHeldBookingGraph(booking, showSeat, pending);

        when(jdbcTemplate.update(anyString(), eq("deliv-amt-1"), eq("yp-ext-1"), eq("OBSERVED_SUCCESS"), eq("RECEIVED")))
                .thenReturn(1);
        // Tampered amount: 10000 paise instead of 22000 paise
        when(youpiGatewayClient.getPayment("yp-ext-1")).thenReturn(new YoupiRemotePayment(
                "yp-ext-1", "CP-BK-10-A1", "100.00", 10000L, "INR",
                "OBSERVED_SUCCESS", "NOT_RECONCILED", "UPI", NOW.toString(), "ANDROID_OBSERVER"
        ));

        byte[] raw = """
                {"event":"OBSERVED_SUCCESS","deliveryId":"deliv-amt-1","paymentId":"yp-ext-1","amountPaise":10000,"currency":"INR"}
                """.trim().getBytes(StandardCharsets.UTF_8);
        long ts = NOW.toEpochMilli();

        assertThatThrownBy(() -> service.handleWebhook(
                raw,
                YoupiWebhookVerifier.signV1(WEBHOOK_SECRET, raw),
                YoupiWebhookVerifier.signV2(WEBHOOK_SECRET, ts, raw),
                "deliv-amt-1",
                String.valueOf(ts)
        )).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("does not match");

        assertThat(booking.getStatus()).isEqualTo(BookingStatus.HOLD);
        verify(settlementSteps, never()).confirmBooking(any(), any());
        verify(settlementSteps, never()).insertActiveTicket(any());
    }

    @Test
    void rejectsSpoofedWebhookWhenRemoteYoupiStatusDoesNotMatch() {
        byte[] raw = """
                {"event":"OBSERVED_SUCCESS","deliveryId":"deliv-spoof-1","paymentId":"yp-ext-1","amountPaise":22000,"currency":"INR"}
                """.trim().getBytes(StandardCharsets.UTF_8);
        long ts = NOW.toEpochMilli();

        when(youpiGatewayClient.getPayment("yp-ext-1")).thenReturn(new YoupiRemotePayment(
                "yp-ext-1", "CP-BK-10-A1", "220.00", 22000L, "INR",
                "ACTIVE", "NOT_APPLICABLE", "UPI", null, "UNVERIFIED"
        ));

        assertThatThrownBy(() -> service.handleWebhook(
                raw,
                YoupiWebhookVerifier.signV1(WEBHOOK_SECRET, raw),
                YoupiWebhookVerifier.signV2(WEBHOOK_SECRET, ts, raw),
                "deliv-spoof-1",
                String.valueOf(ts)
        )).isInstanceOf(ConflictException.class)
                .hasMessageContaining("does not match webhook event");

        verify(settlementSteps, never()).confirmBooking(any(), any());
    }

    @Test
    void lateWebhookAfterHoldExpiryFlagsNeedsRefundAndNeverConfirms() {
        // Hold expired 30 seconds ago
        Booking booking = buildHoldBooking(10L, 100L, new BigDecimal("220.00"), NOW.minusSeconds(30));
        booking.markExpired();
        ShowSeat showSeat = buildShowSeat(500L, 1L, 100L, ShowSeatStatus.AVAILABLE, null);
        Payment pending = buildYoupiPayment(77L, booking, "yp-ext-late", new BigDecimal("220.00"));
        stubHeldBookingGraph(booking, showSeat, pending);

        when(jdbcTemplate.update(anyString(), eq("deliv-late-1"), eq("yp-ext-late"), eq("OBSERVED_SUCCESS"), eq("RECEIVED")))
                .thenReturn(1);
        when(youpiGatewayClient.getPayment("yp-ext-late")).thenReturn(new YoupiRemotePayment(
                "yp-ext-late", "CP-BK-10-A1", "220.00", 22000L, "INR",
                "OBSERVED_SUCCESS", "NOT_RECONCILED", "UPI", NOW.toString(), "ANDROID_OBSERVER"
        ));

        byte[] raw = """
                {"event":"OBSERVED_SUCCESS","deliveryId":"deliv-late-1","paymentId":"yp-ext-late","amountPaise":22000,"currency":"INR","utr":"998877665544"}
                """.trim().getBytes(StandardCharsets.UTF_8);
        long ts = NOW.toEpochMilli();

        YoupiWebhookAckResponse ack = service.handleWebhook(
                raw,
                YoupiWebhookVerifier.signV1(WEBHOOK_SECRET, raw),
                YoupiWebhookVerifier.signV2(WEBHOOK_SECRET, ts, raw),
                "deliv-late-1",
                String.valueOf(ts)
        );

        assertThat(ack.status()).isEqualTo("NEEDS_REFUND");
        assertThat(pending.getPaymentStatus()).isEqualTo(PaymentStatus.NEEDS_REFUND);
        assertThat(pending.getPaidAt()).isEqualTo(NOW);
        assertThat(pending.getSettlementState()).isEqualTo("NEEDS_REFUND");
        assertThat(pending.getUtr()).isEqualTo("998877665544");
        assertThat(booking.getStatus()).isEqualTo(BookingStatus.EXPIRED);
        verify(settlementSteps, never()).confirmBooking(any(), any());
        verify(settlementSteps, never()).insertActiveTicket(any());
        verify(auditService).record(eq(100L), eq("YOUPI_LATE_WEBHOOK_NEEDS_REFUND"), eq("PAYMENT"), eq(77L), any());
    }

    @Test
    void failedOrTimedOutPaymentKeepsBookingInHoldAndAllowsRetryAttempt() {
        Booking booking = buildHoldBooking(10L, 100L, new BigDecimal("220.00"), NOW.plusSeconds(300));
        ShowSeat showSeat = buildShowSeat(500L, 1L, 100L, ShowSeatStatus.HOLD, 100L);
        Payment attempt1 = buildYoupiPayment(77L, booking, "yp-ext-fail", new BigDecimal("220.00"));
        stubHeldBookingGraph(booking, showSeat, attempt1);

        when(jdbcTemplate.update(anyString(), eq("deliv-fail-1"), eq("yp-ext-fail"), eq("FAILED"), eq("RECEIVED")))
                .thenReturn(1);
        when(youpiGatewayClient.getPayment("yp-ext-fail")).thenReturn(new YoupiRemotePayment(
                "yp-ext-fail", "CP-BK-10-A1", "220.00", 22000L, "INR",
                "FAILED", "NOT_APPLICABLE", "UPI", NOW.toString(), "UNVERIFIED"
        ));

        byte[] raw = """
                {"event":"FAILED","deliveryId":"deliv-fail-1","paymentId":"yp-ext-fail","amountPaise":22000,"currency":"INR"}
                """.trim().getBytes(StandardCharsets.UTF_8);
        long ts = NOW.toEpochMilli();

        YoupiWebhookAckResponse ack = service.handleWebhook(
                raw,
                YoupiWebhookVerifier.signV1(WEBHOOK_SECRET, raw),
                YoupiWebhookVerifier.signV2(WEBHOOK_SECRET, ts, raw),
                "deliv-fail-1",
                String.valueOf(ts)
        );

        assertThat(ack.status()).isEqualTo("FAILED");
        assertThat(attempt1.getPaymentStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(attempt1.getPaidAt()).isNull();
        // Booking stays HOLD so customer can retry
        assertThat(booking.getStatus()).isEqualTo(BookingStatus.HOLD);

        // Retry createOrder builds attempt -A2 and persists new PENDING payment
        when(paymentRepository.findByIdempotencyKeyWithBooking(any())).thenReturn(Optional.empty());
        when(paymentRepository.findPendingYoupiByBookingIdOrderByCreatedAtDesc(10L)).thenReturn(List.of());
        when(paymentRepository.countByBookingIdAndProviderCode(10L, PaymentProviderCode.YOUPI_PG)).thenReturn(1L);
        when(youpiGatewayClient.createPayment(any())).thenReturn(new YoupiOrderResponse(
                "yp-ext-retry-2",
                "CP-BK-10-A2",
                "220.00",
                22000L,
                "INR",
                "INITIATED",
                "http://localhost:7000/checkout/yp-ext-retry-2"
        ));
        when(settlementSteps.insertPendingPayment(any(Payment.class))).thenAnswer(inv -> {
            Payment p = inv.getArgument(0);
            ReflectionTestUtils.setField(p, "id", 78L);
            return p;
        });

        CreateYoupiOrderResponse retryRes = service.createOrder(
                100L,
                UUID.randomUUID().toString(),
                new CreateYoupiOrderRequest(10L, null, TicketDeliveryMode.M_TICKET, null)
        );

        assertThat(retryRes.youpiOrderId()).isEqualTo("CP-BK-10-A2");
        assertThat(retryRes.youpiPaymentId()).isEqualTo("yp-ext-retry-2");
        assertThat(retryRes.paymentStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(retryRes.bookingStatus()).isEqualTo(BookingStatus.HOLD);
    }

    @Test
    void rejectsOldTimestampAndBadSignatureInService() {
        byte[] raw = "{\"event\":\"OBSERVED_SUCCESS\",\"paymentId\":\"yp-ext-1\",\"amountPaise\":22000,\"currency\":\"INR\"}"
                .getBytes(StandardCharsets.UTF_8);
        long oldTs = NOW.minusSeconds(7200).toEpochMilli();

        assertThatThrownBy(() -> service.handleWebhook(
                raw,
                YoupiWebhookVerifier.signV1(WEBHOOK_SECRET, raw),
                YoupiWebhookVerifier.signV2(WEBHOOK_SECRET, oldTs, raw),
                "deliv-old",
                String.valueOf(oldTs)
        )).isInstanceOf(ForbiddenException.class);

        long freshTs = NOW.toEpochMilli();
        assertThatThrownBy(() -> service.handleWebhook(
                raw,
                "sha256=" + "a".repeat(64),
                YoupiWebhookVerifier.signV2(WEBHOOK_SECRET, freshTs, raw),
                "deliv-badsig",
                String.valueOf(freshTs)
        )).isInstanceOf(ForbiddenException.class);

        verify(youpiGatewayClient, never()).getPayment(anyString());
    }

    @Test
    void holdsBookingPendingOnObservedSuccessWhenConfirmOnObservedFalseUntilReconciled() {
        PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        YoupiPaymentService strictService = new YoupiPaymentService(
                youpiGatewayClient, paymentRepository, bookingRepository, bookingSeatRepository,
                historyRepository, showSeatRepository, couponRepository, couponService,
                pricingService, qrTokenService, ticketRepository, settlementSteps,
                redisSeatLockService, new IdempotencyKeyValidator(), auditService,
                buildProperties(true, false), jdbcTemplate, jsonMapper, FIXED_CLOCK, txManager
        );

        Booking booking = buildHoldBooking(10L, 100L, new BigDecimal("220.00"), NOW.plusSeconds(300));
        ShowSeat showSeat = buildShowSeat(500L, 1L, 100L, ShowSeatStatus.HOLD, 100L);
        Payment pending = buildYoupiPayment(77L, booking, "yp-ext-rec", new BigDecimal("220.00"));
        stubHeldBookingGraph(booking, showSeat, pending);

        when(jdbcTemplate.update(anyString(), anyString(), eq("yp-ext-rec"), anyString(), eq("RECEIVED")))
                .thenReturn(1);
        when(youpiGatewayClient.getPayment("yp-ext-rec")).thenReturn(new YoupiRemotePayment(
                "yp-ext-rec", "CP-BK-10-A1", "220.00", 22000L, "INR",
                "OBSERVED_SUCCESS", "NOT_RECONCILED", "UPI", NOW.toString(), "ANDROID_OBSERVER"
        ));

        byte[] obsRaw = """
                {"event":"OBSERVED_SUCCESS","deliveryId":"deliv-obs-1","paymentId":"yp-ext-rec","amountPaise":22000,"currency":"INR","utr":"111222333444"}
                """.trim().getBytes(StandardCharsets.UTF_8);
        long ts = NOW.toEpochMilli();
        YoupiWebhookAckResponse obsAck = strictService.handleWebhook(
                obsRaw,
                YoupiWebhookVerifier.signV1(WEBHOOK_SECRET, obsRaw),
                YoupiWebhookVerifier.signV2(WEBHOOK_SECRET, ts, obsRaw),
                "deliv-obs-1",
                String.valueOf(ts)
        );
        assertThat(obsAck.status()).isEqualTo("AWAITING_RECONCILIATION");
        assertThat(pending.getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(booking.getStatus()).isEqualTo(BookingStatus.HOLD);

        // Now RECONCILED webhook arrives
        when(youpiGatewayClient.getPayment("yp-ext-rec")).thenReturn(new YoupiRemotePayment(
                "yp-ext-rec", "CP-BK-10-A1", "220.00", 22000L, "INR",
                "RECONCILED", "RECONCILED", "UPI", NOW.toString(), "STATEMENT_CSV"
        ));
        when(settlementSteps.markPaymentSucceeded(eq(pending), eq(NOW))).thenAnswer(inv -> {
            pending.markOutcome(PaymentStatus.SUCCESS, NOW);
            return pending;
        });
        when(settlementSteps.confirmBooking(eq(booking), eq(NOW))).thenAnswer(inv -> {
            booking.markConfirmed(NOW);
            return booking;
        });
        when(qrTokenService.generate(10L)).thenReturn(new GeneratedTicketToken("TCK-10R", "nonce", 1, "hash", "signed"));
        when(settlementSteps.writeConfirmationHistoryAndOutbox(booking, NOW))
                .thenReturn(new OutboxResult(com.cinepulse.common.WhatsAppMode.MOCK, com.cinepulse.notification.NotificationStatus.PENDING));

        byte[] recRaw = """
                {"event":"RECONCILED","deliveryId":"deliv-rec-2","paymentId":"yp-ext-rec","amountPaise":22000,"currency":"INR","utr":"111222333444","settlementState":"RECONCILED"}
                """.trim().getBytes(StandardCharsets.UTF_8);
        YoupiWebhookAckResponse recAck = strictService.handleWebhook(
                recRaw,
                YoupiWebhookVerifier.signV1(WEBHOOK_SECRET, recRaw),
                YoupiWebhookVerifier.signV2(WEBHOOK_SECRET, ts, recRaw),
                "deliv-rec-2",
                String.valueOf(ts)
        );
        assertThat(recAck.status()).isEqualTo("CONFIRMED");
        assertThat(pending.getPaymentStatus()).isEqualTo(PaymentStatus.SUCCESS);
        assertThat(pending.getSettlementState()).isEqualTo("RECONCILED");
        assertThat(booking.getStatus()).isEqualTo(BookingStatus.CONFIRMED);
    }

    private void stubHeldBookingGraph(Booking booking, ShowSeat showSeat, Payment payment) {
        when(bookingRepository.selectDbNow()).thenReturn(NOW);
        when(bookingRepository.findByIdForUpdate(booking.getId())).thenReturn(Optional.of(booking));
        BookingSeat bs = mock(BookingSeat.class);
        com.cinepulse.booking.BookingSeatId bsId = new com.cinepulse.booking.BookingSeatId(booking.getId(), showSeat.getSeat().getId());
        when(bs.getId()).thenReturn(bsId);
        when(bookingSeatRepository.findAllByBookingIdOrderBySeatIdAsc(booking.getId())).thenReturn(List.of(bs));
        when(showSeatRepository.findLockedForUpdateWithSeatAndCategory(booking.getShow().getId(), List.of(showSeat.getSeat().getId())))
                .thenReturn(List.of(showSeat));
        when(paymentRepository.findByExternalPaymentIdWithBooking(payment.getExternalPaymentId()))
                .thenReturn(Optional.of(payment));
        when(paymentRepository.findByExternalPaymentIdForUpdate(payment.getExternalPaymentId()))
                .thenReturn(Optional.of(payment));
    }

    private static Booking buildHoldBooking(long bookingId, long userId, BigDecimal totalPrice, Instant holdExpiresAt) {
        User user = mock(User.class);
        when(user.getId()).thenReturn(userId);
        when(user.isWhatsappOptIn()).thenReturn(true);
        when(user.getWhatsappNumber()).thenReturn("9876543210");
        when(user.getTicketMode()).thenReturn(TicketDeliveryMode.M_TICKET);

        Show show = mock(Show.class);
        when(show.getId()).thenReturn(1L);

        Booking booking = new Booking(
                "CP-BK-" + bookingId,
                user,
                show,
                new BigDecimal("200.00"),
                new BigDecimal("20.00"),
                BigDecimal.ZERO.setScale(2),
                totalPrice,
                BookingStatus.HOLD,
                UUID.randomUUID(),
                NOW.minusSeconds(120),
                holdExpiresAt
        );
        ReflectionTestUtils.setField(booking, "id", bookingId);
        return booking;
    }

    private static ShowSeat buildShowSeat(long showSeatId, long showId, long seatId, ShowSeatStatus status, Long heldByUserId) {
        Seat seat = mock(Seat.class);
        when(seat.getId()).thenReturn(seatId);
        ShowSeat ss = mock(ShowSeat.class);
        when(ss.getId()).thenReturn(showSeatId);
        when(ss.getSeat()).thenReturn(seat);
        when(ss.getStatus()).thenReturn(status);
        when(ss.getHeldByUserId()).thenReturn(heldByUserId);
        return ss;
    }

    private static Payment buildYoupiPayment(long id, Booking booking, String externalPaymentId, BigDecimal amount) {
        Payment payment = new Payment(
                booking,
                UUID.randomUUID(),
                PaymentMode.YOUPI,
                PaymentProviderCode.YOUPI_PG,
                amount,
                PaymentMethod.UPI,
                "YPI-TEST-REF-" + id,
                NOW.minusSeconds(60)
        );
        ReflectionTestUtils.setField(payment, "id", id);
        payment.attachExternalOrder(externalPaymentId, "http://localhost:7000/checkout/" + externalPaymentId);
        return payment;
    }

    private static AppProperties buildProperties(boolean enabled, boolean confirmOnObserved) {
        return new AppProperties(
                new AppProperties.Booking(10, 10, 2, new BigDecimal("0.10"), new BigDecimal("150.00"), 15),
                new AppProperties.Payment("MOCK", new AppProperties.Youpi(
                        enabled,
                        "http://localhost:6100",
                        "http://localhost:7000",
                        "00000000-0000-0000-0000-000000000001",
                        "merchant-key-secret",
                        WEBHOOK_SECRET,
                        confirmOnObserved,
                        3_600_000L,
                        5000,
                        10000
                )),
                new AppProperties.Whatsapp("MOCK", false, false, "", "", "", "", "", false, "tpl", 5000, 10000, 120),
                new AppProperties.Security("jwt", "pepper", Map.of(1, "k"), 1, List.of("http://localhost:5173"),
                        List.of("https://localhost"), false, 15, 7, 60, 10, 5)
        );
    }
}
