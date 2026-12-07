package com.cinepulse.ticket;

import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.ticket.TicketDtos.ManualVerifyTicketRequest;
import com.cinepulse.ticket.TicketDtos.ManualVerifyTicketResponse;
import com.cinepulse.ticket.TicketDtos.ValidateQrRequest;
import com.cinepulse.ticket.TicketDtos.ValidateTicketResponse;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Administrative gate QR validation and manual desk verification endpoints ({@code ROLE_ADMIN}).
 */
@RestController
@RequestMapping("/api/v1/admin/tickets")
@PreAuthorize("hasRole('ADMIN')")
@Profile("!foundation-smoke")
public class AdminTicketController {

    private final TicketService ticketService;

    public AdminTicketController(TicketService ticketService) {
        this.ticketService = ticketService;
    }

    @PostMapping("/validate")
    public ResponseEntity<ValidateTicketResponse> validateQrTicket(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @Valid @RequestBody ValidateQrRequest request
    ) {
        return ResponseEntity.ok(ticketService.validateQrTicket(actor.uid(), request));
    }

    @PostMapping("/manual-verify")
    public ResponseEntity<ManualVerifyTicketResponse> manualVerifyTicket(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @Valid @RequestBody ManualVerifyTicketRequest request
    ) {
        return ResponseEntity.ok(ticketService.manualVerifyTicket(actor.uid(), request));
    }
}
