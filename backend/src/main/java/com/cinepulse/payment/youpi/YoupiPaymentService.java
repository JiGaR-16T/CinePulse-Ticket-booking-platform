package com.cinepulse.payment.youpi;

import com.cinepulse.booking.Booking;
import com.cinepulse.booking.BookingRepository;
import com.cinepulse.booking.BookingSeat;
import com.cinepulse.booking.BookingSeatRepository;
import com.cinepulse.booking.BookingStatus;
import com.cinepulse.booking.BookingStatusHistory;
import com.cinepulse.booking.BookingStatusHistoryRepository;
import com.cinepulse.booking.RedisSeatLockService;
import com.cinepulse.common.AuditService;
import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.ConflictException;
import com.cinepulse.common.ForbiddenException;
import com.cinepulse.common.IdempotencyKeyValidator;
import com.cinepulse.common.NotFoundException;
import com.cinepulse.common.PaymentMode;
import com.cinepulse.common.RedisKeys;
import com.cinepulse.common.TicketDeliveryMode;
import com.cinepulse.config.AppProperties;
import com.cinepulse.coupon.Coupon;
import com.cinepulse.coupon.CouponRepository;
import com.cinepulse.coupon.CouponService;
import com.cinepulse.coupon.CouponService.CouponDiscountComputation;
import com.cinepulse.food.FoodService;
import com.cinepulse.payment.Payment;
import com.cinepulse.payment.PaymentMethod;
import com.cinepulse.payment.PaymentProviderCode;
import com.cinepulse.payment.PaymentRepository;
import com.cinepulse.payment.PaymentSettlementSteps;
import com.cinepulse.payment.PaymentStatus;
import com.cinepulse.payment.youpi.YoupiGatewayClient.YoupiOrderRequest;
import com.cinepulse.payment.youpi.YoupiGatewayClient.YoupiOrderResponse;
import com.cinepulse.payment.youpi.YoupiGatewayClient.YoupiRemotePayment;
import com.cinepulse.payment.youpi.YoupiPaymentDtos.CreateYoupiOrderRequest;
import com.cinepulse.payment.youpi.YoupiPaymentDtos.CreateYoupiOrderResponse;
import com.cinepulse.payment.youpi.YoupiPaymentDtos.YoupiConfigResponse;
import com.cinepulse.payment.youpi.YoupiPaymentDtos.YoupiPaymentStatusResponse;
import com.cinepulse.payment.youpi.YoupiPaymentDtos.YoupiWebhookAckResponse;
import com.cinepulse.payment.youpi.YoupiWebhookVerifier.VerificationResult;
import com.cinepulse.pricing.PricingService;
import com.cinepulse.show.ShowSeat;
import com.cinepulse.show.ShowSeatRepository;
import com.cinepulse.show.ShowSeatStatus;
import com.cinepulse.ticket.QrTokenService;
import com.cinepulse.ticket.QrTokenService.GeneratedTicketToken;
import com.cinepulse.ticket.Ticket;
import com.cinepulse.ticket.TicketRepository;
import com.cinepulse.ticket.TicketStatus;
import com.cinepulse.user.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Orchestrates YouPI PG order creation, server-to-server verification, constant-time HMAC
 * webhook reconciliation, atomic seat-hold booking confirmation, and late-webhook {@code NEEDS_REFUND}
 * flagging in strict global lock order ({@code bookings -> show_seats -> tickets -> payments -> refunds -> coupons}).
 */
@Service
@Profile("!foundation-smoke")
public class YoupiPaymentService {

    private static final Logger log = LoggerFactory.getLogger(YoupiPaymentService.class);
    private static final BigDecimal ZERO_MONEY = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    private static final String EXPECTED_CURRENCY = "INR";

    private static final String INSERT_WEBHOOK_DELIVERY_SQL = """
            INSERT INTO public.youpi_webhook_deliveries (
                delivery_id, external_payment_id, event_type, outcome_status
            ) VALUES (?, ?, ?, ?)
            ON CONFLICT (delivery_id) DO NOTHING
            """;

    private final YoupiGatewayClient youpiGatewayClient;
    private final PaymentRepository paymentRepository;
    private final BookingRepository bookingRepository;
    private final BookingSeatRepository bookingSeatRepository;
    private final BookingStatusHistoryRepository bookingStatusHistoryRepository;
    private final ShowSeatRepository showSeatRepository;
    private final CouponRepository couponRepository;
    private final CouponService couponService;
    private final PricingService pricingService;
    private final QrTokenService qrTokenService;
    private final TicketRepository ticketRepository;
    private final PaymentSettlementSteps settlementSteps;
    private final RedisSeatLockService redisSeatLockService;
    private final IdempotencyKeyValidator idempotencyKeyValidator;
    private final AuditService auditService;
    private final AppProperties appProperties;
    private final JdbcTemplate jdbcTemplate;
    private final JsonMapper jsonMapper;
    private final Clock clock;
    private final FoodService foodService;
    private final TransactionTemplate readCommittedTx;
    private final TransactionTemplate readOnlyTx;
    private final TransactionTemplate requiresNewTx;

