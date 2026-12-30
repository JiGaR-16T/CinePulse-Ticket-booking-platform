package com.cinepulse.admin;

import com.cinepulse.admin.PerBookingShowCancellationExecutor.ExecutionResult;
import com.cinepulse.admin.PerBookingShowCancellationExecutor.ShowBookingCancelOutcome;
import com.cinepulse.booking.BookingRepository;
import com.cinepulse.booking.BookingStatus;
import com.cinepulse.common.ApiException;
import com.cinepulse.show.ShowCancellationPort;
import com.cinepulse.show.ShowDtos.ShowCancelFailureDto;
import com.cinepulse.show.ShowDtos.ShowCancelResponse;
import com.cinepulse.show.ShowService;
import com.cinepulse.show.ShowStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Idempotent show-cancellation orchestrator: commits the {@code CANCELLED} show state & cache
 * eviction first, then processes affected {@code HOLD}/{@code CONFIRMED} bookings in ascending
 * {@code bookings.id} order in isolated {@code REQUIRES_NEW} transactions.
 */
@Service
@Profile("!foundation-smoke")
public class ShowCancellationService implements ShowCancellationPort {

    private static final Logger log = LoggerFactory.getLogger(ShowCancellationService.class);

    private final ShowService showService;
    private final BookingRepository bookingRepository;
    private final PerBookingShowCancellationExecutor perBookingExecutor;

    public ShowCancellationService(
            ShowService showService,
            BookingRepository bookingRepository,
            PerBookingShowCancellationExecutor perBookingExecutor
    ) {
        this.showService = showService;
        this.bookingRepository = bookingRepository;
        this.perBookingExecutor = perBookingExecutor;
    }

    @Override
    public ShowCancelResponse cancelShow(long actorAdminId, long showId) {
        // Phase 1: mark show CANCELLED in its own committed TX + evict discovery caches immediately
        ShowStatus finalShowStatus = showService.cancelShowHeaderAndEvictCache(actorAdminId, showId);

        // Phase 2: inspect affected HOLD & CONFIRMED bookings ascending by id
        List<Long> candidateBookingIds = bookingRepository.findIdsByShowIdAndStatusInOrderByIdAsc(
                showId,
                List.of(BookingStatus.HOLD, BookingStatus.CONFIRMED)
        );

        int cancelledBookings = 0;
        int refundedBookings = 0;
        int zeroAmountBookings = 0;
        int skippedUsedTickets = 0;
        List<ShowCancelFailureDto> failures = new ArrayList<>();

        for (Long bookingId : candidateBookingIds) {
            try {
                ExecutionResult res = perBookingExecutor.cancelOneBookingInNewTx(actorAdminId, showId, bookingId);
                switch (res.outcome()) {
                    case HOLD_CANCELLED -> cancelledBookings++;
                    case CONFIRMED_REFUNDED -> {
                        cancelledBookings++;
                        refundedBookings++;
                    }
                    case CONFIRMED_ZERO_AMOUNT -> {
                        cancelledBookings++;
                        zeroAmountBookings++;
                    }
                    case CONFIRMED_REFUND_FAILED -> {
                        cancelledBookings++;
                        failures.add(new ShowCancelFailureDto(
                                bookingId,
                                "REFUND_FAILED",
                                "Refund failed during show cancellation; retry via admin refunds"
                        ));
                    }
                    case SKIPPED_USED_TICKET -> skippedUsedTickets++;
                    case ALREADY_TERMINAL -> {
                        // Already cancelled concurrently before lock acquisition; safe idempotent no-op
                    }
                }
            } catch (RuntimeException ex) {
                log.warn("Show cancellation failed for show {} booking {}: {}", showId, bookingId, ex.getClass().getSimpleName());
                String code = ex instanceof ApiException apiEx ? apiEx.getCode() : "BOOKING_CANCEL_FAILED";
                String message = ex instanceof ApiException
                        ? ex.getMessage()
                        : "Failed to cancel booking " + bookingId;
                failures.add(new ShowCancelFailureDto(bookingId, code, message));
            }
        }

        return new ShowCancelResponse(
                showId,
                finalShowStatus,
                cancelledBookings,
                refundedBookings,
                zeroAmountBookings,
                skippedUsedTickets,
                List.copyOf(failures)
        );
    }
}
