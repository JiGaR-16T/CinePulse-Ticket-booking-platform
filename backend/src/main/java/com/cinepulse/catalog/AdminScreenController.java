package com.cinepulse.catalog;

import com.cinepulse.catalog.CatalogDtos.AdminScreenDto;
import com.cinepulse.catalog.CatalogDtos.ScreenRequest;
import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.common.PageResponse;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/screens")
@PreAuthorize("hasRole('ADMIN')")
@Profile("!foundation-smoke")
public class AdminScreenController {

    private final ScreenService screenService;

    public AdminScreenController(ScreenService screenService) {
        this.screenService = screenService;
    }

    @GetMapping
    public ResponseEntity<PageResponse<AdminScreenDto>> listScreens(
            @RequestParam(name = "theaterId", required = false) Long theaterId,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "12") int size
    ) {
        return ResponseEntity.ok(screenService.listAdminScreens(theaterId, page, size));
    }

    @GetMapping("/{id}")
    public ResponseEntity<AdminScreenDto> getScreen(@PathVariable("id") long id) {
        return ResponseEntity.ok(screenService.getAdminScreen(id));
    }

    @PostMapping
    public ResponseEntity<AdminScreenDto> createScreen(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @Valid @RequestBody ScreenRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(screenService.createScreen(actor.uid(), request));
    }

    @PutMapping("/{id}")
    public ResponseEntity<AdminScreenDto> updateScreen(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable("id") long id,
            @Valid @RequestBody ScreenRequest request
    ) {
        return ResponseEntity.ok(screenService.updateScreen(actor.uid(), id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteScreen(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable("id") long id
    ) {
        screenService.deleteScreen(actor.uid(), id);
        return ResponseEntity.noContent().build();
    }
}
