package com.cinepulse.experience;

import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.experience.ExperienceDtos.*;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
@Profile("!foundation-smoke")
public class AdminExperienceController {

    private final ExperienceService service;

    public AdminExperienceController(ExperienceService service) {
        this.service = service;
    }

    @GetMapping("/support/tickets")
    public ResponseEntity<List<SupportTicketDto>> listSupportTickets(
            @RequestParam(required = false) String status
    ) {
        return ResponseEntity.ok(service.listAllSupportTickets(status));
    }

    @PatchMapping("/support/tickets/{id}")
    public ResponseEntity<SupportTicketDto> updateSupportTicket(
            @AuthenticationPrincipal AuthenticatedUser admin,
            @PathVariable long id,
            @Valid @RequestBody UpdateSupportTicketRequest req
    ) {
        return ResponseEntity.ok(service.updateSupportTicket(id, admin.uid(), req));
    }

    @GetMapping("/events")
    public ResponseEntity<List<EventDto>> listAdminEvents() {
        return ResponseEntity.ok(service.listAdminEvents());
    }

    @PostMapping("/events")
    public ResponseEntity<EventDto> createAdminEvent(@Valid @RequestBody AdminEventRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.createAdminEvent(req));
    }

    @PutMapping("/events/{id}")
    public ResponseEntity<EventDto> updateAdminEvent(
            @PathVariable long id,
            @Valid @RequestBody AdminEventRequest req
    ) {
        return ResponseEntity.ok(service.updateAdminEvent(id, req));
    }

    @DeleteMapping("/events/{id}")
    public ResponseEntity<Void> deactivateAdminEvent(@PathVariable long id) {
        service.deactivateAdminEvent(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/settings")
    public ResponseEntity<List<SystemSettingDto>> listSettings() {
        return ResponseEntity.ok(service.listSystemSettings());
    }

    @PutMapping("/settings/{key}")
    public ResponseEntity<SystemSettingDto> updateSetting(
            @AuthenticationPrincipal AuthenticatedUser admin,
            @PathVariable String key,
            @Valid @RequestBody UpdateSystemSettingRequest req
    ) {
        return ResponseEntity.ok(service.updateSystemSetting(key, admin.uid(), req.value()));
    }
}
