package com.cinepulse.user;

import jakarta.validation.constraints.Size;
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
            @Size(max = 40, message = "themeId must not exceed 40 characters")
            String themeId,
            @Size(max = 25, message = "preferredGenres must not exceed 25 items")
            List<@Size(max = 60, message = "Each genre must not exceed 60 characters") String> preferredGenres,
            @Size(max = 25, message = "preferredLanguages must not exceed 25 items")
            List<@Size(max = 60, message = "Each language must not exceed 60 characters") String> preferredLanguages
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
