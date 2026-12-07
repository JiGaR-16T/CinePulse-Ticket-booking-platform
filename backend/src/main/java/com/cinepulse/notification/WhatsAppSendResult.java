package com.cinepulse.notification;

/**
 * Normalized outcome of a single external HTTP dispatch attempt via {@link WhatsAppClient}.
 */
public record WhatsAppSendResult(
        NotificationStatus outcomeStatus,
        boolean autoRetrySafe,
        Integer httpStatus,
        String providerStatus,
        String providerMessageId,
        String errorCode,
        String errorDetail
) {
}
