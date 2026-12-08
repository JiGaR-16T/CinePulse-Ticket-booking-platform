package com.cinepulse.user;

import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.user.UserPreferenceDtos.WatchlistItemDto;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Authenticated user watchlist endpoints.
 */
@RestController
@RequestMapping("/api/v1/users/me/watchlist")
@Profile("!foundation-smoke")
public class WatchlistController {

    private final UserPreferenceService preferenceService;

    public WatchlistController(UserPreferenceService preferenceService) {
        this.preferenceService = preferenceService;
    }

    @GetMapping
    public ResponseEntity<List<WatchlistItemDto>> getMyWatchlist(
            @AuthenticationPrincipal AuthenticatedUser principal
    ) {
        return ResponseEntity.ok(preferenceService.getWatchlist(principal.uid()));
    }

    @PostMapping("/{movieId}")
    public ResponseEntity<List<WatchlistItemDto>> addToMyWatchlist(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("movieId") long movieId
    ) {
        return ResponseEntity.ok(preferenceService.addToWatchlist(principal.uid(), movieId));
    }

    @DeleteMapping("/{movieId}")
    public ResponseEntity<List<WatchlistItemDto>> removeFromMyWatchlist(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("movieId") long movieId
    ) {
        return ResponseEntity.ok(preferenceService.removeFromWatchlist(principal.uid(), movieId));
    }
}