    public YoupiPaymentService(
            YoupiGatewayClient youpiGatewayClient,
            PaymentRepository paymentRepository,
            BookingRepository bookingRepository,
            BookingSeatRepository bookingSeatRepository,
            BookingStatusHistoryRepository bookingStatusHistoryRepository,
            ShowSeatRepository showSeatRepository,
            CouponRepository couponRepository,
            CouponService couponService,
            PricingService pricingService,
            QrTokenService qrTokenService,
            TicketRepository ticketRepository,
            PaymentSettlementSteps settlementSteps,
            RedisSeatLockService redisSeatLockService,
            IdempotencyKeyValidator idempotencyKeyValidator,
            AuditService auditService,
            AppProperties appProperties,
            JdbcTemplate jdbcTemplate,
            JsonMapper jsonMapper,
            Clock clock,
            PlatformTransactionManager transactionManager
    ) {
        this(
                youpiGatewayClient,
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
                redisSeatLockService,
                idempotencyKeyValidator,
                auditService,
                appProperties,
                jdbcTemplate,
                jsonMapper,
                clock,
                transactionManager,
                null
        );
    }

    @Autowired
    public YoupiPaymentService(
            YoupiGatewayClient youpiGatewayClient,
            PaymentRepository paymentRepository,
            BookingRepository bookingRepository,
            BookingSeatRepository bookingSeatRepository,
            BookingStatusHistoryRepository bookingStatusHistoryRepository,
            ShowSeatRepository showSeatRepository,
            CouponRepository couponRepository,
            CouponService couponService,
            PricingService pricingService,
            QrTokenService qrTokenService,
            TicketRepository ticketRepository,
            PaymentSettlementSteps settlementSteps,
            RedisSeatLockService redisSeatLockService,
            IdempotencyKeyValidator idempotencyKeyValidator,
            AuditService auditService,
            AppProperties appProperties,
            JdbcTemplate jdbcTemplate,
            JsonMapper jsonMapper,
            Clock clock,
            PlatformTransactionManager transactionManager,
            FoodService foodService
    ) {
        this.youpiGatewayClient = youpiGatewayClient;
        this.paymentRepository = paymentRepository;
        this.bookingRepository = bookingRepository;
        this.bookingSeatRepository = bookingSeatRepository;
        this.bookingStatusHistoryRepository = bookingStatusHistoryRepository;
        this.showSeatRepository = showSeatRepository;
        this.couponRepository = couponRepository;
        this.couponService = couponService;
        this.pricingService = pricingService;
        this.qrTokenService = qrTokenService;
        this.ticketRepository = ticketRepository;
        this.settlementSteps = settlementSteps;
        this.redisSeatLockService = redisSeatLockService;
        this.idempotencyKeyValidator = idempotencyKeyValidator;
        this.auditService = auditService;
        this.appProperties = appProperties;
        this.jdbcTemplate = jdbcTemplate;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
        this.foodService = foodService;

        this.readCommittedTx = new TransactionTemplate(transactionManager);
        this.readCommittedTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);

        this.readOnlyTx = new TransactionTemplate(transactionManager);
        this.readOnlyTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.readOnlyTx.setReadOnly(true);

