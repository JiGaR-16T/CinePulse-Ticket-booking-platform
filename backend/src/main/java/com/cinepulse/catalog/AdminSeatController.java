package com.cinepulse.catalog;

import com.cinepulse.catalog.CatalogDtos.BulkSeatsRequest;
import com.cinepulse.catalog.CatalogDtos.BulkSeatsResponse;
import com.cinepulse.catalog.CatalogDtos.SeatCategoryDto;
import com.cinepulse.catalog.CatalogDtos.SeatCategoryRequest;
import com.cinepulse.catalog.CatalogDtos.SeatDto;
import com.cinepulse.catalog.CatalogDtos.SeatToggleRequest;
import com.cinepulse.common.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
@Profile("!foundation-smoke")
public class AdminSeatController {

    private final SeatService seatService;

    public AdminSeatController(SeatService seatService) {
        this.seatService = seatService;
    }

    @GetMapping("/seat-categories")
    public ResponseEntity<List<SeatCategoryDto>> listSeatCategories() {
        return ResponseEntity.ok(seatService.listSeatCategories());
    }

    @PostMapping("/seat-categories")
    public ResponseEntity<SeatCategoryDto> createSeatCategory(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @Valid @RequestBody SeatCategoryRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(seatService.createSeatCategory(actor.uid(), request));
    }

    @PutMapping("/seat-categories/{id}")
    public ResponseEntity<SeatCategoryDto> updateSeatCategory(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable("id") long id,
            @Valid @RequestBody SeatCategoryRequest request
    ) {
        return ResponseEntity.ok(seatService.updateSeatCategory(actor.uid(), id, request));
    }

    @GetMapping("/screens/{id}/seats")
    public ResponseEntity<List<SeatDto>> listScreenSeats(@PathVariable("id") long screenId) {
        return ResponseEntity.ok(seatService.listScreenSeats(screenId));
    }

    @PostMapping("/screens/{id}/seats/bulk")
    public ResponseEntity<BulkSeatsResponse> bulkCreateSeats(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable("id") long screenId,
            @Valid @RequestBody BulkSeatsRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(seatService.bulkCreateSeats(actor.uid(), screenId, request));
    }

    @PatchMapping("/seats/{id}")
    public ResponseEntity<SeatDto> toggleSeatActive(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable("id") long seatId,
            @Valid @RequestBody SeatToggleRequest request
    ) {
        return ResponseEntity.ok(seatService.toggleSeatActive(actor.uid(), seatId, request));
    }
}
