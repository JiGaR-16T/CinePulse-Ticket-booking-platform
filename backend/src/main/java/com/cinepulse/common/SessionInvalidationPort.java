package com.cinepulse.common;

/**
 * Cross-module contract for synchronously evicting authorization state cache and revoking active
 * refresh token families whenever privilege or credential state changes.
 */
public interface SessionInvalidationPort {

    void evictAuthzCache(long userId);

    void revokeAllRefreshTokens(long userId);
}