        this.requiresNewTx = new TransactionTemplate(transactionManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public YoupiConfigResponse getClientConfig() {
        AppProperties.Youpi youpi = appProperties.payment().youpi();
        if (youpi == null || !youpi.enabled()) {
            return new YoupiConfigResponse(false, null);
        }
        return new YoupiConfigResponse(true, trimTrailingSlash(youpi.portalUrl()));
    }

    public CreateYoupiOrderResponse createOrder(
            long userId,
            String idempotencyKeyHeader,
            CreateYoupiOrderRequest request
    ) {
        AppProperties.Youpi youpiCfg = requireYoupiEnabled(false);
        if (request == null || request.bookingId() == null || request.bookingId() <= 0) {
            throw new BadRequestException("INVALID_BOOKING_ID", "bookingId must be positive");
        }

        UUID idempotencyKey = StringUtils.hasText(idempotencyKeyHeader)
                ? idempotencyKeyValidator.requireUuid(idempotencyKeyHeader)
                : UUID.randomUUID();

        CreateYoupiOrderResponse replay = findCreateReplay(idempotencyKey, userId, request.bookingId(), youpiCfg);
        if (replay != null) {
            return replay;
        }

        PreparedOrder prepared = prepareBookingForOrder(userId, request);
        if (prepared instanceof PreparedOrder.HoldExpired expired) {
            cleanupRedisKeys(expired.showId(), expired.userId(), expired.holdIdempotencyKey(), expired.releasedSeatIds());
            throw new ConflictException("HOLD_EXPIRED", "Your seat hold has expired");
        }

        PreparedOrder.Ready ready = (PreparedOrder.Ready) prepared;

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("cinepulseBookingId", ready.bookingId());
        metadata.put("cinepulseBookingReference", ready.bookingReference());
        metadata.put("attemptNumber", ready.attemptNumber());
        if (request.deliveryMode() != null) {
            metadata.put("deliveryMode", request.deliveryMode().name());
        }

        YoupiOrderResponse remoteOrder = youpiGatewayClient.createPayment(new YoupiOrderRequest(
                ready.youpiOrderId(),
                ready.totalAmount().setScale(2, RoundingMode.HALF_UP).toPlainString(),
                EXPECTED_CURRENCY,
                request.returnUrl(),
                idempotencyKey.toString(),
                metadata
        ));

        if (remoteOrder.amountPaise() != ready.amountPaise()
                || !EXPECTED_CURRENCY.equalsIgnoreCase(remoteOrder.currency())) {
            throw new BadRequestException(
                    "YOUPI_ORDER_AMOUNT_MISMATCH",
                    "YouPI PG created an order with mismatched amount or currency"
            );
        }

        try {
            return readCommittedTx.execute(status -> persistCreatedOrder(
                    userId,
                    idempotencyKey,
                    request.bookingId(),
                    remoteOrder,
                    ready.youpiOrderId(),
                    youpiCfg
            ));
        } catch (DataIntegrityViolationException ex) {
            CreateYoupiOrderResponse concurrentReplay =
                    findCreateReplay(idempotencyKey, userId, request.bookingId(), youpiCfg);
            if (concurrentReplay != null) {
                return concurrentReplay;
            }
            throw ex;
        }
    }

    public YoupiPaymentStatusResponse getYoupiPaymentStatus(long userId, boolean isAdmin, long paymentId) {
        if (paymentId <= 0) {
            throw new BadRequestException("INVALID_PAYMENT_ID", "paymentId must be positive");
        }
        return readOnlyTx.execute(status -> {
            Payment payment = paymentRepository.findByIdWithBookingAndUser(paymentId)
                    .orElseThrow(() -> new NotFoundException("PAYMENT_NOT_FOUND", "Payment not found"));
            Booking booking = payment.getBooking();
            if (!isAdmin && !booking.getUser().getId().equals(userId)) {
                throw new ForbiddenException("PAYMENT_FORBIDDEN", "You do not have access to this payment");
            }
            String ticketCode = payment.getPaymentStatus() == PaymentStatus.SUCCESS
                    ? ticketRepository.findByBookingId(booking.getId()).map(Ticket::getTicketCode).orElse(null)
                    : null;
            return new YoupiPaymentStatusResponse(
                    payment.getId(),
                    booking.getId(),
                    booking.getBookingReference(),
                    booking.getStatus(),
                    payment.getPaymentStatus(),
                    payment.getPaymentMode(),
                    payment.getProviderCode(),
                    payment.getExternalPaymentId(),
                    payment.getUtr(),
                    payment.getSettlementState(),
                    payment.getAmount(),
                    payment.getTransactionRef(),
                    payment.getCreatedAt(),
                    payment.getPaidAt(),
                    ticketCode
            );
        });
    }

    public YoupiWebhookAckResponse handleWebhook(
            byte[] rawBody,
            String signatureHeader,
            String signatureV2Header,
            String deliveryIdHeader,
            String timestampHeader
    ) {
        AppProperties.Youpi youpiCfg = requireYoupiEnabled(true);

        VerificationResult sigCheck = YoupiWebhookVerifier.verify(
                youpiCfg.webhookSecret(),
                rawBody,
                signatureHeader,
                signatureV2Header,
                timestampHeader,
                deliveryIdHeader,
                youpiCfg.webhookTimestampToleranceMs(),
                clock
        );
        if (!sigCheck.valid()) {
            log.warn("Rejected YouPI webhook reason={} deliveryId={}", sigCheck.reasonCode(), deliveryIdHeader);
            recordRejectionAudit(sigCheck.reasonCode(), null, Map.of(
                    "deliveryId", String.valueOf(deliveryIdHeader),
                    "reason", sigCheck.detail()
            ));
            throw new ForbiddenException(sigCheck.reasonCode(), sigCheck.detail());
        }

        ParsedWebhook webhook = parseWebhookPayload(rawBody, deliveryIdHeader.trim());

        // Never trust the webhook payload alone: verify current status, amount, and currency from YouPI server-to-server.
        YoupiRemotePayment remote = youpiGatewayClient.getPayment(webhook.externalPaymentId());
        if (remote == null || !webhook.externalPaymentId().equals(remote.paymentId())) {
            recordRejectionAudit("YOUPI_REMOTE_MISMATCH", null, Map.of(
                    "deliveryId", webhook.deliveryId(),
                    "externalPaymentId", webhook.externalPaymentId()
            ));
            throw new ConflictException("YOUPI_REMOTE_MISMATCH", "Remote YouPI payment ID did not match webhook");
        }
        if (!isRemoteStatusCompatible(webhook.event(), remote.status())) {
            recordRejectionAudit("YOUPI_STATUS_MISMATCH", null, Map.of(
                    "deliveryId", webhook.deliveryId(),
                    "webhookEvent", webhook.event(),
                    "remoteStatus", String.valueOf(remote.status())
            ));
            throw new ConflictException(
                    "YOUPI_STATUS_MISMATCH",
                    "YouPI remote payment status '" + remote.status() + "' does not match webhook event '" + webhook.event() + "'"
            );
        }
        if (remote.amountPaise() != webhook.amountPaise()
                || !webhook.currency().equalsIgnoreCase(String.valueOf(remote.currency()))) {
            recordRejectionAudit("YOUPI_REMOTE_AMOUNT_MISMATCH", null, Map.of(
                    "deliveryId", webhook.deliveryId(),
                    "webhookAmountPaise", webhook.amountPaise(),
                    "remoteAmountPaise", remote.amountPaise(),
                    "webhookCurrency", webhook.currency(),
                    "remoteCurrency", String.valueOf(remote.currency())
            ));
            throw new BadRequestException("YOUPI_AMOUNT_MISMATCH", "Remote YouPI payment amount/currency mismatch");
        }

        Optional<Long> bookingIdOpt = readOnlyTx.execute(status ->
                paymentRepository.findByExternalPaymentIdWithBooking(webhook.externalPaymentId())
                        .map(p -> p.getBooking().getId()));
        if (bookingIdOpt.isEmpty()) {
            throw new NotFoundException("PAYMENT_NOT_FOUND", "No payment found for external YouPI paymentId");
        }
        long bookingId = bookingIdOpt.get();

        WebhookTxResult txResult = readCommittedTx.execute(status ->
                processWebhookInTransaction(bookingId, webhook, remote, youpiCfg));

        if (txResult == null) {
            throw new IllegalStateException("Webhook transaction returned null outcome");
        }

        if (txResult.cleanupRedis() && txResult.seatIds() != null) {
            cleanupRedisKeys(txResult.showId(), txResult.userId(), txResult.holdIdempotencyKey(), txResult.seatIds());
        }

        return txResult.ack();
    }

    private sealed interface PreparedOrder permits PreparedOrder.HoldExpired, PreparedOrder.Ready {
        record HoldExpired(long showId, long userId, UUID holdIdempotencyKey, List<Long> releasedSeatIds)
                implements PreparedOrder {
        }

        record Ready(
                long bookingId,
                String bookingReference,
                String youpiOrderId,
                long attemptNumber,
                BigDecimal totalAmount,
                long amountPaise
        ) implements PreparedOrder {
        }
    }

    private PreparedOrder prepareBookingForOrder(long userId, CreateYoupiOrderRequest request) {
        return readCommittedTx.execute(status -> {
            Instant dbNow = bookingRepository.selectDbNow();
            Booking booking = bookingRepository.findByIdForUpdate(request.bookingId())
                    .orElseThrow(() -> new NotFoundException("BOOKING_NOT_FOUND", "Booking not found"));

            if (!booking.getUser().getId().equals(userId)) {
                throw new ForbiddenException("BOOKING_FORBIDDEN", "You do not own this booking");
            }
            User bookingUser = booking.getUser();
            if (!bookingUser.isWhatsappOptIn() || !StringUtils.hasText(bookingUser.getWhatsappNumber())) {
                throw new BadRequestException(
                        "WHATSAPP_NUMBER_REQUIRED",
                        "A verified WhatsApp number and notification consent are required before payment"
                );
            }
            if (booking.getStatus() == BookingStatus.CONFIRMED) {
                throw new ConflictException("BOOKING_ALREADY_CONFIRMED", "Booking is already confirmed");
            }
            if (booking.getStatus() == BookingStatus.EXPIRED) {
                throw new ConflictException("HOLD_EXPIRED", "Your seat hold has expired");
            }
            if (booking.getStatus() != BookingStatus.HOLD) {
                throw new ConflictException(
                        "BOOKING_NOT_IN_HOLD",
                        "Booking is in " + booking.getStatus() + " status and cannot be paid"
                );
            }

            long showId = booking.getShow().getId();
            List<BookingSeat> bookingSeats = bookingSeatRepository.findAllByBookingIdOrderBySeatIdAsc(booking.getId());
            List<Long> seatIds = bookingSeats.stream().map(bs -> bs.getId().getSeatId()).toList();
            List<ShowSeat> lockedSeats = seatIds.isEmpty()
                    ? List.of()
                    : showSeatRepository.findLockedForUpdateWithSeatAndCategory(showId, seatIds);

            Coupon lockedCoupon = StringUtils.hasText(request.couponCode())
                    ? couponRepository.findByCodeIgnoreCaseForUpdate(request.couponCode().trim())
                    .orElseThrow(() -> new NotFoundException("COUPON_NOT_FOUND", "Coupon code not found"))
                    : null;

            boolean holdActive = booking.getHoldExpiresAt() != null && booking.getHoldExpiresAt().isAfter(dbNow);
            boolean allSeatsOwnedAndHeld = !lockedSeats.isEmpty()
                    && lockedSeats.size() == seatIds.size()
                    && lockedSeats.stream().allMatch(ss ->
                            ss.getStatus() == ShowSeatStatus.HOLD && Objects.equals(ss.getHeldByUserId(), userId));

            if (!holdActive || !allSeatsOwnedAndHeld) {
                List<Long> showSeatIdsToRelease = new ArrayList<>();
                List<Long> releasedSeatIds = new ArrayList<>();
                for (ShowSeat ss : lockedSeats) {
                    if (ss.getStatus() == ShowSeatStatus.HOLD && Objects.equals(ss.getHeldByUserId(), userId)) {
                        showSeatIdsToRelease.add(ss.getId());
                        releasedSeatIds.add(ss.getSeat().getId());
                    }
                }
                if (!showSeatIdsToRelease.isEmpty()) {
                    showSeatRepository.releaseHeldShowSeatsByIds(showSeatIdsToRelease);
                }
                booking.markExpired();
                bookingRepository.saveAndFlush(booking);
                bookingStatusHistoryRepository.saveAndFlush(new BookingStatusHistory(
                        booking,
                        BookingStatus.HOLD.name(),
                        BookingStatus.EXPIRED.name(),
                        holdActive ? "Seat hold ownership inconsistent during payment" : "10-minute seat hold TTL elapsed",
                        dbNow
                ));
                return new PreparedOrder.HoldExpired(showId, userId, booking.getIdempotencyKey(), List.copyOf(releasedSeatIds));
            }

            // Recompute booking total with optional coupon while booking is still HOLD so Payment.amount matches booking.total_price
            BigDecimal ticketSubtotal = booking.getTicketSubtotal();
            BigDecimal convenienceFee = pricingService.calculateConvenienceFee(
                    ticketSubtotal,
                    appProperties.booking().convenienceFeeRate(),
                    appProperties.booking().convenienceFeeMaxInr()
            );
            if (lockedCoupon != null) {
                CouponDiscountComputation comp = couponService.validateAndComputeForSettlement(
                        lockedCoupon,
                        userId,
                        ticketSubtotal,
                        convenienceFee,
                        dbNow
                );
                booking.applyCoupon(lockedCoupon, comp.discountAmount(), comp.finalTotal());
                bookingRepository.saveAndFlush(booking);
            } else if (booking.getCoupon() != null || booking.getDiscountAmount().signum() != 0) {
                BigDecimal recomputedTotal = pricingService.calculateTotalPrice(ticketSubtotal, convenienceFee, ZERO_MONEY);
                booking.clearCoupon(recomputedTotal);
                bookingRepository.saveAndFlush(booking);
            }

            long amountPaise = toExactPaise(booking.getTotalPrice());
            if (amountPaise <= 0) {
                throw new BadRequestException(
                        "ZERO_AMOUNT_UPI_UNSUPPORTED",
                        "UPI checkout requires an amount greater than 0.00 INR"
                );
            }

            // Supersede any stale PENDING YouPI attempts so retry creates a clean attempt
            List<Payment> priorPending = paymentRepository.findPendingYoupiByBookingIdOrderByCreatedAtDesc(booking.getId());
            for (Payment pending : priorPending) {
                pending.markOutcome(PaymentStatus.CANCELLED, null);
                paymentRepository.saveAndFlush(pending);
            }

            long attemptNumber = paymentRepository.countByBookingIdAndProviderCode(booking.getId(), PaymentProviderCode.YOUPI_PG) + 1;
            String youpiOrderId = booking.getBookingReference() + "-A" + attemptNumber;

            return new PreparedOrder.Ready(
                    booking.getId(),
                    booking.getBookingReference(),
                    youpiOrderId,
                    attemptNumber,
                    booking.getTotalPrice().setScale(2, RoundingMode.HALF_UP),
                    amountPaise
            );
        });
    }

    private CreateYoupiOrderResponse persistCreatedOrder(
            long userId,
            UUID idempotencyKey,
            long bookingId,
            YoupiOrderResponse remoteOrder,
            String youpiOrderId,
            AppProperties.Youpi youpiCfg
    ) {
        Optional<Payment> replayOpt = paymentRepository.findByIdempotencyKeyWithBooking(idempotencyKey);
        if (replayOpt.isPresent()) {
            return buildCreateReplayResponse(replayOpt.get(), userId, bookingId, youpiCfg);
        }

        Instant dbNow = bookingRepository.selectDbNow();
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new NotFoundException("BOOKING_NOT_FOUND", "Booking not found"));

        if (!booking.getUser().getId().equals(userId)) {
            throw new ForbiddenException("BOOKING_FORBIDDEN", "You do not own this booking");
        }
        if (booking.getStatus() == BookingStatus.CONFIRMED) {
            throw new ConflictException("BOOKING_ALREADY_CONFIRMED", "Booking is already confirmed");
        }
        if (booking.getStatus() != BookingStatus.HOLD) {
            throw new ConflictException("HOLD_EXPIRED", "Seat hold is no longer active");
        }

        long bookingPaise = toExactPaise(booking.getTotalPrice());
        if (bookingPaise != remoteOrder.amountPaise()) {
            throw new ConflictException("BOOKING_AMOUNT_CHANGED", "Booking amount changed while initializing payment");
        }

        String transactionRef = "YPI-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(Locale.ROOT);
        Payment payment = new Payment(
                booking,
                idempotencyKey,
                PaymentMode.YOUPI,
                PaymentProviderCode.YOUPI_PG,
                booking.getTotalPrice(),
                PaymentMethod.UPI,
                transactionRef,
                dbNow
        );
        payment.attachExternalOrder(remoteOrder.paymentId(), remoteOrder.checkoutUrl());
        payment.updateYoupiMetadata(null, "PENDING", null);
        payment = settlementSteps.insertPendingPayment(payment);

        return new CreateYoupiOrderResponse(
                payment.getId(),
                booking.getId(),
                booking.getBookingReference(),
                payment.getExternalPaymentId(),
                youpiOrderId,
                payment.getCheckoutUrl(),
                trimTrailingSlash(youpiCfg.portalUrl()),
                payment.getAmount(),
                bookingPaise,
                EXPECTED_CURRENCY,
                payment.getPaymentStatus(),
                payment.getPaymentMode(),
                payment.getProviderCode(),
                booking.getStatus(),
                payment.getTransactionRef(),
                booking.getHoldExpiresAt(),
                payment.getCreatedAt()
        );
    }

