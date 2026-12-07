package com.cinepulse.notification;

/**
 * Reconciliation hook invoked by active or stale outbox workers once a provider message ID
 * ({@code wamid}) is persisted or observed. Default no-op implementation is active until
 * Prompt #14 installs {@code WhatsAppWebhookReconciler}.
 */
public interface WebhookReconciliationTrigger {

    void reconcileAfterWamid(long notificationId, String providerMessageId);
}
