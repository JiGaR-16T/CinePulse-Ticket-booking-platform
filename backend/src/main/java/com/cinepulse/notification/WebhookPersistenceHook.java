package com.cinepulse.notification;

/**
 * Optional hook for deterministic DB persistence failure simulation during webhook ingestion
 * (no-op when no bean is registered).
 */
@FunctionalInterface
public interface WebhookPersistenceHook {

    void beforeEventPersist(String eventDedupKey);
}
