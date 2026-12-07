package com.cinepulse.notification;

/**
 * Optional hook for deterministic rollback testing during webhook reconciliation
 * (no-op when no bean is registered).
 */
@FunctionalInterface
public interface ReconcilerUpdateHook {

    void beforeNotificationUpdate(long notificationId, String eventDedupKey, NotificationStatus targetStatus);
}
