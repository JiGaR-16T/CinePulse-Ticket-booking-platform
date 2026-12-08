package com.cinepulse.show;

import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.common.PageResponse;
import com.cinepulse.show.ShowDtos.AdminShowDto;
import com.cinepulse.show.ShowDtos.CreateShowRequest;
import com.cinepulse.show.ShowDtos.ShowCancelResponse;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Administrative show scheduling, cancellation, and inventory inspection endpoints ({@code ROLE_ADMIN}).
 */
@RestController
@RequestMapping("/api/v1/admin/shows")
@PreAuthorize("hasRole('ADMIN')")
@Profile("!foundation-smoke")
public class AdminShowController {

    private final ShowService showService;
    private final ShowCancellationPort showCancellationPort;
    private final ShowAutoScheduler showAutoScheduler;

    public AdminShowController(
            ShowService showService,
            ShowCancellationPort showCancellationPort,
            ShowAutoScheduler showAutoScheduler
    ) {
        this.showService = showService;
        this.showCancellationPort = showCancellationPort;
        this.showAutoScheduler = showAutoScheduler;
    }

    @PostMapping("/auto-schedule")
    public ResponseEntity<java.util.Map<String, Integer>> autoScheduleShows(
            @AuthenticationPrincipal AuthenticatedUser actor
    ) {
        int created = showAutoScheduler.autoScheduleNext7Days(actor.uid());
        return ResponseEntity.ok(java.util.Map.of("createdShows", created));
    }

    @PostMapping
    public ResponseEntity<AdminShowDto> createShow(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @Valid @RequestBody CreateShowRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(showService.createShow(actor.uid(), request));
    }

    @GetMapping
    public ResponseEntity<PageResponse<AdminShowDto>> listShows(
            @RequestParam(name = "movieId", required = false) Long movieId,
            @RequestParam(name = "theaterId", required = false) Long theaterId,
            @RequestParam(name = "screenId", required = false) Long screenId,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "from", required = false) String from,
            @RequestParam(name = "to", required = false) String to,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "12") int size
    ) {
        return ResponseEntity.ok(
                showService.listAdminShows(movieId, theaterId, screenId, status, from, to, page, size)
        );
    }

    @GetMapping("/{id}")
    public ResponseEntity<AdminShowDto> getShow(@PathVariable("id") long id) {
        return ResponseEntity.ok(showService.getAdminShow(id));
    }

    @PutMapping("/{id}/cancel")
    public ResponseEntity<ShowCancelResponse> cancelShow(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable("id") long id
    ) {
        return ResponseEntity.ok(showCancellationPort.cancelShow(actor.uid(), id));
    }
}
