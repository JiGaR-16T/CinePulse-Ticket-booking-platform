package com.cinepulse.notification;

import java.util.List;

/**
 * Outbound WhatsApp Cloud API dispatch payload constructed exclusively from DB entities and server config.
 */
public record WhatsAppSendRequest(
        long notificationId,
        int attemptSeq,
        String recipientE164,
        String renderedMessage,
        String templateName,
        boolean useTemplate,
        List<String> templateVariables,
        String bizOpaqueCallbackData
) {
    public WhatsAppSendRequest {
        templateVariables = templateVariables == null ? List.of() : List.copyOf(templateVariables);
    }
}
