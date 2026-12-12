package com.cinepulse.payment;

import com.cinepulse.booking.Booking;
import com.cinepulse.booking.BookingRepository;
import com.cinepulse.booking.BookingSeat;
import com.cinepulse.booking.BookingSeatRepository;
import com.cinepulse.booking.BookingStatus;
import com.cinepulse.booking.BookingStatusHistory;
import com.cinepulse.booking.BookingStatusHistoryRepository;
import com.cinepulse.booking.RedisSeatLockService;
import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.ConflictException;
import com.cinepulse.common.ForbiddenException;
import com.cinepulse.common.IdempotencyKeyValidator;
import com.cinepulse.common.NotFoundException;
import com.cinepulse.common.PaymentMode;
import com.cinepulse.common.RedisKeys;
import com.cinepulse.common.TicketDeliveryMode;
import com.cinepulse.common.WhatsAppMode;
import com.cinepulse.config.AppProperties;
import com.cinepulse.coupon.Coupon;
import com.cinepulse.coupon.CouponRepository;
import com.cinepulse.coupon.CouponService;
import com.cinepulse.coupon.CouponService.CouponDiscountComputation;
import com.cinepulse.food.FoodService;
import com.cinepulse.notification.BookingNotificationOutbox;
import com.cinepulse.notification.BookingNotificationOutbox.OutboxResult;
import com.cinepulse.notification.Notification;
import com.cinepulse.notification.NotificationRepository;
import com.cinepulse.notification.NotificationStatus;
import com.cinepulse.payment.PaymentDtos.PaymentStatusDto;
import com.cinepulse.payment.PaymentDtos.SimulatePaymentRequest;
import com.cinepulse.payment.PaymentDtos.SimulatePaymentResponse;
import com.cinepulse.payment.PaymentDtos.SimulatedPaymentOutcome;
import com.cinepulse.payment.PaymentProvider.PaymentSettlementResult;
import com.cinepulse.pricing.PricingService;
import com.cinepulse.user.User;
import com.cinepulse.show.ShowSeat;
import com.cinepulse.show.ShowSeatRepository;
import com.cinepulse.show.ShowSeatStatus;
import com.cinepulse.ticket.QrTokenService;
import com.cinepulse.ticket.QrTokenService.GeneratedTicketToken;
import com.cinepulse.ticket.Ticket;
import com.cinepulse.ticket.TicketRepository;
import com.cinepulse.ticket.TicketStatus;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Authoritative checkout settlement service executing simulated payments strictly in global
 * PostgreSQL lock order ({@code bookings -> show_seats -> tickets -> payments -> refunds -> coupons})
 * and obeying the 10-step atomic confirmation sequence, idempotency replay rules, expired-hold
 * persistence, and post-commit Redis compare-and-delete cleanup.
 */
@Service
@Profile("!foundation-smoke")
public class PaymentService {

    private static final BigDecimal ZERO_MONEY = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    private final PaymentProvider paymentProvider;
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
    private final BookingNotificationOutbox bookingNotificationOutbox;
    private final PaymentSettlementSteps settlementSteps;
    private final NotificationRepository notificationRepository;
    private final RedisSeatLockService redisSeatLockService;
    private final IdempotencyKeyValidator idempotencyKeyValidator;
    private final AppProperties appProperties;
    private final FoodService foodService;
    private final TransactionTemplate readCommittedTx;
    private final TransactionTemplate readOnlyTx;

