package com.cinepulse.catalog;

import com.cinepulse.catalog.CatalogDtos.AdminTheaterDto;
import com.cinepulse.catalog.CatalogDtos.TheaterRequest;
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
@RequestMapping("/api/v1/admin/theaters")
@PreAuthorize("hasRole('ADMIN')")
@Profile("!foundation-smoke")
public class AdminTheaterController {

    private final TheaterService theaterService;

    public AdminTheaterController(TheaterService theaterService) {
        this.theaterService = theaterService;
    }

    @GetMapping
    public ResponseEntity<PageResponse<AdminTheaterDto>> listTheaters(
            @RequestParam(name = "cityId", required = false) Long cityId,
            @RequestParam(name = "search", required = false) String search,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "12") int size
    ) {
        return ResponseEntity.ok(theaterService.listAdminTheaters(cityId, search, page, size));
    }

    @GetMapping("/{id}")
    public ResponseEntity<AdminTheaterDto> getTheater(@PathVariable("id") long id) {
        return ResponseEntity.ok(theaterService.getAdminTheater(id));
    }

    @PostMapping
    public ResponseEntity<AdminTheaterDto> createTheater(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @Valid @RequestBody TheaterRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(theaterService.createTheater(actor.uid(), request));
    }

    @PutMapping("/{id}")
    public ResponseEntity<AdminTheaterDto> updateTheater(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable("id") long id,
            @Valid @RequestBody TheaterRequest request
    ) {
        return ResponseEntity.ok(theaterService.updateTheater(actor.uid(), id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteTheater(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable("id") long id
    ) {
        theaterService.deleteTheater(actor.uid(), id);
        return ResponseEntity.noContent().build();
    }
}
