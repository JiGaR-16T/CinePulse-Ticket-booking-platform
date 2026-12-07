package com.cinepulse.admin;

import com.cinepulse.admin.AdminBookingDtos.AdminBookingDto;
import com.cinepulse.booking.BookingDtos.CancelBookingRequest;
import com.cinepulse.booking.BookingDtos.CancelBookingResponse;
import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.common.PageResponse;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * Administrative booking inspection and override cancellation endpoints ({@code ROLE_ADMIN}).
 */
@RestController
@RequestMapping("/api/v1/admin/bookings")
@PreAuthorize("hasRole('ADMIN')")
@Profile("!foundation-smoke")
public class AdminBookingController {

    private final BookingLifecycleService bookingLifecycleService;

    public AdminBookingController(BookingLifecycleService bookingLifecycleService) {
        this.bookingLifecycleService = bookingLifecycleService;
    }

    @GetMapping
    public ResponseEntity<PageResponse<AdminBookingDto>> listAdminBookings(
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "showId", required = false) Long showId,
            @RequestParam(name = "ref", required = false) String ref,
            @RequestParam(name = "bookingReference", required = false) String bookingReference,
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "12") int size
    ) {
        String effectiveRef = StringUtils.hasText(ref) ? ref : bookingReference;
        return ResponseEntity.ok(bookingLifecycleService.listAdminBookings(status, showId, effectiveRef, from, to, page, size));
    }

    @PutMapping("/{id}/cancel")
    public ResponseEntity<CancelBookingResponse> cancelBookingOverride(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable("id") long id,
            @Valid @RequestBody(required = false) CancelBookingRequest request
    ) {
        String reason = request == null ? null : request.reason();
        return ResponseEntity.ok(bookingLifecycleService.cancelBookingAdminOverride(actor.uid(), id, reason));
    }
}
