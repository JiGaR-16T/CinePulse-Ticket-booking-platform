package com.cinepulse.payment;

import com.cinepulse.booking.Booking;
import com.cinepulse.booking.BookingRepository;
import com.cinepulse.booking.BookingStatus;
import com.cinepulse.booking.BookingStatusHistory;
import com.cinepulse.booking.BookingStatusHistoryRepository;
import com.cinepulse.common.ConflictException;
import com.cinepulse.coupon.Coupon;
import com.cinepulse.coupon.CouponService;
import com.cinepulse.notification.BookingNotificationOutbox;
import com.cinepulse.notification.BookingNotificationOutbox.OutboxResult;
import com.cinepulse.show.ShowSeatRepository;
import com.cinepulse.ticket.Ticket;
import com.cinepulse.ticket.TicketRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Concrete Spring bean encapsulating each discrete atomic step (Steps 3–9) inside
 * {@link PaymentService}'s {@code SUCCESS} transaction so trigger order is explicit
 * and individually verifiable in transactional rollback integration tests.
 */
@Service
@Profile("!foundation-smoke")
public class PaymentSettlementSteps {

    private final PaymentRepository paymentRepository;
    private final CouponService couponService;
    private final BookingRepository bookingRepository;
    private final ShowSeatRepository showSeatRepository;
    private final TicketRepository ticketRepository;
    private final BookingStatusHistoryRepository bookingStatusHistoryRepository;
    private final BookingNotificationOutbox bookingNotificationOutbox;

    public PaymentSettlementSteps(
            PaymentRepository paymentRepository,
            CouponService couponService,
            BookingRepository bookingRepository,
            ShowSeatRepository showSeatRepository,
            TicketRepository ticketRepository,
            BookingStatusHistoryRepository bookingStatusHistoryRepository,
            BookingNotificationOutbox bookingNotificationOutbox
    ) {
        this.paymentRepository = paymentRepository;
        this.couponService = couponService;
        this.bookingRepository = bookingRepository;
        this.showSeatRepository = showSeatRepository;
        this.ticketRepository = ticketRepository;
        this.bookingStatusHistoryRepository = bookingStatusHistoryRepository;
        this.bookingNotificationOutbox = bookingNotificationOutbox;
    }

    public Payment insertPendingPayment(Payment pendingPayment) {
        return paymentRepository.saveAndFlush(pendingPayment);
    }

    public Payment markPaymentSucceeded(Payment payment, Instant paidAt) {
        payment.markOutcome(PaymentStatus.SUCCESS, paidAt);
        return paymentRepository.saveAndFlush(payment);
    }

    public void consumeCoupon(Coupon lockedCoupon, long userId, long bookingId, BigDecimal discount, Instant now) {
        couponService.consumeLockedCoupon(lockedCoupon, userId, bookingId, discount, now);
    }

    public Booking confirmBooking(Booking booking, Instant confirmedAt) {
        booking.markConfirmed(confirmedAt);
        return bookingRepository.saveAndFlush(booking);
    }

    public void bookShowSeats(List<Long> lockedShowSeatIds) {
        int bookedCount = showSeatRepository.bookHeldShowSeatsByIds(lockedShowSeatIds);
        if (bookedCount != lockedShowSeatIds.size()) {
            throw new ConflictException("SEAT_UNAVAILABLE", "Held seats changed state before confirmation");
        }
    }

    public Ticket insertActiveTicket(Ticket ticket) {
        return ticketRepository.saveAndFlush(ticket);
    }

    public OutboxResult writeConfirmationHistoryAndOutbox(Booking booking, Instant confirmedAt) {
        bookingStatusHistoryRepository.saveAndFlush(new BookingStatusHistory(
                booking,
                BookingStatus.HOLD.name(),
                BookingStatus.CONFIRMED.name(),
                "Mock payment succeeded",
                confirmedAt
        ));
        return bookingNotificationOutbox.writeBookingConfirmedOutbox(booking.getId(), confirmedAt);
    }
}
