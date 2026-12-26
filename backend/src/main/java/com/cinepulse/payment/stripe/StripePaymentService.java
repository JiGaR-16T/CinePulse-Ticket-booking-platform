package com.cinepulse.payment.stripe;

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
import com.cinepulse.common.StripePaymentEvents.LateStripePaymentRefundEvent;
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
import com.cinepulse.payment.stripe.StripeGatewayClient.CreateCheckoutSessionCommand;
import com.cinepulse.payment.stripe.StripeGatewayClient.CreateIntentCommand;
import com.cinepulse.payment.stripe.StripeGatewayClient.StripeCheckoutSessionSnapshot;
import com.cinepulse.payment.stripe.StripeGatewayClient.StripeIntentSnapshot;
import com.cinepulse.payment.stripe.StripeGatewayClient.VerifiedWebhookEvent;
import com.cinepulse.payment.stripe.StripePaymentDtos.CreateStripeCheckoutSessionRequest;
import com.cinepulse.payment.stripe.StripePaymentDtos.CreateStripeCheckoutSessionResponse;
import com.cinepulse.payment.stripe.StripePaymentDtos.CreateStripeIntentRequest;
import com.cinepulse.payment.stripe.StripePaymentDtos.CreateStripeIntentResponse;
import com.cinepulse.payment.stripe.StripePaymentDtos.StripeConfigResponse;
import com.cinepulse.payment.stripe.StripePaymentDtos.StripePaymentStatusResponse;
import com.cinepulse.payment.stripe.StripePaymentDtos.StripeWebhookAckResponse;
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
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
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
 * Orchestrates Stripe test-mode PaymentIntent creation, server-side verification, signed webhook
 * deduplication ({@code stripe_webhook_events}), atomic seat-hold confirmation in global lock order
 * ({@code bookings -> show_seats -> tickets -> payments -> refunds -> coupons}), and automatic
 * refunds for late payments arriving after hold expiry.
 */
@Service
@Profile("!foundation-smoke")
public class StripePaymentService {

    private static final Logger log = LoggerFactory.getLogger(StripePaymentService.class);
    private static final BigDecimal ZERO_MONEY = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    private static final String EXPECTED_CURRENCY = "inr";

    private static final String INSERT_WEBHOOK_EVENT_SQL = """
            INSERT INTO public.stripe_webhook_events (
                event_id, event_type, payment_intent_id, outcome_status
            ) VALUES (?, ?, ?, ?)
            ON CONFLICT (event_id) DO NOTHING
            """;

    private final StripeGatewayClient stripeGatewayClient;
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
    private final ApplicationEventPublisher eventPublisher;
    private final RedisSeatLockService redisSeatLockService;
    private final IdempotencyKeyValidator idempotencyKeyValidator;
    private final AuditService auditService;
    private final AppProperties appProperties;
    private final JdbcTemplate jdbcTemplate;
    private final FoodService foodService;
    private final TransactionTemplate readCommittedTx;
    private final TransactionTemplate readOnlyTx;

    public StripePaymentService(
            StripeGatewayClient stripeGatewayClient,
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
            ApplicationEventPublisher eventPublisher,
            RedisSeatLockService redisSeatLockService,
            IdempotencyKeyValidator idempotencyKeyValidator,
            AuditService auditService,
            AppProperties appProperties,
            JdbcTemplate jdbcTemplate,
            PlatformTransactionManager transactionManager
    ) {
        this(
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
                idempotencyKeyValidator,
                auditService,
                appProperties,
                jdbcTemplate,
                transactionManager,
                null
        );
    }

    @Autowired
    public StripePaymentService(
            StripeGatewayClient stripeGatewayClient,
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
            ApplicationEventPublisher eventPublisher,
            RedisSeatLockService redisSeatLockService,
            IdempotencyKeyValidator idempotencyKeyValidator,
            AuditService auditService,
            AppProperties appProperties,
            JdbcTemplate jdbcTemplate,
            PlatformTransactionManager transactionManager,
            FoodService foodService
    ) {
        this.stripeGatewayClient = stripeGatewayClient;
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
        this.eventPublisher = eventPublisher;
        this.redisSeatLockService = redisSeatLockService;
        this.idempotencyKeyValidator = idempotencyKeyValidator;
        this.auditService = auditService;
        this.appProperties = appProperties;
        this.jdbcTemplate = jdbcTemplate;
        this.foodService = foodService;

        this.readCommittedTx = new TransactionTemplate(transactionManager);
        this.readCommittedTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);