    private record WebhookTxResult(
            YoupiWebhookAckResponse ack,
            boolean cleanupRedis,
            long showId,
            long userId,
            UUID holdIdempotencyKey,
            List<Long> seatIds
    ) {
    }

    private WebhookTxResult processWebhookInTransaction(
            long bookingId,
            ParsedWebhook webhook,
            YoupiRemotePayment remote,
            AppProperties.Youpi youpiCfg
    ) {
        int inserted = jdbcTemplate.update(
                INSERT_WEBHOOK_DELIVERY_SQL,
                webhook.deliveryId(),
                webhook.externalPaymentId(),
                webhook.event(),
                "RECEIVED"
        );
        if (inserted == 0) {
            return new WebhookTxResult(
                    new YoupiWebhookAckResponse(true, true, "DUPLICATE_DELIVERY", webhook.deliveryId()),
                    false, 0L, 0L, null, null
            );
        }

        Instant dbNow = bookingRepository.selectDbNow();

        // Global lock order: bookings -> show_seats -> coupons -> payments
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new NotFoundException("BOOKING_NOT_FOUND", "Booking not found"));

        long showId = booking.getShow().getId();
        List<BookingSeat> bookingSeats = bookingSeatRepository.findAllByBookingIdOrderBySeatIdAsc(booking.getId());
        List<Long> seatIds = bookingSeats.stream().map(bs -> bs.getId().getSeatId()).toList();
        List<ShowSeat> lockedSeats = seatIds.isEmpty()
                ? List.of()
                : showSeatRepository.findLockedForUpdateWithSeatAndCategory(showId, seatIds);

