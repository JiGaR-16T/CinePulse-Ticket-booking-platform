package com.cinepulse.catalog;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Immutable Java record DTOs and filter enums for public discovery and admin catalog APIs.
 */
public final class CatalogDtos {

    private CatalogDtos() {
    }

    public enum DerivedMovieStatus {
        NOW_SHOWING,
        COMING_SOON,
        NO_UPCOMING_SHOWS
    }

    public enum MovieStatusFilter {
        NOW_SHOWING,
        COMING_SOON,
        ALL
    }

    public enum MovieSortOption {
        POPULARITY,
        RATING_DESC,
        RELEASE_DESC
    }

    public record CityDto(
            Long id,
            String name,
            String state,
            @JsonProperty("isPopular") boolean isPopular
    ) {
    }

    public record GenreDto(Long id, String name) {
    }

    public record LanguageDto(Long id, String code, String name) {
    }

    public record FormatDto(Long id, String code, String name) {
    }

    public record MovieCardDto(
            Long id,
            String title,
            String posterUrl,
            String certification,
            Integer durationMinutes,
            BigDecimal rating,
            Integer votesCount,
            LocalDate releaseDate,
            DerivedMovieStatus derivedStatus,
            List<String> languages,
            List<String> formats,
            List<String> genres,
            String backdropUrl,
            Long tmdbId,
            String metadataSource,
            String trailerWatchUrl,
            String trailerSearchUrl,
            String description
    ) {
        public MovieCardDto(
                Long id,
                String title,
                String posterUrl,
                String certification,
                Integer durationMinutes,
                BigDecimal rating,
                Integer votesCount,
                LocalDate releaseDate,
                DerivedMovieStatus derivedStatus,
                List<String> languages,
                List<String> formats,
                List<String> genres,
                String backdropUrl,
                Long tmdbId,
                String metadataSource
        ) {
            this(id, title, posterUrl, certification, durationMinutes, rating, votesCount, releaseDate,
                    derivedStatus, languages, formats, genres, backdropUrl, tmdbId, metadataSource,
                    null, CatalogValidation.buildYoutubeSearchUrl(title), null);
        }

        public MovieCardDto(
                Long id,
                String title,
                String posterUrl,
                String certification,
                Integer durationMinutes,
                BigDecimal rating,
                Integer votesCount,
                LocalDate releaseDate,
                DerivedMovieStatus derivedStatus,
                List<String> languages,
                List<String> formats,
                List<String> genres,
                String backdropUrl,
                Long tmdbId,
                String metadataSource,
                String trailerWatchUrl,
                String trailerSearchUrl
        ) {
            this(id, title, posterUrl, certification, durationMinutes, rating, votesCount, releaseDate,
                    derivedStatus, languages, formats, genres, backdropUrl, tmdbId, metadataSource,
                    trailerWatchUrl, trailerSearchUrl, null);
        }
    }

    public record MovieCastDto(
            Long id,
            String personName,
            CastRoleType roleType,
            String characterName,
            Integer displayOrder,
            String photoUrl
    ) {
    }

    public record MovieDetailDto(
            Long id,
            String title,
            String description,
            String posterUrl,
            String trailerUrl,
            String certification,
            Integer durationMinutes,
            BigDecimal rating,
            Integer votesCount,
            LocalDate releaseDate,
            DerivedMovieStatus derivedStatus,
            List<String> languages,
            List<String> formats,
            List<String> genres,
            List<MovieCastDto> cast,
            String backdropUrl,
            Long tmdbId,
            String metadataSource,
            String trailerWatchUrl,
            String trailerSearchUrl
    ) {
        public MovieDetailDto(
                Long id,
                String title,
                String description,
                String posterUrl,
                String trailerUrl,
                String certification,
                Integer durationMinutes,
                BigDecimal rating,
                Integer votesCount,
                LocalDate releaseDate,
                DerivedMovieStatus derivedStatus,
                List<String> languages,
                List<String> formats,
                List<String> genres,
                List<MovieCastDto> cast,
                String backdropUrl,
                Long tmdbId,
                String metadataSource
        ) {
            this(id, title, description, posterUrl, trailerUrl, certification, durationMinutes, rating,
                    votesCount, releaseDate, derivedStatus, languages, formats, genres, cast,
                    backdropUrl, tmdbId, metadataSource,
                    CatalogValidation.normalizeYoutubeWatchUrl(trailerUrl),
                    CatalogValidation.buildYoutubeSearchUrl(title));
        }
    }

