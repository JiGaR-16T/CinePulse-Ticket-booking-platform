package com.cinepulse.notification;

import com.cinepulse.common.PageResponse;
import com.cinepulse.common.WhatsAppMode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

/**
 * Administrator notification monitor and manual retry DTOs ({@code /api/v1/admin/notifications/**}).
 * Strictly omits raw {@code lease_token}, credentials, and raw customer phone numbers.
 */
public final class AdminNotificationDtos {

    private AdminNotificationDtos() {
    }

    public record AdminNotificationsResponse(
            AdminConfigSummary config,
            long unmatchedGlobalWebhookCount,
            PageResponse<AdminNotificationItemDto> notifications
    ) {
    }

    public record AdminConfigSummary(
            String whatsappMode,
            String paymentMode,
            String graphApiVersion,
            boolean testEnabled,
            boolean liveEnabled
    ) {
    }

    public record LastProviderResponseSummary(
            Integer httpStatus,
            String providerStatus,
            String providerMessageId,
            String errorCode,
            String errorDetail,
            Instant recordedAt
    ) {
    }

    public record NotificationAttemptDto(
            long id,
            int attemptNumber,
            WhatsAppMode deliveryMode,
            Integer httpStatus,
            String providerStatus,
            String providerMessageId,
            String errorCode,
            String errorDetail,
            Instant attemptedAt
    ) {
    }

    public record AdminNotificationItemDto(
            long id,
            long userId,
            Long bookingId,
            String bookingReference,
            NotificationEventType eventType,
            NotificationChannel channel,
            WhatsAppMode deliveryMode,
            String destinationMasked,
            String templateName,
            NotificationStatus status,
            boolean inAppRead,
            String providerMessageId,
            int reservedAttemptCount,
            int knownOutboundAttemptCount,
            int retryCount,
            int manualRetryCount,
            int webhookEventCount,
            boolean hasUnmatchedWebhooks,
            Instant lastAttemptAt,
            LastProviderResponseSummary lastProviderResponse,
            String failureReason,
            boolean autoRetrySafe,
            boolean requiresAdminIntervention,
            boolean leaseExpired,
            String lockedBy,
            Instant lockedUntil,
            Instant nextRetryAt,
            Instant createdAt,
            Instant updatedAt,
            Instant sentAt,
            Instant deliveredAt,
            List<NotificationAttemptDto> attempts
    ) {
    }

    public record AdminRetryRequest(
            Boolean confirmDuplicateRisk,
            @NotBlank(message = "Retry reason is required")
            @Size(max = 500, message = "Retry reason must not exceed 500 characters")
            String reason
    ) {
    }

    public record AdminRetryResponse(
            long notificationId,
            NotificationStatus status,
            int reservedAttemptCount,
            String providerMessageId,
            String failureReason,
            Instant updatedAt
    ) {
    }
}