        Coupon lockedCoupon = null;
        if (booking.getCoupon() != null) {
            lockedCoupon = couponRepository.findByCodeIgnoreCaseForUpdate(booking.getCoupon().getCode())
                    .orElse(null);
        }

        Payment payment = paymentRepository.findByExternalPaymentIdForUpdate(webhook.externalPaymentId())
                .orElseThrow(() -> new NotFoundException("PAYMENT_NOT_FOUND", "Payment not found"));

        long expectedBookingPaise = toExactPaise(booking.getTotalPrice());
        long expectedPaymentPaise = toExactPaise(payment.getAmount());
        if (webhook.amountPaise() != expectedBookingPaise
                || webhook.amountPaise() != expectedPaymentPaise
                || !EXPECTED_CURRENCY.equalsIgnoreCase(webhook.currency())) {
            log.warn("Rejected YouPI webhook amount/currency mismatch paymentId={} bookingId={} webhookPaise={} expectedPaise={}",
                    payment.getId(), booking.getId(), webhook.amountPaise(), expectedBookingPaise);
            recordRejectionAudit("YOUPI_AMOUNT_MISMATCH", booking.getId(), Map.of(
                    "deliveryId", webhook.deliveryId(),
                    "paymentId", payment.getId(),
                    "webhookAmountPaise", webhook.amountPaise(),
                    "expectedBookingPaise", expectedBookingPaise,
                    "currency", webhook.currency()
            ));
            throw new BadRequestException(
                    "PAYMENT_AMOUNT_MISMATCH",
                    "Webhook amount or currency does not match booking total"
            );
        }

