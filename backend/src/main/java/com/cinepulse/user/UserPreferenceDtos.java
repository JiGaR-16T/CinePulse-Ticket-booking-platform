package com.cinepulse.user;

import java.util.List;

/**
 * Immutable DTOs for user preferences (theme, preferred genres/languages) and watchlist items.
 */
public final class UserPreferenceDtos {

    private UserPreferenceDtos() {
    }

    public record UserPreferencesDto(
            String themeId,
            List<String> preferredGenres,
            List<String> preferredLanguages
    ) {
    }

    public record UpdatePreferencesRequest(
            String themeId,
            List<String> preferredGenres,
            List<String> preferredLanguages
    ) {
    }

    public record WatchlistItemDto(
            Long movieId,
            String title,
            String posterUrl,
            String releaseDate,
            String certification
    ) {
    }
}
