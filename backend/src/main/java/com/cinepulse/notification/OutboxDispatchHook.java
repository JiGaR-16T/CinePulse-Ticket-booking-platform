package com.cinepulse.notification;

/**
 * Optional dispatch lifecycle hook (no-op when no bean is registered; allows deterministic
 * test instrumentation right after attempt-sequence reservation commit).
 */
@FunctionalInterface
public interface OutboxDispatchHook {

    void afterAttemptReserved(long notificationId, int attemptSeq);
}
