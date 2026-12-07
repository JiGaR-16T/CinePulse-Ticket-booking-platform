package com.cinepulse.ticket;

import com.cinepulse.common.TicketDeliveryMode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Request and response DTO contracts for customer ticket pass retrieval, gate QR scan validation,
 * and admin manual desk / box-office counter verification.
 */
public final class TicketDtos {

    private TicketDtos() {
    }

    public record TicketShowInfoDto(
            Long showId,
            Long movieId,
            String movieTitle,
            String posterUrl,
            String certification,
            String formatCode,
            String languageName,
            Long theaterId,
            String theaterName,
            String area,
            String timezone,
            Long screenId,
            String screenName,
            Instant startAt,
            Instant endAt,
            String localDate,
            String localTime
    ) {
    }

    public record TicketSeatDto(
            Long seatId,
            String seatNumber,
            String seatCategory,
            BigDecimal seatPrice
    ) {
    }

    public record CustomerTicketResponse(
            String ticketCode,
            String bookingReference,
            int keyVersion,
            TicketStatus ticketStatus,
            TicketDeliveryMode deliveryMode,
            String qrPayload,
            Instant issuedAt,
            Instant scannedAt,
            Instant voidedAt,
            TicketShowInfoDto showInfo,
            List<TicketSeatDto> seats,
            String demoNotice
    ) {
    }

    public record ValidateQrRequest(
            @NotBlank(message = "qrPayload is required")
            @Size(max = 512, message = "qrPayload must not exceed 512 characters")
            String qrPayload
    ) {
        public ValidateQrRequest {
            qrPayload = qrPayload == null ? null : qrPayload.trim();
        }
    }

    public record ValidateTicketResponse(
            boolean valid,
            String ticketCode,
            TicketStatus status,
            List<String> seats,
            String movieTitle,
            Instant scannedAt
    ) {
    }

    public record ManualVerifyTicketRequest(
            @NotBlank(message = "bookingReference is required")
            @Size(max = 32, message = "bookingReference must not exceed 32 characters")
            String bookingReference,

            @NotBlank(message = "ticketCode is required")
            @Size(max = 32, message = "ticketCode must not exceed 32 characters")
            String ticketCode,

            @NotBlank(message = "attendeeEmailOrPhone is required")
            @Size(max = 255, message = "attendeeEmailOrPhone must not exceed 255 characters")
            String attendeeEmailOrPhone,

            @NotNull(message = "showId is required")
            @Positive(message = "showId must be positive")
            Long showId,

            @NotBlank(message = "reason is required")
            @Size(min = 10, max = 255, message = "reason must be between 10 and 255 characters")
            String reason
    ) {
        public ManualVerifyTicketRequest {
            bookingReference = bookingReference == null ? null : bookingReference.trim();
            ticketCode = ticketCode == null ? null : ticketCode.trim();
            attendeeEmailOrPhone = attendeeEmailOrPhone == null ? null : attendeeEmailOrPhone.trim();
            reason = reason == null ? null : reason.trim();
        }
    }

    public record ManualVerifyTicketResponse(
            boolean valid,
            String ticketCode,
            TicketDeliveryMode deliveryMode,
            TicketStatus status,
            Long verifiedByAdminId,
            Instant scannedAt
    ) {
    }
}