    public record TheaterSummaryDto(
            Long id,
            String name,
            String area,
            String address,
            String timezone,
            boolean allowsCancellation,
            long screenCount,
            List<String> soundTypes,
            List<String> supportedFormats,
            List<String> facilities,
            long showsTodayCount
    ) {
        public TheaterSummaryDto(
                Long id,
                String name,
                String area,
                String address,
                String timezone,
                boolean allowsCancellation,
                long screenCount,
                List<String> soundTypes,
                List<String> supportedFormats
        ) {
            this(id, name, area, address, timezone, allowsCancellation, screenCount,
                    soundTypes, supportedFormats, List.of(), 0L);
        }
    }

    public record CityRequest(
            @NotBlank(message = "City name is required")
            @Size(max = 100, message = "City name must not exceed 100 characters")
            String name,

            @NotBlank(message = "State is required")
            @Size(max = 100, message = "State must not exceed 100 characters")
            String state,

            Boolean isPopular
    ) {
        public CityRequest {
            name = trimOrNull(name);
            state = trimOrNull(state);
        }
    }

    public record GenreRequest(
            @NotBlank(message = "Genre name is required")
            @Size(max = 64, message = "Genre name must not exceed 64 characters")
            String name
    ) {
        public GenreRequest {
            name = trimOrNull(name);
        }
    }

    public record LanguageRequest(
            @NotBlank(message = "Language code is required")
            @Size(max = 16, message = "Language code must not exceed 16 characters")
            String code,

            @NotBlank(message = "Language name is required")
            @Size(max = 64, message = "Language name must not exceed 64 characters")
            String name
    ) {
        public LanguageRequest {
            code = code == null ? null : code.trim().toUpperCase(java.util.Locale.ROOT);
            name = trimOrNull(name);
        }
    }

    public record FormatRequest(
            @NotBlank(message = "Format code is required")
            @Size(max = 24, message = "Format code must not exceed 24 characters")
            String code,

            @NotBlank(message = "Format name is required")
            @Size(max = 64, message = "Format name must not exceed 64 characters")
            String name
    ) {
        public FormatRequest {
            code = code == null ? null : code.trim().toUpperCase(java.util.Locale.ROOT);
            name = trimOrNull(name);
        }
    }

    public record MovieCastRequest(
            @NotBlank(message = "Person name is required")
            @Size(max = 120, message = "Person name must not exceed 120 characters")
            String personName,

            @NotNull(message = "Role type is required")
            CastRoleType roleType,

            @Size(max = 120, message = "Character name must not exceed 120 characters")
            String characterName,

            @Min(value = 1, message = "Display order must be at least 1")
            Integer displayOrder
    ) {
        public MovieCastRequest {
            personName = trimOrNull(personName);
            characterName = trimToEmptyNull(characterName);
        }
    }

    public record AdminMovieRequest(
            @NotBlank(message = "Movie title is required")
            @Size(max = 255, message = "Movie title must not exceed 255 characters")
            String title,

            String description,

            @NotNull(message = "genreIds list is required")
            List<@NotNull(message = "genreId must not be null") Long> genreIds,

            @NotNull(message = "languageIds list is required")
            List<@NotNull(message = "languageId must not be null") Long> languageIds,

            @NotNull(message = "formatIds list is required")
            List<@NotNull(message = "formatId must not be null") Long> formatIds,

            @Valid
            List<@NotNull(message = "Cast item must not be null") MovieCastRequest> cast,

            @NotNull(message = "Duration is required")
            @Min(value = 1, message = "Duration must be greater than 0")
            @Max(value = 600, message = "Duration must not exceed 600 minutes")
            Integer durationMinutes,

            @Size(max = 16, message = "Certification must not exceed 16 characters")
            String certification,

            @NotNull(message = "Release date is required")
            LocalDate releaseDate,

            String posterUrl,

            String trailerUrl,

            Boolean isActive
    ) {
        public AdminMovieRequest {
            title = trimOrNull(title);
            description = trimToEmptyNull(description);
            certification = trimToEmptyNull(certification);
            posterUrl = trimToEmptyNull(posterUrl);
            trailerUrl = trimToEmptyNull(trailerUrl);
        }
    }

    public record AdminMovieDto(
            Long id,
            String title,
            String description,
            Integer durationMinutes,
            String certification,
            BigDecimal rating,
            Integer votesCount,
            LocalDate releaseDate,
            String posterUrl,
            String trailerUrl,
            @JsonProperty("isActive") boolean isActive,
            List<GenreDto> genres,
            List<LanguageDto> languages,
            List<FormatDto> formats,
            List<MovieCastDto> cast
    ) {
    }