    public PaymentService(
            PaymentProvider paymentProvider,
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
            BookingNotificationOutbox bookingNotificationOutbox,
            PaymentSettlementSteps settlementSteps,
            NotificationRepository notificationRepository,
            RedisSeatLockService redisSeatLockService,
            IdempotencyKeyValidator idempotencyKeyValidator,
            AppProperties appProperties,
            PlatformTransactionManager transactionManager
    ) {
        this(paymentProvider, paymentRepository, bookingRepository, bookingSeatRepository,
                bookingStatusHistoryRepository, showSeatRepository, couponRepository, couponService,
                pricingService, qrTokenService, ticketRepository, bookingNotificationOutbox,
                settlementSteps, notificationRepository, redisSeatLockService, idempotencyKeyValidator,
                appProperties, transactionManager, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public PaymentService(
            PaymentProvider paymentProvider,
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
            BookingNotificationOutbox bookingNotificationOutbox,
            PaymentSettlementSteps settlementSteps,
            NotificationRepository notificationRepository,
            RedisSeatLockService redisSeatLockService,
            IdempotencyKeyValidator idempotencyKeyValidator,
            AppProperties appProperties,
            PlatformTransactionManager transactionManager,
            FoodService foodService
    ) {
        this.paymentProvider = paymentProvider;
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
        this.bookingNotificationOutbox = bookingNotificationOutbox;
        this.settlementSteps = settlementSteps;
        this.notificationRepository = notificationRepository;
        this.redisSeatLockService = redisSeatLockService;
        this.idempotencyKeyValidator = idempotencyKeyValidator;
        this.appProperties = appProperties;
        this.foodService = foodService;

        this.readCommittedTx = new TransactionTemplate(transactionManager);
        this.readCommittedTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);

        this.readOnlyTx = new TransactionTemplate(transactionManager);
        this.readOnlyTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.readOnlyTx.setReadOnly(true);
    }

    private sealed interface TxOutcome permits TxOutcome.Replay, TxOutcome.HoldExpired, TxOutcome.Completed {
        record Replay(SimulatePaymentResponse response) implements TxOutcome {
        }

        record HoldExpired(long showId, long userId, UUID holdIdempotencyKey, List<Long> releasedSeatIds)
                implements TxOutcome {
        }

        record Completed(
                SimulatePaymentResponse response,
                long showId,
                long userId,
                UUID holdIdempotencyKey,
                List<Long> releasedSeatIds
        ) implements TxOutcome {
        }
    }

    /**
     * Simulates checkout payment settlement with idempotency, global lock ordering,
     * server-side pricing/coupon redemption, atomic 10-step confirmation, and Redis cleanup.
     */
    public SimulatePaymentResponse simulate(long userId, String idempotencyKeyHeader, SimulatePaymentRequest request) {
        UUID idempotencyKey = idempotencyKeyValidator.requireUuid(idempotencyKeyHeader);
        if (request == null || request.bookingId() == null || request.bookingId() <= 0) {
            throw new BadRequestException("INVALID_BOOKING_ID", "bookingId must be positive");
        }
        if (request.paymentMethod() == null) {
            throw new BadRequestException("INVALID_PAYMENT_METHOD", "paymentMethod is required");
        }
        if (request.simulateOutcome() == null) {
            throw new BadRequestException("INVALID_SIMULATE_OUTCOME", "simulateOutcome is required");
        }

        SimulatePaymentResponse existingReplay = findIdempotentReplay(idempotencyKey, userId, request.bookingId());
        if (existingReplay != null) {
            return existingReplay;
        }

        final TxOutcome outcome;
        try {
            outcome = readCommittedTx.execute(status ->
                    simulateInTransaction(userId, idempotencyKey, request)
            );
        } catch (DataIntegrityViolationException ex) {
            if (isPaymentIdempotencyViolation(ex)) {
                SimulatePaymentResponse concurrentReplay =
                        findIdempotentReplay(idempotencyKey, userId, request.bookingId());
                if (concurrentReplay != null) {
                    return concurrentReplay;
                }
            }
            if (isOneSuccessPaymentViolation(ex)) {
                throw new ConflictException(
                        "BOOKING_ALREADY_CONFIRMED",
                        "Booking already has a successful payment"
                );
            }
            throw ex;
        }

        if (outcome == null) {
            throw new IllegalStateException("Payment transaction returned null outcome");
        }

        return switch (outcome) {
            case TxOutcome.Replay replay -> replay.response();
            case TxOutcome.HoldExpired expired -> {
                cleanupRedisKeys(expired.showId(), expired.userId(), expired.holdIdempotencyKey(), expired.releasedSeatIds());
                throw new ConflictException("HOLD_EXPIRED", "Your seat hold has expired");
            }
            case TxOutcome.Completed completed -> {
                cleanupRedisKeys(
                        completed.showId(),
                        completed.userId(),
                        completed.holdIdempotencyKey(),
                        completed.releasedSeatIds()
                );
                yield completed.response();
            }
        };
    }

    /**
     * Fetches payment status for the booking owner or an administrator.
     */
    public PaymentStatusDto getPaymentStatus(long userId, boolean isAdmin, long paymentId) {
        if (paymentId <= 0) {
            throw new BadRequestException("INVALID_PAYMENT_ID", "paymentId must be positive");
        }
        return readOnlyTx.execute(status -> {
            Payment payment = paymentRepository.findByIdWithBookingAndUser(paymentId)
                    .orElseThrow(() -> new NotFoundException("PAYMENT_NOT_FOUND", "Payment not found"));
            if (!isAdmin && !payment.getBooking().getUser().getId().equals(userId)) {
                throw new ForbiddenException("PAYMENT_FORBIDDEN", "You do not have access to this payment");
            }
            return new PaymentStatusDto(
                    payment.getPaymentStatus(),
                    payment.getPaymentMode(),
                    payment.getProviderCode(),
                    payment.getCreatedAt(),
                    payment.getPaidAt(),
                    payment.getTransactionRef()
            );
        });
    }

    private TxOutcome simulateInTransaction(
            long userId,
            UUID idempotencyKey,
            SimulatePaymentRequest request
    ) {
        Instant dbNow = bookingRepository.selectDbNow();

        // Step 1a: Lock bookings row FIRST (global lock order step 1)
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

        // Re-check idempotency after acquiring booking row lock (handles concurrent same-key callers cleanly)
        Optional<Payment> lockedReplayOpt = paymentRepository.findByIdempotencyKeyWithBooking(idempotencyKey);
        if (lockedReplayOpt.isPresent()) {
            return new TxOutcome.Replay(validateAndBuildReplay(lockedReplayOpt.get(), userId, request.bookingId()));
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
                    "Booking is in " + booking.getStatus() + " status and cannot be settled"
            );
        }

        long showId = booking.getShow().getId();
        List<BookingSeat> bookingSeats = bookingSeatRepository.findAllByBookingIdOrderBySeatIdAsc(booking.getId());
        List<Long> seatIds = bookingSeats.stream().map(bs -> bs.getId().getSeatId()).toList();

        // Step 1b: Lock associated show_seats ascending (show_id, seat_id) (global lock order step 2)
        List<ShowSeat> lockedSeats = seatIds.isEmpty()
                ? List.of()
                : showSeatRepository.findLockedForUpdateWithSeatAndCategory(showId, seatIds);

        // Step 1c: Lock optional coupons row FOR UPDATE (global lock order step 6)
        boolean couponRequested = request.simulateOutcome() == SimulatedPaymentOutcome.SUCCESS
                && StringUtils.hasText(request.couponCode());
        Coupon lockedCoupon = null;
        if (couponRequested) {
            lockedCoupon = couponRepository.findByCodeIgnoreCaseForUpdate(request.couponCode().trim())
                    .orElseThrow(() -> new NotFoundException("COUPON_NOT_FOUND", "Coupon code not found"));
        }

        // Step (e): Validate active hold & seat ownership; persist EXPIRED cleanly if expired/broken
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
            return new TxOutcome.HoldExpired(showId, userId, booking.getIdempotencyKey(), List.copyOf(releasedSeatIds));
        }

