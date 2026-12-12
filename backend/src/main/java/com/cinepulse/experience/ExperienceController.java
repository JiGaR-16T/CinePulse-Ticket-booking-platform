package com.cinepulse.experience;

import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.experience.ExperienceDtos.*;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
@Profile("!foundation-smoke")
public class ExperienceController {

    private final ExperienceService service;

    public ExperienceController(ExperienceService service) {
        this.service = service;
    }

    @GetMapping("/reminders")
    public ResponseEntity<List<ReleaseReminderDto>> listReminders(@AuthenticationPrincipal AuthenticatedUser user) {
        return ResponseEntity.ok(service.listReminders(user.uid()));
    }

    @PostMapping("/reminders/{movieId}")
    public ResponseEntity<ReleaseReminderDto> addReminder(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable long movieId
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.addReminder(user.uid(), movieId));
    }

    @DeleteMapping("/reminders/{movieId}")
    public ResponseEntity<Void> removeReminder(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable long movieId
    ) {
        service.removeReminder(user.uid(), movieId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/support/tickets")
    public ResponseEntity<List<SupportTicketDto>> listMySupportTickets(
            @AuthenticationPrincipal AuthenticatedUser user
    ) {
        return ResponseEntity.ok(service.listMySupportTickets(user.uid()));
    }

    @PostMapping("/support/tickets")
    public ResponseEntity<SupportTicketDto> createSupportTicket(
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody CreateSupportTicketRequest req
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.createSupportTicket(user.uid(), req));
    }

    @GetMapping("/events")
    public ResponseEntity<List<EventDto>> listPublicEvents(
            @RequestParam(required = false) Long cityId,
            @RequestParam(required = false) String category
    ) {
        return ResponseEntity.ok(service.listPublicEvents(cityId, category));
    }

    @GetMapping("/events/{id}")
    public ResponseEntity<EventDto> getPublicEvent(@PathVariable long id) {
        return ResponseEntity.ok(service.getPublicEvent(id));
    }

    @PostMapping("/events/{id}/book")
    public ResponseEntity<EventBookingDto> bookEvent(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable long id,
            @Valid @RequestBody BookEventRequest req
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.bookEvent(user.uid(), id, req.quantity()));
    }

    @GetMapping("/events/bookings/me")
    public ResponseEntity<List<EventBookingDto>> listMyEventBookings(
            @AuthenticationPrincipal AuthenticatedUser user
    ) {
        return ResponseEntity.ok(service.listMyEventBookings(user.uid()));
    }

    @GetMapping("/loyalty/me")
    public ResponseEntity<LoyaltySummaryDto> getMyLoyalty(@AuthenticationPrincipal AuthenticatedUser user) {
        return ResponseEntity.ok(service.getMyLoyalty(user.uid()));
    }
}
