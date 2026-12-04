package com.cinepulse.common;

import java.util.List;

/**
 * Immutable authentication/security configuration projection passed from {@code com.cinepulse.config}
 * without introducing cross-module cycles back into {@code com.cinepulse.config}.
 */
public record AuthSettings(
        String jwtSecret,
        String refreshTokenPepper,
        List<String> corsAllowedOrigins,
        List<String> mobileAllowedOrigins,
        boolean cookieSecure,
        int accessTokenMinutes,
        int refreshTokenDays,
        int authzCacheSeconds,
        int loginRateLimitPerMinute,
        int forgotPasswordRateLimitPerMinute,
        long passwordResetTtlSeconds
) {
    public AuthSettings {
        corsAllowedOrigins = corsAllowedOrigins == null ? List.of() : List.copyOf(corsAllowedOrigins);
        mobileAllowedOrigins = mobileAllowedOrigins == null ? List.of() : List.copyOf(mobileAllowedOrigins);
    }

    @Override
    public String toString() {
        return "AuthSettings[accessTokenMinutes=" + accessTokenMinutes
                + ", refreshTokenDays=" + refreshTokenDays
                + ", authzCacheSeconds=" + authzCacheSeconds
                + ", passwordResetTtlSeconds=" + passwordResetTtlSeconds
                + ", secrets=[REDACTED]]";
    }
}