        List<Long> lockedShowSeatIds = lockedSeats.stream().map(ShowSeat::getId).toList();

        if (request.simulateOutcome() == SimulatedPaymentOutcome.SUCCESS) {
            return executeAtomicSuccessSequence(
                    userId,
                    idempotencyKey,
                    request,
                    booking,
                    showId,
                    seatIds,
                    lockedShowSeatIds,
                    lockedCoupon,
                    dbNow
            );
        }

        return executeNonSuccessOutcome(
                userId,
                idempotencyKey,
                request,
                booking,
                showId,
                seatIds,
                lockedShowSeatIds,
                dbNow
        );
    }

    private TxOutcome.Completed executeAtomicSuccessSequence(
            long userId,
            UUID idempotencyKey,
            SimulatePaymentRequest request,
            Booking booking,
            long showId,
            List<Long> seatIds,
            List<Long> lockedShowSeatIds,
            Coupon lockedCoupon,
            Instant dbNow
    ) {
        // Step 2: Recompute financial totals while booking is still HOLD (quota NOT incremented yet)
        BigDecimal ticketSubtotal = booking.getTicketSubtotal();
        BigDecimal convenienceFee = pricingService.calculateConvenienceFee(
                ticketSubtotal,
                appProperties.booking().convenienceFeeRate(),
                appProperties.booking().convenienceFeeMaxInr()
        );
        BigDecimal appliedDiscount = ZERO_MONEY;
        if (lockedCoupon != null) {
            CouponDiscountComputation comp = couponService.validateAndComputeForSettlement(
                    lockedCoupon,
                    userId,
                    ticketSubtotal,
                    convenienceFee,
                    dbNow
            );
            appliedDiscount = comp.discountAmount();
            booking.applyCoupon(lockedCoupon, appliedDiscount, comp.finalTotal());
            bookingRepository.saveAndFlush(booking);
        } else if (booking.getCoupon() != null || booking.getDiscountAmount().signum() != 0) {
            BigDecimal recomputedTotal = pricingService.calculateTotalPrice(ticketSubtotal, convenienceFee, ZERO_MONEY);
            booking.clearCoupon(recomputedTotal);
            bookingRepository.saveAndFlush(booking);
        }

        // Step 3: Insert payments strictly PENDING (paid_at NULL, MOCK/MOCK_GATEWAY, amount = booking.total_price)
        PaymentSettlementResult settlement =
                paymentProvider.settle(SimulatedPaymentOutcome.SUCCESS, booking.getTotalPrice());
        Payment payment = new Payment(
                booking,
                idempotencyKey,
                PaymentMode.MOCK,
                settlement.providerCode(),
                booking.getTotalPrice(),
                request.paymentMethod(),
                settlement.transactionRef(),
                dbNow
        );
        payment = settlementSteps.insertPendingPayment(payment);

        // Step 4: Transition payment PENDING -> SUCCESS with paid_at = dbNow
        payment = settlementSteps.markPaymentSucceeded(payment, dbNow);

        // Step 5: Consume coupon atomically (used_count = used_count + 1 + coupon_usage insert)
        if (lockedCoupon != null) {
            settlementSteps.consumeCoupon(lockedCoupon, userId, booking.getId(), appliedDiscount, dbNow);
        }

        // Step 6: Transition booking HOLD -> CONFIRMED with confirmed_at (financials untouched)
        booking = settlementSteps.confirmBooking(booking, dbNow);
        if (foodService != null) {
            foodService.onBookingConfirmed(booking.getId(), userId);
        }

        // Step 7: Transition held show_seats HOLD -> BOOKED clearing held_by_user_id and hold_expires_at
        settlementSteps.bookShowSeats(lockedShowSeatIds);

        // Step 8: Insert ACTIVE ticket via QrTokenService strictly AFTER booking CONFIRMED & payment SUCCESS
        TicketDeliveryMode deliveryMode = resolveDeliveryMode(request.deliveryMode(), booking.getUser().getTicketMode());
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
        ticket = settlementSteps.insertActiveTicket(ticket);

        // Step 9: Append booking_status_history + insert IN_APP & WHATSAPP outbox notifications
        OutboxResult outboxResult = settlementSteps.writeConfirmationHistoryAndOutbox(booking, dbNow);

        // Step 10: Return completed payload so transaction commits atomically
        SimulatePaymentResponse response = new SimulatePaymentResponse(
                payment.getId(),
                booking.getId(),
                booking.getBookingReference(),
                booking.getStatus(),
                payment.getPaymentStatus(),
                payment.getPaymentMode(),
                payment.getProviderCode(),
                payment.getAmount(),
                payment.getTransactionRef(),
                payment.getCreatedAt(),
                payment.getPaidAt(),
                ticket.getTicketCode(),
                outboxResult.whatsappMode(),
                outboxResult.whatsappStatus(),
                true
        );

        return new TxOutcome.Completed(
                response,
                showId,
                userId,
                booking.getIdempotencyKey(),
                seatIds
        );
    }

    private TxOutcome.Completed executeNonSuccessOutcome(
            long userId,
            UUID idempotencyKey,
            SimulatePaymentRequest request,
            Booking booking,
            long showId,
            List<Long> seatIds,
            List<Long> lockedShowSeatIds,
            Instant dbNow
    ) {
        SimulatedPaymentOutcome outcome = request.simulateOutcome();
        PaymentSettlementResult settlement = paymentProvider.settle(outcome, booking.getTotalPrice());

        Payment payment = new Payment(
                booking,
                idempotencyKey,
                PaymentMode.MOCK,
                settlement.providerCode(),
                booking.getTotalPrice(),
                request.paymentMethod(),
                settlement.transactionRef(),
                dbNow
        );
        payment = paymentRepository.saveAndFlush(payment);

        payment.markOutcome(outcome.toPaymentStatus(), null);
        payment = paymentRepository.saveAndFlush(payment);

        switch (outcome) {
            case FAILED -> booking.markFailed();
            case CANCELLED -> booking.markCancelled(dbNow);
            case TIMED_OUT -> booking.markExpired();
            case SUCCESS -> throw new IllegalStateException("SUCCESS routed to non-success path");
        }
        booking = bookingRepository.saveAndFlush(booking);

        showSeatRepository.releaseHeldShowSeatsByIds(lockedShowSeatIds);

        bookingStatusHistoryRepository.saveAndFlush(new BookingStatusHistory(
                booking,
                BookingStatus.HOLD.name(),
                booking.getStatus().name(),
                "Mock payment " + outcome.name(),
                dbNow
        ));

        SimulatePaymentResponse response = new SimulatePaymentResponse(
                payment.getId(),
                booking.getId(),
                booking.getBookingReference(),
                booking.getStatus(),
                payment.getPaymentStatus(),
                payment.getPaymentMode(),
                payment.getProviderCode(),
                payment.getAmount(),
                payment.getTransactionRef(),
                payment.getCreatedAt(),
                null,
                null,
                resolveWhatsappMode(),
                null,
                true
        );

        return new TxOutcome.Completed(
                response,
                showId,
                userId,
                booking.getIdempotencyKey(),
                seatIds
        );
    }

    private SimulatePaymentResponse findIdempotentReplay(UUID idempotencyKey, long userId, long requestedBookingId) {
        return readOnlyTx.execute(status -> paymentRepository.findByIdempotencyKeyWithBooking(idempotencyKey)
                .map(payment -> validateAndBuildReplay(payment, userId, requestedBookingId))
                .orElse(null));
    }

    private SimulatePaymentResponse validateAndBuildReplay(Payment payment, long userId, long requestedBookingId) {
        Booking booking = payment.getBooking();
        if (!booking.getId().equals(requestedBookingId) || !booking.getUser().getId().equals(userId)) {
            throw new ConflictException(
                    "IDEMPOTENCY_KEY_REUSED",
                    "Idempotency-Key was already used for a different booking or user"
            );
        }

        String ticketCode = null;
        NotificationStatus notificationStatus = null;
        WhatsAppMode whatsappMode = resolveWhatsappMode();

        if (payment.getPaymentStatus() == PaymentStatus.SUCCESS) {
            ticketCode = ticketRepository.findByBookingId(booking.getId())
                    .map(Ticket::getTicketCode)
                    .orElse(null);
            Optional<Notification> waNotif = notificationRepository.findByIdempotencyKey(
                    "BOOKING_CONFIRMED:" + booking.getId() + ":WHATSAPP"
            );
            if (waNotif.isPresent()) {
                whatsappMode = waNotif.get().getDeliveryMode();
                notificationStatus = waNotif.get().getStatus();
            }
        }

        return new SimulatePaymentResponse(
                payment.getId(),
                booking.getId(),
                booking.getBookingReference(),
                booking.getStatus(),
                payment.getPaymentStatus(),
                payment.getPaymentMode(),
                payment.getProviderCode(),
                payment.getAmount(),
                payment.getTransactionRef(),
                payment.getCreatedAt(),
                payment.getPaidAt(),
                ticketCode,
                whatsappMode,
                notificationStatus,
                true
        );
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

    private static TicketDeliveryMode resolveDeliveryMode(
            TicketDeliveryMode requestedMode,
            TicketDeliveryMode userPreference
    ) {
        if (requestedMode != null) {
            return requestedMode;
        }
        return userPreference != null ? userPreference : TicketDeliveryMode.M_TICKET;
    }

    private WhatsAppMode resolveWhatsappMode() {
        String raw = appProperties.whatsapp().mode();
        return raw == null ? WhatsAppMode.MOCK : WhatsAppMode.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    }

    private static boolean isPaymentIdempotencyViolation(Throwable root) {
        return hasUniqueConstraint(root, "idempotency_key");
    }

    private static boolean isOneSuccessPaymentViolation(Throwable root) {
        return hasUniqueConstraint(root, "uq_one_success_payment_per_booking");
    }

    private static boolean hasUniqueConstraint(Throwable root, String needle) {
        Throwable current = root;
        while (current != null) {
            if (current instanceof SQLException sqlEx && "23505".equals(sqlEx.getSQLState())) {
                String msg = sqlEx.getMessage();
                if (msg != null && msg.toLowerCase(Locale.ROOT).contains(needle)) {
                    return true;
                }
            }
            current = current.getCause();
        }
        return false;
    }
}