        String event = webhook.event();
        boolean isConfirmedOutcome = "RECONCILED".equals(event)
                || "SUCCESS".equals(event)
                || ("OBSERVED_SUCCESS".equals(event) && youpiCfg.confirmOnObserved());

        if (isConfirmedOutcome) {
            if (payment.getPaymentStatus() == PaymentStatus.SUCCESS) {
                if ("RECONCILED".equals(event) && !"RECONCILED".equalsIgnoreCase(payment.getSettlementState())) {
                    payment.updateYoupiMetadata(webhook.utr(), "RECONCILED", webhook.deliveryId());
                    paymentRepository.saveAndFlush(payment);
                }
                return new WebhookTxResult(
                        new YoupiWebhookAckResponse(true, true, "ALREADY_CONFIRMED", webhook.deliveryId()),
                        false, 0L, 0L, null, null
                );
            }

            if (payment.getPaymentStatus() == PaymentStatus.NEEDS_REFUND) {
                return new WebhookTxResult(
                        new YoupiWebhookAckResponse(true, true, "NEEDS_REFUND", webhook.deliveryId()),
                        false, 0L, 0L, null, null
                );
            }

            boolean anotherSuccessExists = paymentRepository.findSuccessByBookingIdForUpdate(booking.getId()).isPresent();
            boolean holdActive = booking.getHoldExpiresAt() != null && booking.getHoldExpiresAt().isAfter(dbNow);
            long ownerUserId = booking.getUser().getId();
            boolean allSeatsOwnedAndHeld = !lockedSeats.isEmpty()
                    && lockedSeats.size() == seatIds.size()
                    && lockedSeats.stream().allMatch(ss ->
                            ss.getStatus() == ShowSeatStatus.HOLD && Objects.equals(ss.getHeldByUserId(), ownerUserId));

            if (anotherSuccessExists
                    || booking.getStatus() != BookingStatus.HOLD
                    || !holdActive
                    || !allSeatsOwnedAndHeld) {
                if (payment.getPaymentStatus() == PaymentStatus.PENDING) {
                    payment.markOutcome(PaymentStatus.NEEDS_REFUND, dbNow);
                    payment.updateYoupiMetadata(webhook.utr(), "NEEDS_REFUND", webhook.deliveryId());
                    paymentRepository.saveAndFlush(payment);
                }
                auditService.record(
                        ownerUserId,
                        "YOUPI_LATE_WEBHOOK_NEEDS_REFUND",
                        "PAYMENT",
                        payment.getId(),
                        Map.of(
                                "bookingId", booking.getId(),
                                "bookingStatus", booking.getStatus().name(),
                                "holdActive", holdActive,
                                "anotherSuccessExists", anotherSuccessExists,
                                "deliveryId", webhook.deliveryId(),
                                "externalPaymentId", webhook.externalPaymentId(),
                                "utr", String.valueOf(webhook.utr())
                        )
                );
                return new WebhookTxResult(
                        new YoupiWebhookAckResponse(true, false, "NEEDS_REFUND", webhook.deliveryId()),
                        false, 0L, 0L, null, null
                );
            }

            // Valid active hold and seat ownership: confirm atomically
            String settlementState = resolveSettlementState(event, webhook.settlementState(), remote.settlementState());
            payment.updateYoupiMetadata(webhook.utr(), settlementState, webhook.deliveryId());
            payment = settlementSteps.markPaymentSucceeded(payment, dbNow);

            if (lockedCoupon != null) {
                settlementSteps.consumeCoupon(lockedCoupon, ownerUserId, booking.getId(), booking.getDiscountAmount(), dbNow);
            }

            booking = settlementSteps.confirmBooking(booking, dbNow);
            if (foodService != null) {
                foodService.onBookingConfirmed(booking.getId(), ownerUserId);
            }

            List<Long> lockedShowSeatIds = lockedSeats.stream().map(ShowSeat::getId).toList();
            settlementSteps.bookShowSeats(lockedShowSeatIds);

            TicketDeliveryMode deliveryMode = booking.getUser().getTicketMode() != null
                    ? booking.getUser().getTicketMode()
                    : TicketDeliveryMode.M_TICKET;
            GeneratedTicketToken token = qrTokenService.generate(booking.getId());
            Ticket ticket = new Ticket(
                    booking,
                    token.ticketCode(),
                    token.qrNonce(),
                    token.keyVersion(),
                    token.qrTokenHash(),
                    deliveryMode,
                    TicketStatus.ACTIVE,
                    dbNow
            );
            settlementSteps.insertActiveTicket(ticket);
            settlementSteps.writeConfirmationHistoryAndOutbox(booking, dbNow);

            auditService.record(
                    ownerUserId,
                    "YOUPI_PAYMENT_CONFIRMED",
                    "PAYMENT",
                    payment.getId(),
                    Map.of(
                            "bookingId", booking.getId(),
                            "deliveryId", webhook.deliveryId(),
                            "event", event,
                            "settlementState", settlementState,
                            "utr", String.valueOf(webhook.utr())
                    )
            );

            return new WebhookTxResult(
                    new YoupiWebhookAckResponse(true, false, "CONFIRMED", webhook.deliveryId()),
                    true,
                    showId,
                    ownerUserId,
                    booking.getIdempotencyKey(),
                    seatIds
            );
        }

