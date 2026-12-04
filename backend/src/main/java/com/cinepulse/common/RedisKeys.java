package com.cinepulse.common;

import java.util.UUID;

/**
 * Canonical Redis 7 keyspace builder matching Prompt #6 decisions and spec Section 8.7.
 */
public final class RedisKeys {

    private RedisKeys() {
    }

    public static String holdSeat(long showId, long seatId) {
        return "hold:show:" + showId + ":seat:" + seatId;
    }

    public static String holdValue(long userId, UUID idempotencyKey) {
        return userId + ":" + idempotencyKey;
    }

    public static String citiesAll() {
        return "cache:cities:all";
    }

    public static String moviesByCityPage(long cityId, int page) {
        return "cache:movies:city:" + cityId + ":p:" + page;
    }

    public static String rateLimitLogin(String ip) {
        return rateLimit("login", ip);
    }

    public static String rateLimitForgot(String ip) {
        return rateLimit("forgot", ip);
    }

    public static String rateLimitHold(long userId) {
        return rateLimit("hold", String.valueOf(userId));
    }

    public static String rateLimit(String prefix, String id) {
        return "ratelimit:" + prefix + ":" + id;
    }

    public static String refreshToken(String sha256Token) {
        return "auth:refresh:" + sha256Token;
    }

    public static String usedRefreshToken(String sha256Token) {
        return "auth:refresh_used:" + sha256Token;
    }

    public static String userTokens(long userId) {
        return "auth:user_tokens:" + userId;
    }

    public static String authz(long userId) {
        return "auth:authz:" + userId;
    }

    public static String passwordReset(String hash) {
        return "auth:pwreset:" + hash;
    }
}
