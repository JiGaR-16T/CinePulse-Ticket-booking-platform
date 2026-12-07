package com.cinepulse.ticket;

import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.ticket.TicketDtos.CustomerTicketResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Authenticated customer ticket pass retrieval endpoint ({@code /api/v1/bookings/{id}/ticket}).
 */
@RestController
@RequestMapping("/api/v1/bookings")
@Profile("!foundation-smoke")
public class TicketController {

    private final TicketService ticketService;

    public TicketController(TicketService ticketService) {
        this.ticketService = ticketService;
    }

    @GetMapping("/{id}/ticket")
    public ResponseEntity<CustomerTicketResponse> getBookingTicket(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("id") long bookingId
    ) {
        return ResponseEntity.ok(ticketService.getCustomerTicket(
                principal.uid(),
                "ADMIN".equals(principal.role()),
                bookingId
        ));
    }
}