        if ("OBSERVED_SUCCESS".equals(event)) {
            if (payment.getPaymentStatus() == PaymentStatus.PENDING) {
                payment.updateYoupiMetadata(webhook.utr(), "NOT_RECONCILED", webhook.deliveryId());
                paymentRepository.saveAndFlush(payment);
            }
            return new WebhookTxResult(
                    new YoupiWebhookAckResponse(true, false, "AWAITING_RECONCILIATION", webhook.deliveryId()),
                    false, 0L, 0L, null, null
            );
        }

        if ("MANUAL_REVIEW".equals(event)) {
            if (payment.getPaymentStatus() == PaymentStatus.PENDING) {
                payment.updateYoupiMetadata(webhook.utr(), "MANUAL_REVIEW", webhook.deliveryId());
                paymentRepository.saveAndFlush(payment);
            }
            return new WebhookTxResult(
                    new YoupiWebhookAckResponse(true, false, "MANUAL_REVIEW", webhook.deliveryId()),
                    false, 0L, 0L, null, null
            );
        }

        // FAILED, EXPIRED, CANCELLED: mark payment attempt terminal while keeping booking in HOLD for retry
        if (payment.getPaymentStatus() == PaymentStatus.PENDING) {
            PaymentStatus mappedStatus = switch (event) {
                case "EXPIRED" -> PaymentStatus.TIMED_OUT;
                case "CANCELLED" -> PaymentStatus.CANCELLED;
                default -> PaymentStatus.FAILED;
            };
            payment.markOutcome(mappedStatus, null);
            payment.updateYoupiMetadata(webhook.utr(), event, webhook.deliveryId());
            paymentRepository.saveAndFlush(payment);
        }

