package com.cinepulse.booking;

import com.cinepulse.booking.BookingDtos.CancelHoldResponse;
import com.cinepulse.booking.BookingDtos.HoldRequest;
import com.cinepulse.booking.BookingDtos.HoldResponse;
import com.cinepulse.booking.BookingService.HoldCreationResult;
import com.cinepulse.common.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Authenticated customer booking-hold lifecycle endpoints ({@code /api/v1/bookings/hold},
 * {@code /api/v1/bookings/{id}/cancel-hold}).
 */
@RestController
@RequestMapping("/api/v1/bookings")
@Profile("!foundation-smoke")
public class BookingController {

    private final BookingService bookingService;

    public BookingController(BookingService bookingService) {
        this.bookingService = bookingService;
    }

    @PostMapping("/hold")
    public ResponseEntity<HoldResponse> createHold(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody HoldRequest request
    ) {
        HoldCreationResult result = bookingService.createHold(principal.uid(), idempotencyKey, request);
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(result.response());
    }

    @PutMapping("/{id}/cancel-hold")
    public ResponseEntity<CancelHoldResponse> cancelHold(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("id") long bookingId
    ) {
        return ResponseEntity.ok(bookingService.cancelHold(principal.uid(), bookingId));
    }
}
