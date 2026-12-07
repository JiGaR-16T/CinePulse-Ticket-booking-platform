package com.cinepulse.notification;

/**
 * Transport abstraction for outbound WhatsApp Cloud API delivery (enabled in {@code TEST} mode only).
 */
public interface WhatsAppClient {

    WhatsAppSendResult sendBookingConfirmation(WhatsAppSendRequest request);
}
