package com.cinepulse.booking;

import com.cinepulse.booking.BookingDtos.BookingDetailDto;
import com.cinepulse.booking.BookingDtos.BookingSummaryDto;
import com.cinepulse.booking.BookingDtos.CancelBookingRequest;
import com.cinepulse.booking.BookingDtos.CancelBookingResponse;
import com.cinepulse.booking.BookingDtos.CancelHoldResponse;
import com.cinepulse.booking.BookingDtos.HoldRequest;
import com.cinepulse.booking.BookingDtos.HoldResponse;
import com.cinepulse.booking.BookingService.HoldCreationResult;
import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.common.PageResponse;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Authenticated customer booking lifecycle endpoints ({@code /api/v1/bookings/**}).
 */
@RestController
@RequestMapping("/api/v1/bookings")
@Profile("!foundation-smoke")
public class BookingController {

    private final BookingService bookingService;
    private final BookingPostPaymentPort postPaymentPort;

    public BookingController(BookingService bookingService, BookingPostPaymentPort postPaymentPort) {
        this.bookingService = bookingService;
        this.postPaymentPort = postPaymentPort;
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

    @GetMapping("/user/me")
    public ResponseEntity<PageResponse<BookingSummaryDto>> listMyBookings(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestParam(name = "tab", defaultValue = "UPCOMING") String tab,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size
    ) {
        return ResponseEntity.ok(postPaymentPort.listMyBookings(principal.uid(), tab, page, size));
    }

    @GetMapping("/{id}")
    public ResponseEntity<BookingDetailDto> getBookingDetails(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("id") long bookingId
    ) {
        return ResponseEntity.ok(postPaymentPort.getBookingDetails(
                principal.uid(),
                "ADMIN".equals(principal.role()),
                bookingId
        ));
    }

    @PutMapping("/{id}/cancel")
    public ResponseEntity<CancelBookingResponse> cancelBooking(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("id") long bookingId,
            @Valid @RequestBody(required = false) CancelBookingRequest request
    ) {
        String reason = request == null ? null : request.reason();
        return ResponseEntity.ok(postPaymentPort.cancelCustomerBooking(principal.uid(), bookingId, reason));
    }
}
