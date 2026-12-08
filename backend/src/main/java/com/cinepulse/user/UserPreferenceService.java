package com.cinepulse.user;

import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.NotFoundException;
import com.cinepulse.user.UserPreferenceDtos.UpdatePreferencesRequest;
import com.cinepulse.user.UserPreferenceDtos.UserPreferencesDto;
import com.cinepulse.user.UserPreferenceDtos.WatchlistItemDto;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * Persistence service for per-user theme/genre/language preferences and saved movie watchlist.
 */
@Service
@Profile("!foundation-smoke")
public class UserPreferenceService {

    private static final String DEFAULT_THEME_ID = "midnight-cinema";
    private static final Set<String> VALID_THEME_IDS = Set.of(
            "midnight-cinema",
            "cinema-red",
            "electric-purple",
            "ocean-blue",
            "emerald-night",
            "sunset-glow",
            "pure-light",
            "royal-gold"
    );

    private final JdbcTemplate jdbcTemplate;

    public UserPreferenceService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional(readOnly = true)
    public UserPreferencesDto getPreferences(long userId) {
        List<UserPreferencesDto> rows = jdbcTemplate.query(
                """
                SELECT theme_id, preferred_genres, preferred_languages
                FROM public.user_preferences
                WHERE user_id = ?
                """,
                (rs, rowNum) -> new UserPreferencesDto(
                        normalizeThemeId(rs.getString("theme_id")),
                        splitCsv(rs.getString("preferred_genres")),
                        splitCsv(rs.getString("preferred_languages"))
                ),
                userId
        );
        return rows.isEmpty()
                ? new UserPreferencesDto(DEFAULT_THEME_ID, List.of(), List.of())
                : rows.getFirst();
    }

    @Transactional
    public UserPreferencesDto upsertPreferences(long userId, UpdatePreferencesRequest request) {
        UserPreferencesDto current = getPreferences(userId);
        String themeId = request != null && StringUtils.hasText(request.themeId())
                ? validateThemeId(request.themeId())
                : current.themeId();
        List<String> genres = request != null && request.preferredGenres() != null
                ? sanitizeList(request.preferredGenres())
                : current.preferredGenres();
        List<String> languages = request != null && request.preferredLanguages() != null
                ? sanitizeList(request.preferredLanguages())
                : current.preferredLanguages();

        jdbcTemplate.update(
                """
                INSERT INTO public.user_preferences (user_id, theme_id, preferred_genres, preferred_languages, updated_at)
                VALUES (?, ?, ?, ?, NOW())
                ON CONFLICT (user_id) DO UPDATE SET
                  theme_id = EXCLUDED.theme_id,
                  preferred_genres = EXCLUDED.preferred_genres,
                  preferred_languages = EXCLUDED.preferred_languages,
                  updated_at = NOW()
                """,
                userId,
                themeId,
                String.join(",", genres),
                String.join(",", languages)
        );
        return new UserPreferencesDto(themeId, genres, languages);
    }

    @Transactional(readOnly = true)
    public List<WatchlistItemDto> getWatchlist(long userId) {
        return jdbcTemplate.query(
                """
                SELECT m.id, m.title, m.poster_url, m.release_date::text, m.certification
                FROM public.user_watchlist w
                INNER JOIN public.movies m ON m.id = w.movie_id
                WHERE w.user_id = ? AND m.is_active = TRUE
                ORDER BY w.created_at DESC
                """,
                (rs, rowNum) -> new WatchlistItemDto(
                        rs.getLong("id"),
                        rs.getString("title"),
                        rs.getString("poster_url"),
                        rs.getString("release_date"),
                        rs.getString("certification")
                ),
                userId
        );
    }

    @Transactional
    public List<WatchlistItemDto> addToWatchlist(long userId, long movieId) {
        if (movieId <= 0) {
            throw new BadRequestException("INVALID_MOVIE_ID", "movieId must be positive");
        }
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM public.movies WHERE id = ? AND is_active = TRUE",
                Integer.class,
                movieId
        );
        if (count == null || count == 0) {
            throw new NotFoundException("MOVIE_NOT_FOUND", "Movie not found");
        }
        jdbcTemplate.update(
                """
                INSERT INTO public.user_watchlist (user_id, movie_id)
                VALUES (?, ?)
                ON CONFLICT (user_id, movie_id) DO NOTHING
                """,
                userId,
                movieId
        );
        return getWatchlist(userId);
    }

    @Transactional
    public List<WatchlistItemDto> removeFromWatchlist(long userId, long movieId) {
        if (movieId <= 0) {
            throw new BadRequestException("INVALID_MOVIE_ID", "movieId must be positive");
        }
        jdbcTemplate.update(
                "DELETE FROM public.user_watchlist WHERE user_id = ? AND movie_id = ?",
                userId,
                movieId
        );
        return getWatchlist(userId);
    }

    private static String validateThemeId(String raw) {
        String trimmed = raw.trim();
        if (!VALID_THEME_IDS.contains(trimmed)) {
            throw new BadRequestException("INVALID_THEME_ID", "Unsupported themeId: " + trimmed);
        }
        return trimmed;
    }

    private static String normalizeThemeId(String raw) {
        if (raw == null || !VALID_THEME_IDS.contains(raw.trim())) {
            return DEFAULT_THEME_ID;
        }
        return raw.trim();
    }

    private static List<String> splitCsv(String raw) {
        if (!StringUtils.hasText(raw)) {
            return List.of();
        }
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(StringUtils::hasText)
                .distinct()
                .limit(20)
                .toList();
    }

    private static List<String> sanitizeList(List<String> items) {
        return items.stream()
                .filter(StringUtils::hasText)
                .map(s -> s.trim().replace(",", ""))
                .filter(StringUtils::hasText)
                .distinct()
                .limit(20)
                .toList();
    }
}
