package com.cinepulse.tmdb;

import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.tmdb.TmdbDtos.TmdbSyncRequest;
import com.cinepulse.tmdb.TmdbDtos.TmdbSyncResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/tmdb")
@PreAuthorize("hasRole('ADMIN')")
@Profile("!foundation-smoke")
public class AdminTmdbController {

    private final TmdbSyncService tmdbSyncService;

    public AdminTmdbController(TmdbSyncService tmdbSyncService) {
        this.tmdbSyncService = tmdbSyncService;
    }

    @PostMapping("/sync")
    public ResponseEntity<TmdbSyncResponse> syncCatalog(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @RequestBody(required = false) TmdbSyncRequest request
    ) {
        return ResponseEntity.ok(tmdbSyncService.syncMovies(actor.uid(), request));
    }
}
