package com.cinepulse.admin;

import com.cinepulse.booking.Booking;
import com.cinepulse.booking.BookingRepository;
import com.cinepulse.booking.BookingSeat;
import com.cinepulse.booking.BookingSeatRepository;
import com.cinepulse.booking.BookingStatus;
import com.cinepulse.booking.BookingStatusHistory;
import com.cinepulse.booking.BookingStatusHistoryRepository;
import com.cinepulse.booking.RedisSeatLockService;
import com.cinepulse.common.RedisKeys;
import com.cinepulse.notification.BookingNotificationOutbox;
import com.cinepulse.payment.Payment;
import com.cinepulse.payment.PaymentRepository;
import com.cinepulse.refund.RefundDtos.CancellationRefundResult;
import com.cinepulse.refund.RefundService;
import com.cinepulse.show.ShowSeat;
import com.cinepulse.show.ShowSeatRepository;
import com.cinepulse.show.ShowSeatStatus;
import com.cinepulse.ticket.Ticket;
import com.cinepulse.ticket.TicketRepository;
import com.cinepulse.ticket.TicketStatus;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Isolated {@code REQUIRES_NEW} per-booking worker invoked by {@link ShowCancellationService}
 * so each booking settles independently under Section 9.2 lock ordering without rolling back
 * sibling bookings or the cancelled show header on an individual failure.
 */
@Service
@Profile("!foundation-smoke")
public class PerBookingShowCancellationExecutor {

    public enum ShowBookingCancelOutcome {
        HOLD_CANCELLED,
        CONFIRMED_REFUNDED,
        CONFIRMED_ZERO_AMOUNT,
        CONFIRMED_REFUND_FAILED,
        SKIPPED_USED_TICKET,
        ALREADY_TERMINAL
    }

    public record ExecutionResult(
            ShowBookingCancelOutcome outcome,
            Long showId,
            Long holdOwnerId,
            UUID holdIdempotencyKey,
            List<Long> holdReleasedSeatIds
    ) {
    }

    private final BookingRepository bookingRepository;
    private final BookingSeatRepository bookingSeatRepository;
    private final BookingStatusHistoryRepository bookingStatusHistoryRepository;
    private final ShowSeatRepository showSeatRepository;
    private final TicketRepository ticketRepository;
    private final PaymentRepository paymentRepository;
    private final RefundService refundService;
    private final BookingNotificationOutbox bookingNotificationOutbox;
    private final RedisSeatLockService redisSeatLockService;
    private final TransactionTemplate requiresNewTx;

