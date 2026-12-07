package com.cinepulse.show;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Immutable Java record DTOs and status enums for admin show scheduling, public showtime grouping,
 * and interactive seat layout endpoints.
 */
public final class ShowDtos {

    private ShowDtos() {
    }

    public enum ShowAvailabilityColor {
        GREEN,
        AMBER,
        SOLD_OUT
    }

    public enum EffectiveSeatStatus {
        AVAILABLE,
        HOLD,
        HELD_BY_ME,
        BOOKED
    }

    public record CreateShowRequest(
            @NotNull(message = "movieId is required")
            @Positive(message = "movieId must be positive")
            Long movieId,

            @NotNull(message = "screenId is required")
            @Positive(message = "screenId must be positive")
            Long screenId,

            @NotNull(message = "languageId is required")
            @Positive(message = "languageId must be positive")
            Long languageId,

            @NotNull(message = "formatId is required")
            @Positive(message = "formatId must be positive")
            Long formatId,

            @NotBlank(message = "startAt is required")
            String startAt,

            @Min(value = 0, message = "bufferMinutes must be at least 0")
            @Max(value = 180, message = "bufferMinutes must not exceed 180")
            Integer bufferMinutes,

            @NotNull(message = "basePrice is required")
            @DecimalMin(value = "0.01", message = "basePrice must be greater than zero")
            @Digits(integer = 8, fraction = 2, message = "basePrice supports at most 8 integer digits and 2 decimal places")
            BigDecimal basePrice
    ) {
        public CreateShowRequest {
            startAt = startAt == null ? null : startAt.trim();
        }
    }

    public record ShowMovieRef(Long id, String title) {
    }

    public record ShowScreenRef(Long id, String name) {
    }

    public record ShowTheaterRef(Long id, String name, String timezone) {
    }

    public record ShowLanguageRef(Long id, String code, String name) {
    }

    public record ShowFormatRef(Long id, String code, String name) {
    }

    public record TierPriceSummaryDto(
            String category,
            BigDecimal minimumPrice,
            BigDecimal maximumPrice
    ) {
    }

    public record AdminShowDto(
            Long id,
            ShowMovieRef movie,
            ShowScreenRef screen,
            ShowTheaterRef theater,
            ShowLanguageRef language,
            ShowFormatRef format,
            Instant startAtUtc,
            String startAtLocal,
            LocalDate localDate,
            Instant endAt,
            Instant cleaningEndAt,
            Integer bufferMinutes,
            BigDecimal basePrice,
            ShowStatus status,
            int totalSeats,
            int availableSeats,
            int heldSeats,
            int bookedSeats,
            List<TierPriceSummaryDto> tierPrices
    ) {
    }

    public record PublicShowSummaryDto(
            Long showId,
            Long screenId,
            String screenName,
            Instant startAtUtc,
            String startAtLocal,
            LocalDate localDate,
            String formatCode,
            String languageName,
            boolean allowsCancellation,
            int availableSeats,
            int totalSeats,
            ShowAvailabilityColor statusColor,
            List<TierPriceSummaryDto> tierPriceSummary
    ) {
    }

    public record TheatreWithShowsDto(
            Long id,
            String name,
            String area,
            String address,
            String timezone,
            boolean allowsCancellation,
            List<PublicShowSummaryDto> shows
    ) {
    }

    public record MovieWithShowsDto(
            Long id,
            String title,
            String certification,
            Integer durationMinutes,
            String posterUrl,
            BigDecimal rating,
            List<PublicShowSummaryDto> shows
    ) {
    }

    public record SeatTierDto(
            Long categoryId,
            String name,
            BigDecimal minimumPrice,
            BigDecimal maximumPrice,
            BigDecimal price
    ) {
    }

    public record SeatLayoutItemDto(
            Long seatId,
            String row,
            String number,
            int column,
            String label,
            Long categoryId,
            String categoryName,
            EffectiveSeatStatus effectiveStatus,
            BigDecimal price,
            Long screenId
    ) {
    }

    public record SeatLayoutDto(
            Long showId,
            Long movieId,
            String movieTitle,
            Long theaterId,
            String theaterName,
            Long screenId,
            String screenName,
            String timezone,
            String formatCode,
            String languageName,
            @JsonProperty("allowsCancellation") boolean allowsCancellation,
            Instant startAtUtc,
            String startAtLocal,
            LocalDate localDate,
            int availableSeats,
            int totalSeats,
            ShowAvailabilityColor statusColor,
            List<String> rows,
            int maxColumns,
            List<SeatTierDto> tiers,
            List<SeatLayoutItemDto> seats
    ) {
    }

    public record ShowCancelFailureDto(
            Long bookingId,
            String code,
            String message
    ) {
    }

    public record ShowCancelResponse(
            Long showId,
            ShowStatus showStatus,
            int cancelledBookings,
            int refundedBookings,
            int zeroAmountBookings,
            int skippedUsedTickets,
            List<ShowCancelFailureDto> failures
    ) {
    }
}
