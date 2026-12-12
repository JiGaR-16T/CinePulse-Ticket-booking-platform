package com.cinepulse.experience;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class ExperienceDtos {

    private ExperienceDtos() {
    }

    public record ReleaseReminderDto(long movieId, Instant createdAt) {
    }

    public record SupportTicketDto(
            long id,
            String ticketRef,
            long userId,
            String userEmail,
            String category,
            String subject,
            String message,
            String status,
            String adminReply,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    public record CreateSupportTicketRequest(
            @NotBlank @Size(max = 40) String category,
            @NotBlank @Size(min = 3, max = 160) String subject,
            @NotBlank @Size(min = 5, max = 2000) String message
    ) {
    }

    public record UpdateSupportTicketRequest(
            @NotBlank @Size(max = 24) String status,
            @Size(max = 2000) String adminReply
    ) {
    }

    public record EventDto(
            long id,
            String title,
            String category,
            long cityId,
            String cityName,
            String venueName,
            String artistName,
            String description,
            String posterUrl,
            Instant eventDate,
            BigDecimal basePrice,
            int availableSeats,
            boolean isActive
    ) {
    }

    public record AdminEventRequest(
            @NotBlank @Size(max = 180) String title,
            @NotBlank @Size(max = 40) String category,
            @NotNull Long cityId,
            @NotBlank @Size(max = 160) String venueName,
            @Size(max = 160) String artistName,
            @Size(max = 2000) String description,
            @Size(max = 500) String posterUrl,
            @NotNull Instant eventDate,
            @NotNull @DecimalMin("0.00") BigDecimal basePrice,
            @Min(0) @Max(50000) int availableSeats,
            boolean isActive
    ) {
    }

    public record BookEventRequest(
            @Min(1) @Max(10) int quantity
    ) {
    }

    public record EventBookingDto(
            long id,
            String bookingRef,
            long eventId,
            String eventTitle,
            String venueName,
            Instant eventDate,
            int quantity,
            BigDecimal totalAmount,
            String status,
            String paymentMode,
            Instant createdAt
    ) {
    }

    public record LoyaltyTransactionDto(
            long id,
            Long bookingId,
            int deltaPoints,
            String reason,
            Instant createdAt
    ) {
    }

    public record LoyaltySummaryDto(
            int pointsBalance,
            int lifetimeEarned,
            boolean demoProgramme,
            List<LoyaltyTransactionDto> transactions
    ) {
    }

    public record SystemSettingDto(
            String key,
            String value,
            String description,
            Instant updatedAt
    ) {
    }

    public record UpdateSystemSettingRequest(
            @NotBlank @Size(max = 240) String value
    ) {
    }
}
