package com.cinepulse.admin;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Fan-out-safe dashboard statistics and analytical report DTOs ({@code /api/v1/admin/dashboard/**},
 * {@code /api/v1/admin/reports/**}). All money fields use {@link BigDecimal} with scale 2.
 */
public final class ReportDtos {

    private ReportDtos() {
    }

    public record DailyTrendDto(
            LocalDate date,
            BigDecimal revenue,
            BigDecimal grossRevenue,
            BigDecimal refundedAmount,
            long bookings
    ) {
    }

    public record TopMovieRevenueDto(
            long movieId,
            String movieTitle,
            long bookingsCount,
            BigDecimal grossRevenue,
            BigDecimal refundedAmount,
            BigDecimal netRevenue
    ) {
    }

    public record DashboardStatsDto(
            LocalDate from,
            LocalDate to,
            Long cityId,
            BigDecimal grossRevenue,
            BigDecimal refundedAmount,
            BigDecimal netRevenue,
            long bookingsCount,
            long cancelledBookingsCount,
            long ticketsSold,
            BigDecimal occupancyPercent,
            long activeShows,
            long activeMovies,
            List<DailyTrendDto> dailyTrend,
            List<TopMovieRevenueDto> topMovies
    ) {
    }

    public record ShowRevenueRowDto(
            long showId,
            long movieId,
            String movieTitle,
            long theaterId,
            String theaterName,
            String cityName,
            String screenName,
            String formatCode,
            String languageCode,
            Instant startAt,
            String showStatus,
            long confirmedBookings,
            long cancelledPaidBookings,
            long ticketsSold,
            BigDecimal grossCollected,
            BigDecimal processedRefunds,
            BigDecimal pendingRefunds,
            long failedRefundAttempts,
            BigDecimal netCollected,
            boolean aboveAverageNetRevenue
    ) {
    }

    public record ShowsRevenueReportDto(
            LocalDate from,
            LocalDate to,
            Long cityId,
            BigDecimal averageShowNetRevenue,
            BigDecimal totalGrossCollected,
            BigDecimal totalProcessedRefunds,
            BigDecimal totalNetCollected,
            long totalConfirmedBookings,
            long totalTicketsSold,
            List<ShowRevenueRowDto> shows
    ) {
    }

    public record ShowOccupancyRowDto(
            long showId,
            long movieId,
            String movieTitle,
            long theaterId,
            String theaterName,
            String cityName,
            String screenName,
            Instant startAt,
            String showStatus,
            long totalSeats,
            long bookedSeats,
            long heldSeats,
            long availableSeats,
            BigDecimal occupancyPercent
    ) {
    }

    public record OccupancyReportDto(
            LocalDate from,
            LocalDate to,
            Long cityId,
            long totalShows,
            long totalSeatsCapacity,
            long totalBookedSeats,
            long totalHeldSeats,
            long totalAvailableSeats,
            BigDecimal overallOccupancyPercent,
            List<ShowOccupancyRowDto> shows
    ) {
    }

    public enum ExportReportType {
        SHOWS_REVENUE,
        OCCUPANCY,
        MOVIES_REVENUE
    }
}