    public record TheaterRequest(
            @NotNull(message = "City ID is required")
            Long cityId,

            @NotBlank(message = "Theater name is required")
            @Size(max = 255, message = "Theater name must not exceed 255 characters")
            String name,

            @Size(max = 120, message = "Area must not exceed 120 characters")
            String area,

            @NotBlank(message = "Address is required")
            String address,

            @NotBlank(message = "Timezone is required")
            @Size(max = 64, message = "Timezone must not exceed 64 characters")
            String timezone,

            String logoUrl,

            Boolean allowsCancellation,

            Boolean isActive,

            List<String> facilities
    ) {
        public TheaterRequest {
            name = trimOrNull(name);
            area = trimToEmptyNull(area);
            address = trimOrNull(address);
            timezone = trimOrNull(timezone);
            logoUrl = trimToEmptyNull(logoUrl);
        }

        public TheaterRequest(
                Long cityId,
                String name,
                String area,
                String address,
                String timezone,
                String logoUrl,
                Boolean allowsCancellation,
                Boolean isActive
        ) {
            this(cityId, name, area, address, timezone, logoUrl, allowsCancellation, isActive, null);
        }
    }

    public record AdminTheaterDto(
            Long id,
            Long cityId,
            String cityName,
            String cityState,
            String name,
            String area,
            String address,
            String timezone,
            String logoUrl,
            boolean allowsCancellation,
            @JsonProperty("isActive") boolean isActive,
            List<String> facilities
    ) {
    }

    public record ScreenRequest(
            @NotNull(message = "Theater ID is required")
            Long theaterId,

            @NotBlank(message = "Screen name is required")
            @Size(max = 100, message = "Screen name must not exceed 100 characters")
            String name,

            @Size(max = 64, message = "Sound type must not exceed 64 characters")
            String soundType,

            @NotNull(message = "formatIds list is required")
            List<@NotNull(message = "formatId must not be null") Long> formatIds
    ) {
        public ScreenRequest {
            name = trimOrNull(name);
            soundType = trimToEmptyNull(soundType);
        }
    }

    public record AdminScreenDto(
            Long id,
            Long theaterId,
            String theaterName,
            String name,
            Integer totalSeats,
            String soundType,
            List<FormatDto> formats
    ) {
    }

    public record SeatCategoryRequest(
            @NotBlank(message = "Seat category name is required")
            @Size(max = 32, message = "Seat category name must not exceed 32 characters")
            String name,

            @NotNull(message = "Default multiplier is required")
            @DecimalMin(value = "0.01", message = "Default multiplier must be positive")
            @DecimalMax(value = "99.99", message = "Default multiplier must not exceed 99.99")
            @Digits(integer = 2, fraction = 2, message = "Default multiplier supports at most 2 decimal places")
            BigDecimal defaultMultiplier,

            @Min(value = 1, message = "Display order must be at least 1")
            Integer displayOrder
    ) {
        public SeatCategoryRequest {
            name = name == null ? null : name.trim().toUpperCase(java.util.Locale.ROOT);
        }
    }

    public record SeatCategoryDto(
            Long id,
            String name,
            BigDecimal defaultMultiplier,
            Integer displayOrder
    ) {
    }

    public record BulkSeatsRequest(
            @NotBlank(message = "Row label is required")
            @Pattern(regexp = "^[A-Za-z0-9]{1,8}$", message = "Row label must be 1-8 alphanumeric characters")
            String rowLabel,

            @NotNull(message = "colFrom is required")
            @Min(value = 1, message = "colFrom must be at least 1")
            Integer colFrom,

            @NotNull(message = "colTo is required")
            @Min(value = 1, message = "colTo must be at least 1")
            Integer colTo,

            @NotNull(message = "seatCategoryId is required")
            Long seatCategoryId
    ) {
        public BulkSeatsRequest {
            rowLabel = rowLabel == null ? null : rowLabel.trim().toUpperCase(java.util.Locale.ROOT);
        }
    }

    public record BulkSeatsResponse(
            Long screenId,
            int createdCount,
            int totalActiveSeats,
            List<SeatDto> createdSeats
    ) {
    }

    public record SeatToggleRequest(
            @NotNull(message = "isActive is required")
            Boolean isActive
    ) {
    }

    public record SeatDto(
            Long id,
            Long screenId,
            Long seatCategoryId,
            String seatCategoryName,
            BigDecimal defaultMultiplier,
            String seatNumber,
            String seatRow,
            Integer seatCol,
            @JsonProperty("isActive") boolean isActive
    ) {
    }

    private static String trimOrNull(String value) {
        return value == null ? null : value.trim();
    }

    private static String trimToEmptyNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