    public PerBookingShowCancellationExecutor(
            BookingRepository bookingRepository,
            BookingSeatRepository bookingSeatRepository,
            BookingStatusHistoryRepository bookingStatusHistoryRepository,
            ShowSeatRepository showSeatRepository,
            TicketRepository ticketRepository,
            PaymentRepository paymentRepository,
            RefundService refundService,
            BookingNotificationOutbox bookingNotificationOutbox,
            RedisSeatLockService redisSeatLockService,
            PlatformTransactionManager transactionManager
    ) {
        this.bookingRepository = bookingRepository;
        this.bookingSeatRepository = bookingSeatRepository;
        this.bookingStatusHistoryRepository = bookingStatusHistoryRepository;
        this.showSeatRepository = showSeatRepository;
        this.ticketRepository = ticketRepository;
        this.paymentRepository = paymentRepository;
        this.refundService = refundService;
        this.bookingNotificationOutbox = bookingNotificationOutbox;
        this.redisSeatLockService = redisSeatLockService;

        this.requiresNewTx = new TransactionTemplate(transactionManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.requiresNewTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public ExecutionResult cancelOneBookingInNewTx(long actorAdminId, long showId, long bookingId) {
        ExecutionResult result = requiresNewTx.execute(txStatus ->
                executeLockedCancellation(actorAdminId, showId, bookingId)
        );
        if (result == null) {
            throw new IllegalStateException("Per-booking show cancellation returned null for booking " + bookingId);
        }
        if (result.outcome() == ShowBookingCancelOutcome.HOLD_CANCELLED
                && !result.holdReleasedSeatIds().isEmpty()) {
            String token = RedisKeys.holdValue(result.holdOwnerId(), result.holdIdempotencyKey());
            for (Long seatId : result.holdReleasedSeatIds()) {
                redisSeatLockService.compareAndDeleteQuietly(
                        RedisKeys.holdSeat(result.showId(), seatId),
                        token
                );
            }
        }
        return result;
    }

    private ExecutionResult executeLockedCancellation(long actorAdminId, long showId, long bookingId) {
        Instant dbNow = bookingRepository.selectDbNow();

        // Global lock order: 1. bookings
        Booking booking = bookingRepository.findByIdForUpdate(bookingId).orElse(null);
        if (booking == null
                || !booking.getShow().getId().equals(showId)
                || (booking.getStatus() != BookingStatus.HOLD && booking.getStatus() != BookingStatus.CONFIRMED)) {
            return new ExecutionResult(ShowBookingCancelOutcome.ALREADY_TERMINAL, showId, null, null, List.of());
        }

        List<BookingSeat> bookingSeats = bookingSeatRepository.findAllByBookingIdOrderBySeatIdAsc(bookingId);
        List<Long> seatIds = bookingSeats.stream().map(bs -> bs.getId().getSeatId()).toList();

        // Global lock order: 2. show_seats ascending
        List<ShowSeat> lockedSeats = seatIds.isEmpty()
                ? List.of()
                : showSeatRepository.findLockedForUpdateWithSeatAndCategory(showId, seatIds);

        if (booking.getStatus() == BookingStatus.HOLD) {
            long holdOwnerId = booking.getUser().getId();
            List<Long> showSeatIdsToRelease = new ArrayList<>();
            List<Long> releasedSeatIds = new ArrayList<>();
            for (ShowSeat ss : lockedSeats) {
                if (ss.getStatus() == ShowSeatStatus.HOLD && Objects.equals(ss.getHeldByUserId(), holdOwnerId)) {
                    showSeatIdsToRelease.add(ss.getId());
                    releasedSeatIds.add(ss.getSeat().getId());
                }
            }
            if (!showSeatIdsToRelease.isEmpty()) {
                showSeatRepository.releaseHeldShowSeatsByIds(showSeatIdsToRelease);
            }
            booking.markCancelled(dbNow);
            bookingRepository.saveAndFlush(booking);
            bookingStatusHistoryRepository.saveAndFlush(new BookingStatusHistory(
                    booking,
                    BookingStatus.HOLD.name(),
                    BookingStatus.CANCELLED.name(),
                    "Show cancelled by admin (" + actorAdminId + ")",
                    dbNow
            ));
            return new ExecutionResult(
                    ShowBookingCancelOutcome.HOLD_CANCELLED,
                    showId,
                    holdOwnerId,
                    booking.getIdempotencyKey(),
                    List.copyOf(releasedSeatIds)
            );
        }

        // Global lock order: 3. tickets -> 4. payments -> 5. refunds
        Ticket ticket = ticketRepository.findByBookingIdForUpdate(bookingId).orElse(null);
        Payment successPayment = paymentRepository.findSuccessByBookingIdForUpdate(bookingId).orElse(null);

        if (ticket == null) {
            throw new IllegalStateException("Confirmed booking " + bookingId + " is missing its ticket row");
        }
        if (ticket.getStatus() == TicketStatus.USED) {
            return new ExecutionResult(ShowBookingCancelOutcome.SKIPPED_USED_TICKET, showId, null, null, List.of());
        }
        if (ticket.getStatus() != TicketStatus.ACTIVE) {
            return new ExecutionResult(ShowBookingCancelOutcome.ALREADY_TERMINAL, showId, null, null, List.of());
        }

        CancellationRefundResult refundResult = refundService.executeFullRefundForCancellation(
                booking,
                successPayment,
                booking.getUser(),
                "Show cancelled by admin",
                dbNow
        );

        ticket.markVoided(dbNow);
        ticketRepository.saveAndFlush(ticket);

        List<Long> bookedShowSeatIds = lockedSeats.stream()
                .filter(ss -> ss.getStatus() == ShowSeatStatus.BOOKED)
                .map(ShowSeat::getId)
                .toList();
        if (!bookedShowSeatIds.isEmpty()) {
            showSeatRepository.releaseBookedShowSeatsByIds(bookedShowSeatIds);
        }

        booking.markCancelled(dbNow);
        bookingRepository.saveAndFlush(booking);
        bookingStatusHistoryRepository.saveAndFlush(new BookingStatusHistory(
                booking,
                BookingStatus.CONFIRMED.name(),
                BookingStatus.CANCELLED.name(),
                "Show cancelled by admin (" + actorAdminId + ")",
                dbNow
        ));
        bookingNotificationOutbox.writeBookingCancelledInAppOutbox(
                booking.getId(),
                refundResult.refundAmount(),
                refundResult.refundStatus(),
                dbNow
        );

        ShowBookingCancelOutcome outcome = switch (refundResult.refundStatus()) {
            case RefundService.NOT_APPLICABLE_ZERO_AMOUNT -> ShowBookingCancelOutcome.CONFIRMED_ZERO_AMOUNT;
            case "FAILED" -> ShowBookingCancelOutcome.CONFIRMED_REFUND_FAILED;
            default -> ShowBookingCancelOutcome.CONFIRMED_REFUNDED;
        };
        return new ExecutionResult(outcome, showId, null, null, List.of());
    }
}