        return new WebhookTxResult(
                new YoupiWebhookAckResponse(true, false, event, webhook.deliveryId()),
                false, 0L, 0L, null, null
        );
    }

    private CreateYoupiOrderResponse findCreateReplay(
            UUID idempotencyKey,
            long userId,
            long requestedBookingId,
            AppProperties.Youpi youpiCfg
    ) {
        return readOnlyTx.execute(status -> paymentRepository.findByIdempotencyKeyWithBooking(idempotencyKey)
                .map(p -> buildCreateReplayResponse(p, userId, requestedBookingId, youpiCfg))
                .orElse(null));
    }

    private CreateYoupiOrderResponse buildCreateReplayResponse(
            Payment payment,
            long userId,
            long requestedBookingId,
            AppProperties.Youpi youpiCfg
    ) {
        Booking booking = payment.getBooking();
        if (!booking.getId().equals(requestedBookingId) || !booking.getUser().getId().equals(userId)) {
            throw new ConflictException(
                    "IDEMPOTENCY_KEY_REUSED",
                    "Idempotency-Key was already used for a different booking or user"
            );
        }
        return new CreateYoupiOrderResponse(
                payment.getId(),
                booking.getId(),
                booking.getBookingReference(),
                payment.getExternalPaymentId(),
                null,
                payment.getCheckoutUrl(),
                trimTrailingSlash(youpiCfg.portalUrl()),
                payment.getAmount(),
                toExactPaise(payment.getAmount()),
                EXPECTED_CURRENCY,
                payment.getPaymentStatus(),
                payment.getPaymentMode(),
                payment.getProviderCode(),
                booking.getStatus(),
                payment.getTransactionRef(),
                booking.getHoldExpiresAt(),
                payment.getCreatedAt()
        );
    }

    private record ParsedWebhook(
            String event,
            String deliveryId,
            String externalPaymentId,
            String orderId,
            long amountPaise,
            String currency,
            String utr,
            String settlementState
    ) {
    }

    private ParsedWebhook parseWebhookPayload(byte[] rawBody, String headerDeliveryId) {
        final JsonNode root;
        try {
            root = jsonMapper.readTree(new String(rawBody, StandardCharsets.UTF_8));
        } catch (Exception ex) {
            throw new BadRequestException("INVALID_WEBHOOK_JSON", "Malformed JSON webhook body");
        }
        if (root == null || !root.isObject()) {
            throw new BadRequestException("INVALID_WEBHOOK_JSON", "Webhook body must be a JSON object");
        }

        String event = textOrNull(root, "event");
        String externalPaymentId = textOrNull(root, "paymentId");
        String bodyDeliveryId = textOrNull(root, "deliveryId");
        String orderId = textOrNull(root, "orderId");
        String currency = textOrNull(root, "currency");
        String utr = textOrNull(root, "utr");
        String settlementState = textOrNull(root, "settlementState");

        if (!StringUtils.hasText(event) || !StringUtils.hasText(externalPaymentId)) {
            throw new BadRequestException("INVALID_WEBHOOK_PAYLOAD", "Webhook requires event and paymentId");
        }
        if (StringUtils.hasText(bodyDeliveryId) && !headerDeliveryId.equals(bodyDeliveryId.trim())) {
            throw new BadRequestException("DELIVERY_ID_MISMATCH", "Header and body deliveryId mismatch");
        }

        JsonNode paiseNode = root.get("amountPaise");
        if (paiseNode == null || paiseNode.isNull()) {
            throw new BadRequestException("MISSING_AMOUNT_PAISE", "Webhook requires integer amountPaise");
        }
        long amountPaise;
        if (paiseNode.isIntegralNumber()) {
            amountPaise = paiseNode.asLong();
        } else if (paiseNode.isString() && paiseNode.asString().trim().matches("^\\d+$")) {
            amountPaise = Long.parseLong(paiseNode.asString().trim());
        } else {
            throw new BadRequestException("INVALID_AMOUNT_PAISE", "amountPaise must be a non-negative integer");
        }
        if (amountPaise <= 0) {
            throw new BadRequestException("INVALID_AMOUNT_PAISE", "amountPaise must be positive");
        }

        if (!StringUtils.hasText(currency)) {
            throw new BadRequestException("MISSING_CURRENCY", "Webhook requires currency");
        }

        return new ParsedWebhook(
                event.trim().toUpperCase(Locale.ROOT),
                headerDeliveryId,
                externalPaymentId.trim(),
                orderId,
                amountPaise,
                currency.trim().toUpperCase(Locale.ROOT),
                utr == null ? null : utr.trim(),
                settlementState == null ? null : settlementState.trim().toUpperCase(Locale.ROOT)
        );
    }

    private static boolean isRemoteStatusCompatible(String webhookEvent, String remoteStatusRaw) {
        if (!StringUtils.hasText(remoteStatusRaw)) {
            return false;
        }
        String remote = remoteStatusRaw.trim().toUpperCase(Locale.ROOT);
        return switch (webhookEvent) {
            case "OBSERVED_SUCCESS" -> "OBSERVED_SUCCESS".equals(remote) || "RECONCILED".equals(remote);
            case "RECONCILED" -> "RECONCILED".equals(remote);
            case "SUCCESS" -> "SUCCESS".equals(remote);
            case "FAILED" -> "FAILED".equals(remote);
            case "EXPIRED" -> "EXPIRED".equals(remote);
            case "CANCELLED" -> "CANCELLED".equals(remote);
            case "MANUAL_REVIEW" -> "MANUAL_REVIEW".equals(remote);
            default -> false;
        };
    }

    private static String resolveSettlementState(String event, String webhookSettlement, String remoteSettlement) {
        if ("RECONCILED".equals(event) || "RECONCILED".equalsIgnoreCase(remoteSettlement)) {
            return "RECONCILED";
        }
        if (StringUtils.hasText(remoteSettlement)) {
            return remoteSettlement.trim().toUpperCase(Locale.ROOT);
        }
        if (StringUtils.hasText(webhookSettlement)) {
            return webhookSettlement.trim().toUpperCase(Locale.ROOT);
        }
        return "OBSERVED_SUCCESS".equals(event) ? "NOT_RECONCILED" : "SETTLED";
    }

    private void recordRejectionAudit(String action, Long entityId, Map<String, Object> details) {
        try {
            requiresNewTx.executeWithoutResult(status ->
                    auditService.record(null, action, "YOUPI_WEBHOOK", entityId, details));
        } catch (Exception ex) {
            log.warn("Unable to write webhook rejection audit record action={}", action, ex);
        }
    }

    private AppProperties.Youpi requireYoupiEnabled(boolean notFoundWhenDisabled) {
        AppProperties.Youpi cfg = appProperties.payment().youpi();
        if (cfg == null || !cfg.enabled()) {
            if (notFoundWhenDisabled) {
                throw new NotFoundException("YOUPI_WEBHOOK_DISABLED", "YouPI PG webhook is disabled");
            }
            throw new BadRequestException("YOUPI_DISABLED", "YouPI PG payment method is not enabled");
        }
        return cfg;
    }

    private void cleanupRedisKeys(long showId, long userId, UUID holdIdempotencyKey, List<Long> seatIds) {
        if (seatIds == null || seatIds.isEmpty() || holdIdempotencyKey == null) {
            return;
        }
        String token = RedisKeys.holdValue(userId, holdIdempotencyKey);
        for (Long seatId : seatIds) {
            redisSeatLockService.compareAndDeleteQuietly(RedisKeys.holdSeat(showId, seatId), token);
        }
    }

    private static long toExactPaise(BigDecimal amountInr) {
        if (amountInr == null) {
            throw new IllegalArgumentException("amount must not be null");
        }
        return amountInr.setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact();
    }

    private static String textOrNull(JsonNode root, String field) {
        JsonNode node = root.get(field);
        return node == null || node.isNull() ? null : node.asString();
    }

    private static String trimTrailingSlash(String value) {
        if (value == null) return "";
        String s = value.trim();
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }
}
