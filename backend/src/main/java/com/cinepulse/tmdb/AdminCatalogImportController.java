package com.cinepulse.tmdb;

import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.tmdb.TmdbDtos.TmdbImportResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Admin endpoint triggering a full India-region TMDB movie catalog import.
 */
@RestController
@RequestMapping("/api/v1/admin/catalog")
@PreAuthorize("hasRole('ADMIN')")
@Profile("!foundation-smoke")
public class AdminCatalogImportController {

    private final TmdbCatalogImportService importService;

    public AdminCatalogImportController(TmdbCatalogImportService importService) {
        this.importService = importService;
    }

    @PostMapping("/import")
    public ResponseEntity<TmdbImportResponse> importCatalog(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @RequestParam(name = "pages", defaultValue = "2") int pages
    ) {
        return ResponseEntity.ok(importService.importIndiaCatalog(actor.uid(), pages));
    }
}