        this.readOnlyTx = new TransactionTemplate(transactionManager);
        this.readOnlyTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.readOnlyTx.setReadOnly(true);
    }

    public StripeConfigResponse getClientConfig() {
        boolean stripeActive = "STRIPE".equals(appProperties.payment().mode());
        AppProperties.Stripe stripe = appProperties.payment().stripe();
        if (!stripeActive || stripe == null || !stripe.isConfigured()) {
            return new StripeConfigResponse(false, null, true);
        }
        String pk = stripe.publishableKey().trim();
        if (pk.startsWith("pk_live_")) {
            throw new IllegalStateException("Live Stripe publishable key is strictly prohibited");
        }
        return new StripeConfigResponse(true, pk, true);
    }

    public CreateStripeIntentResponse createIntent(
            long userId,
            String idempotencyKeyHeader,
            CreateStripeIntentRequest request
    ) {
        requireStripeModeEnabled();
        if (request == null || request.bookingId() == null || request.bookingId() <= 0) {
            throw new BadRequestException("INVALID_BOOKING_ID", "bookingId must be positive");
        }
        UUID idempotencyKey = idempotencyKeyValidator.requireUuid(idempotencyKeyHeader);

        CreateStripeIntentResponse replay = findCreateReplay(idempotencyKey, userId, request.bookingId());
        if (replay != null) {
            return replay;
        }

        PreparedIntent prepared = prepareBookingForIntent(userId, request);
        if (prepared instanceof PreparedIntent.HoldExpired expired) {
            cleanupRedisKeys(expired.showId(), expired.userId(), expired.holdIdempotencyKey(), expired.releasedSeatIds());
            stripeGatewayClient.cancelPaymentIntentQuietly(expired.staleIntentId());
            throw new ConflictException("HOLD_EXPIRED", "Your seat hold has expired");
        }

        PreparedIntent.Ready ready = (PreparedIntent.Ready) prepared;
        // Best-effort cancel any superseded PENDING PaymentIntents for this booking
        for (String stalePi : ready.supersededIntentIds()) {
            stripeGatewayClient.cancelPaymentIntentQuietly(stalePi);
        }

        Map<String, String> metadata = new LinkedHashMap<>();
        metadata.put("cinepulse_booking_id", Long.toString(ready.bookingId()));
        metadata.put("cinepulse_booking_reference", ready.bookingReference());
        metadata.put("attempt_number", Long.toString(ready.attemptNumber()));
        if (request.deliveryMode() != null) {
            metadata.put("delivery_mode", request.deliveryMode().name());
        }

        StripeIntentSnapshot createdIntent = stripeGatewayClient.createPaymentIntent(new CreateIntentCommand(
                ready.amountPaise(),
                EXPECTED_CURRENCY,
                idempotencyKey.toString(),
                "CinePulse Booking " + ready.bookingReference(),
                metadata
        ));

        if (createdIntent == null
                || !StringUtils.hasText(createdIntent.id())
                || createdIntent.amountPaise() != ready.amountPaise()
                || !EXPECTED_CURRENCY.equalsIgnoreCase(createdIntent.currency())) {
            throw new BadRequestException(
                    "STRIPE_AMOUNT_MISMATCH",
                    "Stripe PaymentIntent amount or currency did not match server-calculated booking total"
            );
        }

        try {
            return readCommittedTx.execute(status -> persistCreatedIntent(
                    userId,
                    idempotencyKey,
                    request.bookingId(),
                    createdIntent
            ));
        } catch (DataIntegrityViolationException ex) {
            CreateStripeIntentResponse concurrentReplay = findCreateReplay(idempotencyKey, userId, request.bookingId());
            if (concurrentReplay != null) {
                return concurrentReplay;
            }
            throw ex;
        }
    }

    public StripePaymentStatusResponse getStripePaymentStatus(long userId, boolean isAdmin, long paymentId) {
        if (paymentId <= 0) {
            throw new BadRequestException("INVALID_PAYMENT_ID", "paymentId must be positive");
        }

        PaymentSnapshot initial = readOnlyTx.execute(status -> loadStatusSnapshot(userId, isAdmin, paymentId));
        if (initial == null) {
            throw new NotFoundException("PAYMENT_NOT_FOUND", "Payment not found");
        }

        // If still PENDING on Stripe, perform an authoritative server-side PaymentIntent retrieval so
        // confirmation works even when local webhook delivery lags briefly.
        if (initial.response().paymentStatus() == PaymentStatus.PENDING
                && initial.response().providerCode() == PaymentProviderCode.STRIPE
                && StringUtils.hasText(initial.response().paymentIntentId())
                && "STRIPE".equals(appProperties.payment().mode())) {
            try {
                StripeIntentSnapshot remote = stripeGatewayClient.retrievePaymentIntent(initial.response().paymentIntentId());
                if (remote != null && "succeeded".equalsIgnoreCase(remote.status())) {
                    SettlementTxResult res = readCommittedTx.execute(status ->
                            reconcileSucceededIntentInTransaction(
                                    initial.response().bookingId(),
                                    remote,
                                    null,
                                    null
                            ));
                    if (res != null) {
                        postSettlementSideEffects(res);
                    }
                    return readOnlyTx.execute(status -> loadStatusSnapshot(userId, isAdmin, paymentId).response());
                }
            } catch (RuntimeException ex) {
                log.debug("Server-side Stripe status check deferred for paymentId={}: {}", paymentId, ex.getMessage());
            }
        }

        return initial.response();
    }

    public StripeWebhookAckResponse handleWebhook(byte[] rawBody, String signatureHeader) {
        requireStripeModeEnabled();

        VerifiedWebhookEvent event;
        try {
            event = stripeGatewayClient.verifyWebhookEvent(rawBody, signatureHeader);
        } catch (ForbiddenException ex) {
            log.warn("Rejected Stripe webhook: {}", ex.getCode());
            recordRejectionAudit(ex.getCode(), null, Map.of("reason", ex.getMessage()));
            throw ex;
        }

        if (event == null || !StringUtils.hasText(event.id()) || !StringUtils.hasText(event.type())) {
            throw new BadRequestException("INVALID_STRIPE_EVENT", "Verified Stripe event is missing id or type");
        }

        String eventType = event.type();
        if (eventType.startsWith("checkout.session.")) {
            return handleCheckoutSessionWebhook(event);
        }

        boolean isRelevant = "payment_intent.succeeded".equals(eventType)
                || "payment_intent.payment_failed".equals(eventType)
                || "payment_intent.canceled".equals(eventType);
        if (!isRelevant) {
            recordEventDedupeIfNew(event.id(), eventType, event.paymentIntentId(), "IGNORED");
            return new StripeWebhookAckResponse(true, false, "IGNORED", event.id());
        }

        if (!StringUtils.hasText(event.paymentIntentId())) {
            throw new BadRequestException("MISSING_PAYMENT_INTENT_ID", "Stripe webhook event is missing PaymentIntent id");
        }

        // Never trust webhook body alone: retrieve authoritative PaymentIntent state from Stripe server-to-server.
        StripeIntentSnapshot remote = stripeGatewayClient.retrievePaymentIntent(event.paymentIntentId());
        if (remote == null || !event.paymentIntentId().equals(remote.id())) {
            throw new ConflictException("STRIPE_REMOTE_MISMATCH", "Retrieved Stripe PaymentIntent did not match event");
        }

        Optional<Long> bookingIdOpt = readOnlyTx.execute(status ->
                paymentRepository.findByExternalPaymentIdWithBooking(remote.id())
                        .map(p -> p.getBooking().getId()));
        if (bookingIdOpt.isEmpty()) {
            recordEventDedupeIfNew(event.id(), eventType, remote.id(), "UNKNOWN_PAYMENT");
            return new StripeWebhookAckResponse(true, false, "UNKNOWN_PAYMENT", event.id());
        }

        long bookingId = bookingIdOpt.get();
        SettlementTxResult txResult = readCommittedTx.execute(status -> {
            int inserted = jdbcTemplate.update(
                    INSERT_WEBHOOK_EVENT_SQL,
                    event.id(),
                    eventType,
                    remote.id(),
                    "RECEIVED"
            );
            if (inserted == 0) {
                return SettlementTxResult.duplicate(event.id());
            }

            return switch (eventType) {
                case "payment_intent.succeeded" -> {
                    if (!"succeeded".equalsIgnoreCase(remote.status())) {
                        throw new ConflictException(
                                "STRIPE_STATUS_MISMATCH",
                                "Expected PaymentIntent status 'succeeded', got '" + remote.status() + "'"
                        );
                    }
                    yield reconcileSucceededIntentInTransaction(bookingId, remote, event.id(), eventType);
                }
                case "payment_intent.payment_failed" ->
                        handleNonSuccessWebhookInTransaction(bookingId, remote, event.id(), PaymentStatus.FAILED, BookingStatus.FAILED, "STRIPE_PAYMENT_FAILED");
                case "payment_intent.canceled" ->
                        handleNonSuccessWebhookInTransaction(bookingId, remote, event.id(), PaymentStatus.CANCELLED, BookingStatus.CANCELLED, "STRIPE_PAYMENT_CANCELED");
                default -> SettlementTxResult.ackOnly("IGNORED", event.id());
            };
        });

        if (txResult == null) {
            throw new IllegalStateException("Stripe webhook transaction returned null outcome");
        }

        postSettlementSideEffects(txResult);
        return new StripeWebhookAckResponse(true, txResult.duplicate(), txResult.outcome(), event.id());
    }

    private void postSettlementSideEffects(SettlementTxResult result) {
        if (result.cleanupRedis() && result.seatIds() != null) {
            cleanupRedisKeys(result.showId(), result.userId(), result.holdIdempotencyKey(), result.seatIds());
        }
        if (result.needsLateRefund() && result.paymentId() != null) {
            try {
                eventPublisher.publishEvent(new LateStripePaymentRefundEvent(
                        result.paymentId(),
                        "Automatic refund: payment received after seat hold expired"
                ));
            } catch (RuntimeException ex) {
                log.error("Automatic late-payment Stripe refund event failed for paymentId={}: {}",
                        result.paymentId(), ex.getMessage());
            }
        }
    }

    private SettlementTxResult reconcileSucceededIntentInTransaction(
            long bookingId,
            StripeIntentSnapshot remote,
            String eventId,
            String eventType
    ) {
        return reconcileSucceededIntentInTransaction(bookingId, remote, eventId, eventType, null, null);
    }

    private SettlementTxResult reconcileSucceededIntentInTransaction(
            long bookingId,
            StripeIntentSnapshot remote,
            String eventId,
            String eventType,
            Long knownPaymentId,
            String checkoutUrl
    ) {
        Instant dbNow = bookingRepository.selectDbNow();

        // Global lock order: bookings -> show_seats -> tickets -> payments -> refunds -> coupons
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new NotFoundException("BOOKING_NOT_FOUND", "Booking not found"));

        long showId = booking.getShow().getId();
        List<BookingSeat> bookingSeats = bookingSeatRepository.findAllByBookingIdOrderBySeatIdAsc(booking.getId());
        List<Long> seatIds = bookingSeats.stream().map(bs -> bs.getId().getSeatId()).toList();
        List<ShowSeat> lockedSeats = seatIds.isEmpty()
                ? List.of()
                : showSeatRepository.findLockedForUpdateWithSeatAndCategory(showId, seatIds);

        Payment payment = (knownPaymentId != null
                ? paymentRepository.findByIdForUpdate(knownPaymentId)
                : paymentRepository.findByExternalPaymentIdForUpdate(remote.id()))
                .orElseThrow(() -> new NotFoundException("PAYMENT_NOT_FOUND", "Payment not found for PaymentIntent"));
        if (knownPaymentId != null && !Objects.equals(payment.getBooking().getId(), bookingId)) {
            recordRejectionAudit("STRIPE_BOOKING_MISMATCH", bookingId, Map.of(
                    "eventId", String.valueOf(eventId),
                    "paymentId", payment.getId()
            ));
            throw new ConflictException("STRIPE_BOOKING_MISMATCH", "Checkout Session booking_id did not match payment");
        }
        // Attach PaymentIntent ID / Checkout URL in memory so fn_protect_successful_payment() sees a single PENDING -> terminal transition.
        if (StringUtils.hasText(remote.id()) && !StringUtils.hasText(payment.getExternalPaymentId())) {
            payment.attachExternalOrder(
                    remote.id(),
                    StringUtils.hasText(checkoutUrl) ? checkoutUrl : payment.getCheckoutUrl()
            );
        }

        long expectedBookingPaise = toExactPaise(booking.getTotalPrice());
        long expectedPaymentPaise = toExactPaise(payment.getAmount());
        if (remote.amountPaise() != expectedBookingPaise
                || remote.amountPaise() != expectedPaymentPaise
                || !EXPECTED_CURRENCY.equalsIgnoreCase(remote.currency())) {
            log.warn("Rejected Stripe amount/currency mismatch paymentId={} bookingId={} stripePaise={} expectedPaise={}",
                    payment.getId(), booking.getId(), remote.amountPaise(), expectedBookingPaise);
            recordRejectionAudit("STRIPE_AMOUNT_MISMATCH", booking.getId(), Map.of(
                    "eventId", String.valueOf(eventId),
                    "paymentId", payment.getId(),
                    "stripeAmountPaise", remote.amountPaise(),
                    "expectedBookingPaise", expectedBookingPaise,
                    "currency", String.valueOf(remote.currency())
            ));
            throw new BadRequestException("PAYMENT_AMOUNT_MISMATCH", "Stripe payment amount or currency does not match booking total");
        }

        if (payment.getPaymentStatus() == PaymentStatus.SUCCESS) {
            return SettlementTxResult.ackOnly("ALREADY_CONFIRMED", eventId);
        }
        if (payment.getPaymentStatus() == PaymentStatus.NEEDS_REFUND) {
            return SettlementTxResult.ackOnly("NEEDS_REFUND", eventId);
        }

        Coupon lockedCoupon = booking.getCoupon() != null
                ? couponRepository.findByCodeIgnoreCaseForUpdate(booking.getCoupon().getCode()).orElse(null)
                : null;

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
                payment.updateStripeMetadata("NEEDS_REFUND", eventId);
                paymentRepository.saveAndFlush(payment);
            }
            auditService.record(
                    ownerUserId,
                    "STRIPE_LATE_PAYMENT_NEEDS_REFUND",
                    "PAYMENT",
                    payment.getId(),
                    Map.of(
                            "bookingId", booking.getId(),
                            "bookingStatus", booking.getStatus().name(),
                            "holdActive", holdActive,
                            "anotherSuccessExists", anotherSuccessExists,
                            "eventId", String.valueOf(eventId),
                            "paymentIntentId", String.valueOf(remote.id())
                    )
            );
            return SettlementTxResult.needsRefund(payment.getId(), eventId);
        }

        payment.updateStripeMetadata("SUCCEEDED", eventId);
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
                "STRIPE_PAYMENT_CONFIRMED",
                "PAYMENT",
                payment.getId(),
                Map.of(
                        "bookingId", booking.getId(),
                        "paymentIntentId", String.valueOf(remote.id()),
                        "eventId", String.valueOf(eventId),
                        "eventType", String.valueOf(eventType)
                )
        );

        return SettlementTxResult.confirmed(
                eventId,
                showId,
                ownerUserId,
                booking.getIdempotencyKey(),
                seatIds
        );
    }

    private SettlementTxResult handleNonSuccessWebhookInTransaction(
            long bookingId,
            StripeIntentSnapshot remote,
            String eventId,
            PaymentStatus targetPaymentStatus,
            BookingStatus ignoredTargetBookingStatus,
            String auditAction
    ) {
        Instant dbNow = bookingRepository.selectDbNow();
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new NotFoundException("BOOKING_NOT_FOUND", "Booking not found"));
        Payment payment = paymentRepository.findByExternalPaymentIdForUpdate(remote.id())
                .orElseThrow(() -> new NotFoundException("PAYMENT_NOT_FOUND", "Payment not found"));

        if (payment.getPaymentStatus() != PaymentStatus.PENDING) {
            return SettlementTxResult.ackOnly("ALREADY_TERMINAL", eventId);
        }

        // Keep HOLD booking active so user can retry with another card until the 10-minute hold expires.
        payment.markOutcome(targetPaymentStatus, null);
        payment.updateStripeMetadata(targetPaymentStatus.name(), eventId);
        paymentRepository.saveAndFlush(payment);

        auditService.record(
                booking.getUser().getId(),
                auditAction,
                "PAYMENT",
                payment.getId(),
                Map.of(
                        "bookingId", booking.getId(),
                        "paymentIntentId", String.valueOf(remote.id()),
                        "eventId", String.valueOf(eventId),
                        "status", targetPaymentStatus.name()
                )
        );

        // Mark status history only if booking was cancelled/expired separately; keep HOLD intact for retry.
        if (booking.getStatus() == BookingStatus.HOLD && targetPaymentStatus == PaymentStatus.FAILED) {
            bookingStatusHistoryRepository.saveAndFlush(new BookingStatusHistory(
                    booking,
                    BookingStatus.HOLD.name(),
                    BookingStatus.HOLD.name(),
                    "Stripe card payment failed; hold retained for retry",
                    dbNow
            ));
        }

        return SettlementTxResult.ackOnly(targetPaymentStatus.name(), eventId);
    }

    private sealed interface PreparedIntent permits PreparedIntent.HoldExpired, PreparedIntent.Ready {
        record HoldExpired(
                long showId,
                long userId,
                UUID holdIdempotencyKey,
                List<Long> releasedSeatIds,
                String staleIntentId
        ) implements PreparedIntent {
        }

        record Ready(
                long bookingId,
                String bookingReference,
                long attemptNumber,
                BigDecimal totalAmount,
                long amountPaise,
                List<String> supersededIntentIds
        ) implements PreparedIntent {
        }
    }

    private PreparedIntent prepareBookingForIntent(long userId, CreateStripeIntentRequest request) {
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
                List<Payment> stalePending = paymentRepository.findPendingStripeByBookingIdOrderByCreatedAtDesc(booking.getId());
                String staleIntentId = stalePending.isEmpty() ? null : stalePending.getFirst().getExternalPaymentId();
                return new PreparedIntent.HoldExpired(showId, userId, booking.getIdempotencyKey(), List.copyOf(releasedSeatIds), staleIntentId);
            }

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
                        "ZERO_AMOUNT_STRIPE_UNSUPPORTED",
                        "Stripe card checkout requires an amount greater than 0.00 INR"
                );
            }

            List<Payment> priorPending = paymentRepository.findPendingStripeByBookingIdOrderByCreatedAtDesc(booking.getId());
            List<String> supersededIds = new ArrayList<>();
            for (Payment pending : priorPending) {
                pending.markOutcome(PaymentStatus.CANCELLED, null);
                paymentRepository.saveAndFlush(pending);
                if (StringUtils.hasText(pending.getExternalPaymentId())) {
                    supersededIds.add(pending.getExternalPaymentId());
                }
            }

            long attemptNumber = paymentRepository.countByBookingIdAndProviderCode(booking.getId(), PaymentProviderCode.STRIPE) + 1;
            return new PreparedIntent.Ready(
                    booking.getId(),
                    booking.getBookingReference(),
                    attemptNumber,
                    booking.getTotalPrice().setScale(2, RoundingMode.HALF_UP),
                    amountPaise,
                    supersededIds
            );
        });
    }

    private CreateStripeIntentResponse persistCreatedIntent(
            long userId,
            UUID idempotencyKey,
            long bookingId,
            StripeIntentSnapshot intent
    ) {
        Optional<Payment> replayOpt = paymentRepository.findByIdempotencyKeyWithBooking(idempotencyKey);
        if (replayOpt.isPresent()) {
            return buildCreateReplayResponse(replayOpt.get(), userId, bookingId, intent.clientSecret());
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
        if (bookingPaise != intent.amountPaise()) {
            throw new ConflictException("BOOKING_AMOUNT_CHANGED", "Booking amount changed while initializing payment");
        }

        String transactionRef = "STR-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(Locale.ROOT);
        Payment payment = new Payment(
                booking,
                idempotencyKey,
                PaymentMode.STRIPE,
                PaymentProviderCode.STRIPE,
                booking.getTotalPrice(),
                PaymentMethod.CARD,
                transactionRef,
                dbNow
        );
        payment.attachExternalOrder(intent.id(), null);
        payment.updateStripeMetadata("PENDING", null);
        payment = settlementSteps.insertPendingPayment(payment);

        return new CreateStripeIntentResponse(
                payment.getId(),
                booking.getId(),
                booking.getBookingReference(),
                intent.id(),
                intent.clientSecret(),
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

    private CreateStripeIntentResponse findCreateReplay(UUID idempotencyKey, long userId, long requestedBookingId) {
        return readOnlyTx.execute(status -> paymentRepository.findByIdempotencyKeyWithBooking(idempotencyKey)
                .map(p -> {
                    String clientSecret = null;
                    if (StringUtils.hasText(p.getExternalPaymentId()) && p.getPaymentStatus() == PaymentStatus.PENDING) {
                        StripeIntentSnapshot remote = stripeGatewayClient.retrievePaymentIntent(p.getExternalPaymentId());
                        clientSecret = remote != null ? remote.clientSecret() : null;
                    }
                    return buildCreateReplayResponse(p, userId, requestedBookingId, clientSecret);
                })
                .orElse(null));
    }

    private static CreateStripeIntentResponse buildCreateReplayResponse(
            Payment payment,
            long userId,
            long requestedBookingId,
            String clientSecret
    ) {
        Booking booking = payment.getBooking();
        if (!booking.getId().equals(requestedBookingId) || !booking.getUser().getId().equals(userId)) {
            throw new ConflictException(
                    "IDEMPOTENCY_KEY_REUSED",
                    "Idempotency-Key was already used for a different booking or user"
            );
        }
        return new CreateStripeIntentResponse(
                payment.getId(),
                booking.getId(),
                booking.getBookingReference(),
                payment.getExternalPaymentId(),
                clientSecret,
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

    public CreateStripeCheckoutSessionResponse createCheckoutSession(
            long userId,
            String idempotencyKeyHeader,
            CreateStripeCheckoutSessionRequest request
    ) {
        requireStripeModeEnabled();
        UUID idempotencyKey = idempotencyKeyValidator.requireUuid(idempotencyKeyHeader);

        CreateStripeCheckoutSessionResponse replay = readOnlyTx.execute(status ->
                paymentRepository.findByIdempotencyKeyWithBooking(idempotencyKey)
                        .map(p -> {
                            Booking b = p.getBooking();
                            if (!b.getId().equals(request.bookingId()) || !b.getUser().getId().equals(userId)) {
                                throw new ConflictException("IDEMPOTENCY_KEY_REUSED",
                                        "Idempotency-Key was already used for a different booking or user");
                            }
                            return new CreateStripeCheckoutSessionResponse(
                                    p.getId(), b.getId(), b.getBookingReference(),
                                    extractSessionIdFromUrl(p.getCheckoutUrl()),
                                    p.getCheckoutUrl(), p.getAmount(), toExactPaise(p.getAmount()),
                                    EXPECTED_CURRENCY, p.getPaymentStatus(), p.getPaymentMode(),
                                    p.getProviderCode(), b.getStatus(), p.getTransactionRef(),
                                    b.getHoldExpiresAt(), p.getCreatedAt()
                            );
                        }).orElse(null));
        if (replay != null) {
            return replay;
        }

        // Reuse the same strict ownership/hold/pricing preparation transaction as PaymentIntents.
        CreateStripeIntentRequest intentReq = new CreateStripeIntentRequest(
                request.bookingId(), request.couponCode(), request.deliveryMode()
        );
        PreparedIntent prepared = prepareBookingForIntent(userId, intentReq);
        if (prepared instanceof PreparedIntent.HoldExpired expired) {
            cleanupRedisKeys(expired.showId(), expired.userId(), expired.holdIdempotencyKey(), expired.releasedSeatIds());
            if (expired.staleIntentId() != null) {
                stripeGatewayClient.cancelPaymentIntentQuietly(expired.staleIntentId());
            }
            throw new ConflictException("BOOKING_EXPIRED", "Your 10-minute seat hold expired. Please select seats again.");
        }

        PreparedIntent.Ready ready = (PreparedIntent.Ready) prepared;
        for (String staleId : ready.supersededIntentIds()) {
            if (staleId != null && staleId.startsWith("cs_")) {
                stripeGatewayClient.expireCheckoutSessionQuietly(staleId);
            } else {
                stripeGatewayClient.cancelPaymentIntentQuietly(staleId);
            }
        }

        String origin = resolveSafeReturnOrigin(request.returnBaseUrl());
        String successUrl = origin + "/bookings/" + ready.bookingId() + "/confirmation?session_id={CHECKOUT_SESSION_ID}";
        String cancelUrl = origin + "/payment/" + ready.bookingId() + "?cancelled=1";

        // Stripe Checkout requires expires_at >= 30 minutes from now; our 10-min hold expiry calls Session.expire().
        long expiresAtEpoch = Instant.now().plusSeconds(1800).getEpochSecond();

        Map<String, String> metadata = new LinkedHashMap<>();
        metadata.put("booking_id", String.valueOf(ready.bookingId()));
        metadata.put("booking_reference", ready.bookingReference());
        metadata.put("idempotency_key", idempotencyKey.toString());
        metadata.put("user_id", String.valueOf(userId));
        metadata.put("payment_mode", "STRIPE");

        String customerEmail = readOnlyTx.execute(status ->
                bookingRepository.findById(ready.bookingId()).map(b -> b.getUser().getEmail()).orElse(null));

        // Create Checkout Session first so we can INSERT the PENDING payment row once with checkout_url attached
        // (avoids a PENDING -> PENDING UPDATE blocked by fn_protect_successful_payment()).
        StripeCheckoutSessionSnapshot session = stripeGatewayClient.createCheckoutSession(
                new CreateCheckoutSessionCommand(
                        ready.amountPaise(),
                        EXPECTED_CURRENCY,
                        "CinePulse Booking " + ready.bookingReference(),
                        "Movie ticket booking (" + ready.bookingReference() + ")",
                        customerEmail,
                        successUrl,
                        cancelUrl,
                        idempotencyKey.toString(),
                        expiresAtEpoch,
                        metadata
                )
        );

        Payment insertedPayment;
        try {
            insertedPayment = readCommittedTx.execute(status -> {
                Instant dbNow = bookingRepository.selectDbNow();
                Booking b = bookingRepository.findByIdForUpdate(ready.bookingId())
                        .orElseThrow(() -> new NotFoundException("BOOKING_NOT_FOUND", "Booking not found"));
                if (!b.getUser().getId().equals(userId)) {
                    throw new ForbiddenException("BOOKING_FORBIDDEN", "You do not own this booking");
                }
                if (b.getStatus() != BookingStatus.HOLD) {
                    throw new ConflictException("HOLD_EXPIRED", "Seat hold is no longer active");
                }
                String txRef = "STR-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(Locale.ROOT);
                Payment p = new Payment(
                        b, idempotencyKey, PaymentMode.STRIPE, PaymentProviderCode.STRIPE,
                        b.getTotalPrice(), PaymentMethod.CARD, txRef, dbNow
                );
                p.attachExternalOrder(session.paymentIntentId(), session.url());
                p.updateStripeMetadata("PENDING", null);
                return settlementSteps.insertPendingPayment(p);
            });
        } catch (DataIntegrityViolationException ex) {
            CreateStripeCheckoutSessionResponse concurrentReplay = readOnlyTx.execute(status ->
                    paymentRepository.findByIdempotencyKeyWithBooking(idempotencyKey)
                            .map(p -> {
                                Booking b = p.getBooking();
                                if (!b.getUser().getId().equals(userId) || !b.getId().equals(request.bookingId())) {
                                    throw new ConflictException("IDEMPOTENCY_KEY_REUSED",
                                            "Idempotency-Key was already used for a different booking or user");
                                }
                                return new CreateStripeCheckoutSessionResponse(
                                        p.getId(), b.getId(), b.getBookingReference(),
                                        extractSessionIdFromUrl(p.getCheckoutUrl()),
                                        p.getCheckoutUrl(), p.getAmount(), toExactPaise(p.getAmount()),
                                        EXPECTED_CURRENCY, p.getPaymentStatus(), p.getPaymentMode(),
                                        p.getProviderCode(), b.getStatus(), p.getTransactionRef(),
                                        b.getHoldExpiresAt(), p.getCreatedAt()
                                );
                            }).orElse(null));
            if (concurrentReplay != null) {
                return concurrentReplay;
            }
            stripeGatewayClient.expireCheckoutSessionQuietly(session.id());
            throw ex;
        } catch (RuntimeException ex) {
            stripeGatewayClient.expireCheckoutSessionQuietly(session.id());
            throw ex;
        }
        if (insertedPayment == null) {
            stripeGatewayClient.expireCheckoutSessionQuietly(session.id());
            throw new IllegalStateException("Failed to create pending payment for Checkout Session");
        }

        Booking bookingRef = readOnlyTx.execute(status -> bookingRepository.findById(ready.bookingId()).orElse(null));
        return new CreateStripeCheckoutSessionResponse(
                insertedPayment.getId(),
                ready.bookingId(),
                ready.bookingReference(),
                session.id(),
                session.url(),
                insertedPayment.getAmount(),
                ready.amountPaise(),
                EXPECTED_CURRENCY,
                insertedPayment.getPaymentStatus(),
                insertedPayment.getPaymentMode(),
                insertedPayment.getProviderCode(),
                bookingRef != null ? bookingRef.getStatus() : BookingStatus.HOLD,
                insertedPayment.getTransactionRef(),
                bookingRef != null ? bookingRef.getHoldExpiresAt() : null,
                insertedPayment.getCreatedAt()
        );
    }

    private StripeWebhookAckResponse handleCheckoutSessionWebhook(VerifiedWebhookEvent event) {
        String eventType = event.type();
        boolean isRelevant = "checkout.session.completed".equals(eventType)
                || "checkout.session.async_payment_succeeded".equals(eventType)
                || "checkout.session.async_payment_failed".equals(eventType)
                || "checkout.session.expired".equals(eventType);
        if (!isRelevant) {
            recordEventDedupeIfNew(event.id(), eventType, event.checkoutSessionId(), "IGNORED");
            return new StripeWebhookAckResponse(true, false, "IGNORED", event.id());
        }

        if (!StringUtils.hasText(event.checkoutSessionId())) {
            throw new BadRequestException("MISSING_CHECKOUT_SESSION_ID", "Stripe webhook event is missing Checkout Session id");
        }

        // Never trust webhook body alone: retrieve authoritative Checkout Session state from Stripe.
        StripeCheckoutSessionSnapshot session = stripeGatewayClient.retrieveCheckoutSession(event.checkoutSessionId());
        if (session == null || !event.checkoutSessionId().equals(session.id())) {
            throw new ConflictException("STRIPE_REMOTE_MISMATCH", "Retrieved Stripe Checkout Session did not match event");
        }

        String bookingIdMeta = session.metadata() != null ? session.metadata().get("booking_id") : null;
        String paymentIdMeta = session.metadata() != null ? session.metadata().get("payment_id") : null;
        String idemKeyMeta = session.metadata() != null ? session.metadata().get("idempotency_key") : null;
        if (!StringUtils.hasText(bookingIdMeta) || (!StringUtils.hasText(paymentIdMeta) && !StringUtils.hasText(idemKeyMeta))) {
            recordEventDedupeIfNew(event.id(), eventType, session.id(), "UNKNOWN_PAYMENT");
            return new StripeWebhookAckResponse(true, false, "UNKNOWN_PAYMENT", event.id());
        }

        final long bookingId;
        final Long resolvedPaymentId;
        try {
            bookingId = Long.parseLong(bookingIdMeta.trim());
            if (StringUtils.hasText(paymentIdMeta)) {
                resolvedPaymentId = Long.parseLong(paymentIdMeta.trim());
            } else {
                UUID idemUuid = UUID.fromString(idemKeyMeta.trim());
                resolvedPaymentId = readOnlyTx.execute(status ->
                        paymentRepository.findByIdempotencyKeyWithBooking(idemUuid)
                                .map(Payment::getId)
                                .orElse(null));
            }
        } catch (IllegalArgumentException ex) {
            recordEventDedupeIfNew(event.id(), eventType, session.id(), "INVALID_METADATA");
            return new StripeWebhookAckResponse(true, false, "INVALID_METADATA", event.id());
        }
        if (resolvedPaymentId == null) {
            recordEventDedupeIfNew(event.id(), eventType, session.id(), "UNKNOWN_PAYMENT");
            return new StripeWebhookAckResponse(true, false, "UNKNOWN_PAYMENT", event.id());
        }
        final long paymentId = resolvedPaymentId;

        SettlementTxResult txResult = readCommittedTx.execute(status -> {
            int inserted = jdbcTemplate.update(
                    INSERT_WEBHOOK_EVENT_SQL,
                    event.id(),
                    eventType,
                    StringUtils.hasText(session.paymentIntentId()) ? session.paymentIntentId() : null,
                    "RECEIVED"
            );
            if (inserted == 0) {
                return SettlementTxResult.duplicate(event.id());
            }

            return switch (eventType) {
                case "checkout.session.completed", "checkout.session.async_payment_succeeded" -> {
                    if (!"paid".equalsIgnoreCase(session.paymentStatus())) {
                        yield SettlementTxResult.ackOnly("AWAITING_PAYMENT", event.id());
                    }
                    // Lock booking -> show_seats -> payment inside reconcileSucceededIntentInTransaction and
                    // attach PaymentIntent ID atomically during PENDING -> SUCCESS/NEEDS_REFUND.
                    StripeIntentSnapshot asIntent = new StripeIntentSnapshot(
                            session.paymentIntentId(),
                            null,
                            "succeeded",
                            session.amountTotalPaise(),
                            session.currency(),
                            null
                    );
                    yield reconcileSucceededIntentInTransaction(bookingId, asIntent, event.id(), eventType, paymentId, session.url());
                }
                case "checkout.session.async_payment_failed" ->
                        handleCheckoutNonSuccessInTransaction(bookingId, paymentId, session, event.id(), PaymentStatus.FAILED, "STRIPE_CHECKOUT_FAILED");
                case "checkout.session.expired" ->
                        handleCheckoutNonSuccessInTransaction(bookingId, paymentId, session, event.id(), PaymentStatus.CANCELLED, "STRIPE_CHECKOUT_EXPIRED");
                default -> SettlementTxResult.ackOnly("IGNORED", event.id());
            };
        });

        if (txResult == null) {
            throw new IllegalStateException("Stripe Checkout webhook transaction returned null outcome");
        }
        postSettlementSideEffects(txResult);
        return new StripeWebhookAckResponse(true, txResult.duplicate(), txResult.outcome(), event.id());
    }

    private SettlementTxResult handleCheckoutNonSuccessInTransaction(
            long bookingId,
            long paymentId,
            StripeCheckoutSessionSnapshot session,
            String eventId,
            PaymentStatus targetStatus,
            String auditAction
    ) {
        Instant dbNow = bookingRepository.selectDbNow();
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new NotFoundException("BOOKING_NOT_FOUND", "Booking not found"));
        Payment payment = paymentRepository.findByIdForUpdate(paymentId)
                .orElseThrow(() -> new NotFoundException("PAYMENT_NOT_FOUND", "Payment not found"));
        if (!Objects.equals(payment.getBooking().getId(), bookingId)) {
            return SettlementTxResult.ackOnly("BOOKING_MISMATCH", eventId);
        }
        if (payment.getPaymentStatus() != PaymentStatus.PENDING) {
            return SettlementTxResult.ackOnly("ALREADY_TERMINAL", eventId);
        }
        if (StringUtils.hasText(session.paymentIntentId()) && !StringUtils.hasText(payment.getExternalPaymentId())) {
            payment.attachExternalOrder(session.paymentIntentId(), session.url());
        }
        payment.markOutcome(targetStatus, null);
        payment.updateStripeMetadata(targetStatus.name(), eventId);
        paymentRepository.saveAndFlush(payment);

        auditService.record(
                booking.getUser().getId(),
                auditAction,
                "PAYMENT",
                payment.getId(),
                Map.of(
                        "bookingId", booking.getId(),
                        "sessionId", session.id(),
                        "eventId", String.valueOf(eventId),
                        "status", targetStatus.name()
                )
        );
        if (booking.getStatus() == BookingStatus.HOLD && targetStatus == PaymentStatus.FAILED) {
            bookingStatusHistoryRepository.saveAndFlush(new BookingStatusHistory(
                    booking, BookingStatus.HOLD.name(), BookingStatus.HOLD.name(),
                    "Stripe Checkout payment failed; hold retained for retry", dbNow
            ));
        }
        return SettlementTxResult.ackOnly(targetStatus.name(), eventId);
    }

    private String resolveSafeReturnOrigin(String requestedBaseUrl) {
        List<String> allowed = appProperties.security().corsAllowedOrigins();
        if (StringUtils.hasText(requestedBaseUrl)) {
            String trimmed = requestedBaseUrl.trim().replaceAll("/+$", "");
            if (allowed != null) {
                for (String origin : allowed) {
                    if (origin != null && origin.trim().replaceAll("/+$", "").equalsIgnoreCase(trimmed)) {
                        return trimmed;
                    }
                }
            }
        }
        if (allowed != null) {
            for (String origin : allowed) {
                if (origin != null && origin.trim().startsWith("https://") && !origin.contains("localhost")) {
                    return origin.trim().replaceAll("/+$", "");
                }
            }
            if (!allowed.isEmpty()) {
                return allowed.getFirst().trim().replaceAll("/+$", "");
            }
        }
        return "http://localhost:5173";
    }

    static String extractSessionIdFromUrl(String checkoutUrl) {
        if (!StringUtils.hasText(checkoutUrl)) {
            return null;
        }
        int idx = checkoutUrl.indexOf("cs_");
        if (idx < 0) {
            return null;
        }
        int end = idx;
        while (end < checkoutUrl.length()) {
            char c = checkoutUrl.charAt(end);
            if (Character.isLetterOrDigit(c) || c == '_') {
                end++;
            } else {
                break;
            }
        }
        return end > idx + 3 ? checkoutUrl.substring(idx, end) : null;
    }

    private record PaymentSnapshot(StripePaymentStatusResponse response) {
    }

    private PaymentSnapshot loadStatusSnapshot(long userId, boolean isAdmin, long paymentId) {
        Payment payment = paymentRepository.findByIdWithBookingAndUser(paymentId)
                .orElseThrow(() -> new NotFoundException("PAYMENT_NOT_FOUND", "Payment not found"));
        Booking booking = payment.getBooking();
        if (!isAdmin && !booking.getUser().getId().equals(userId)) {
            throw new ForbiddenException("PAYMENT_FORBIDDEN", "You do not have access to this payment");
        }
        String ticketCode = payment.getPaymentStatus() == PaymentStatus.SUCCESS
                ? ticketRepository.findByBookingId(booking.getId()).map(Ticket::getTicketCode).orElse(null)
                : null;
        return new PaymentSnapshot(new StripePaymentStatusResponse(
                payment.getId(),
                booking.getId(),
                booking.getBookingReference(),
                booking.getStatus(),
                payment.getPaymentStatus(),
                payment.getPaymentMode(),
                payment.getProviderCode(),
                payment.getExternalPaymentId(),
                payment.getSettlementState(),
                payment.getAmount(),
                payment.getTransactionRef(),
                payment.getCreatedAt(),
                payment.getPaidAt(),
                ticketCode
        ));
    }

    private record SettlementTxResult(
            boolean duplicate,
            String outcome,
            String eventId,
            boolean cleanupRedis,
            long showId,
            long userId,
            UUID holdIdempotencyKey,
            List<Long> seatIds,
            boolean needsLateRefund,
            Long paymentId
    ) {
        static SettlementTxResult duplicate(String eventId) {
            return new SettlementTxResult(true, "DUPLICATE_EVENT", eventId, false, 0L, 0L, null, null, false, null);
        }

        static SettlementTxResult ackOnly(String outcome, String eventId) {
            return new SettlementTxResult(false, outcome, eventId, false, 0L, 0L, null, null, false, null);
        }

        static SettlementTxResult needsRefund(long paymentId, String eventId) {
            return new SettlementTxResult(false, "NEEDS_REFUND", eventId, false, 0L, 0L, null, null, true, paymentId);
        }

        static SettlementTxResult confirmed(
                String eventId,
                long showId,
                long userId,
                UUID holdIdempotencyKey,
                List<Long> seatIds
        ) {
            return new SettlementTxResult(false, "CONFIRMED", eventId, true, showId, userId, holdIdempotencyKey, seatIds, false, null);
        }
    }

    private void recordEventDedupeIfNew(String eventId, String eventType, String paymentIntentId, String outcome) {
        try {
            readCommittedTx.executeWithoutResult(status ->
                    jdbcTemplate.update(INSERT_WEBHOOK_EVENT_SQL, eventId, eventType, paymentIntentId, outcome));
        } catch (RuntimeException ex) {
            log.warn("Failed to record Stripe webhook event {} outcome={}: {}", eventId, outcome, ex.getMessage());
        }
    }

    private void recordRejectionAudit(String action, Long entityId, Map<String, Object> details) {
        try {
            auditService.record(null, action, "PAYMENT", entityId, details);
        } catch (RuntimeException ex) {
            log.warn("Audit record skipped for {}: {}", action, ex.getMessage());
        }
    }

    private void requireStripeModeEnabled() {
        if (!"STRIPE".equals(appProperties.payment().mode())) {
            throw new ConflictException("STRIPE_DISABLED", "Stripe payments are not enabled (PAYMENT_MODE != STRIPE)");
        }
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

    private static long toExactPaise(BigDecimal inrAmount) {
        if (inrAmount == null) {
            return 0L;
        }
        return inrAmount.setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact();
    }
}
