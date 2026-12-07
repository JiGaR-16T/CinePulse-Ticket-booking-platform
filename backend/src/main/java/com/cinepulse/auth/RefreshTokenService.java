package com.cinepulse.auth;

import com.cinepulse.common.AuthSettings;
import com.cinepulse.common.ForbiddenException;
import com.cinepulse.common.RedisKeys;
import com.cinepulse.common.RedisScripts;
import com.cinepulse.common.ServiceUnavailableException;
import com.cinepulse.common.SessionInvalidationPort;
import com.cinepulse.common.UnauthorizedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Set;

/**
 * Redis-backed rotating refresh token service ({@code auth:refresh:{hash}}, {@code auth:user_tokens:{userId}},
 * {@code auth:refresh_used:{hash}}) using atomic Lua consumption and whole-family revocation on replay.
 */
@Service
public class RefreshTokenService implements SessionInvalidationPort {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final int TOKEN_BYTES = 32;

    public record RotatedSession(long userId, String role, long authzVersion, String newRefreshToken) {
    }

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final RedisScripts redisScripts;
    private final AuthzCacheService authzCacheService;
    private final AuthSettings authSettings;

    public RefreshTokenService(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            RedisScripts redisScripts,
            AuthzCacheService authzCacheService,
            AuthSettings authSettings
    ) {
        this.redisTemplateProvider = redisTemplateProvider;
        this.redisScripts = redisScripts;
        this.authzCacheService = authzCacheService;
        this.authSettings = authSettings;
    }

    public String issueToken(long userId) {
        StringRedisTemplate redis = requireRedis();
        String rawToken = generateOpaqueToken();
        String hash = hashToken(rawToken);
        try {
            storeActiveHash(redis, userId, hash);
        } catch (DataAccessException | io.lettuce.core.RedisException ex) {
            log.warn("Failed to store issued refresh token in Redis ({})", ex.getClass().getSimpleName());
            throw new ServiceUnavailableException("Session store temporarily unavailable");
        }
        return rawToken;
    }

    public RotatedSession rotateToken(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new UnauthorizedException("INVALID_REFRESH_TOKEN", "Refresh token is required");
        }
        StringRedisTemplate redis = requireRedis();
        String oldHash = hashToken(rawToken);
        long ttlSeconds = Duration.ofDays(authSettings.refreshTokenDays()).toSeconds();

        final String consumeResult;
        try {
            consumeResult = redisScripts.executeConsumeRefreshForRotation(
                    RedisKeys.refreshToken(oldHash),
                    RedisKeys.usedRefreshToken(oldHash),
                    ttlSeconds
            );
        } catch (DataAccessException | io.lettuce.core.RedisException | IllegalStateException ex) {
            log.warn("Failed to rotate refresh token in Redis ({})", ex.getClass().getSimpleName());
            throw new ServiceUnavailableException("Session store temporarily unavailable");
        }
        if (consumeResult == null) {
            throw new UnauthorizedException("INVALID_REFRESH_TOKEN", "Invalid or expired refresh token");
        }
        if (consumeResult.startsWith("REPLAY:")) {
            long replayUserId = Long.parseLong(consumeResult.substring("REPLAY:".length()));
            log.warn("Refresh token replay detected for userId={}; revoking token family", replayUserId);
            revokeAllRefreshTokens(replayUserId);
            throw new UnauthorizedException(
                    "REFRESH_TOKEN_REUSE_DETECTED",
                    "Refresh token reuse detected; all sessions have been revoked"
            );
        }

        long userId = Long.parseLong(consumeResult);
        try {
            redis.opsForSet().remove(RedisKeys.userTokens(userId), oldHash);
        } catch (DataAccessException | io.lettuce.core.RedisException ex) {
            log.warn("Failed to remove old refresh hash from user set for userId={}", userId);
        }

        AuthzCacheService.AuthzState current = authzCacheService.loadFreshFromDb(userId)
                .orElseThrow(() -> new UnauthorizedException("INVALID_REFRESH_TOKEN", "User account no longer exists"));
        if (!current.active()) {
            revokeAllRefreshTokens(userId);
            throw new ForbiddenException("ACCOUNT_DEACTIVATED", "Account is deactivated");
        }

        String newRawToken = generateOpaqueToken();
        String newHash = hashToken(newRawToken);
        try {
            storeActiveHash(redis, userId, newHash);
        } catch (DataAccessException | io.lettuce.core.RedisException ex) {
            log.warn("Failed to persist rotated refresh token in Redis for userId={} ({})", userId, ex.getClass().getSimpleName());
            throw new ServiceUnavailableException("Session store temporarily unavailable");
        }
        return new RotatedSession(userId, current.role(), current.authzVersion(), newRawToken);
    }

    public Long revokeSingleToken(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return null;
        }
        StringRedisTemplate redis = requireRedis();
        String hash = hashToken(rawToken);
        String key = RedisKeys.refreshToken(hash);
        final String uidStr;
        try {
            uidStr = redis.opsForValue().getAndDelete(key);
        } catch (DataAccessException | io.lettuce.core.RedisException ex) {
            log.warn("Failed to revoke refresh token in Redis ({})", ex.getClass().getSimpleName());
            throw new ServiceUnavailableException("Session store temporarily unavailable");
        }
        if (uidStr == null) {
            return null;
        }
        long userId = Long.parseLong(uidStr);
        try {
            redis.opsForSet().remove(RedisKeys.userTokens(userId), hash);
        } catch (DataAccessException | io.lettuce.core.RedisException ex) {
            log.warn("Failed to remove revoked refresh hash from user set for userId={}", userId);
        }
        return userId;
    }

    @Override
    public void evictAuthzCache(long userId) {
        authzCacheService.evict(userId);
    }

    @Override
    public void revokeAllRefreshTokens(long userId) {
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis == null) {
            return;
        }
        try {
            String userSetKey = RedisKeys.userTokens(userId);
            Set<String> hashes = redis.opsForSet().members(userSetKey);
            if (hashes != null && !hashes.isEmpty()) {
                for (String hash : hashes) {
                    redis.delete(RedisKeys.refreshToken(hash));
                }
            }
            redis.delete(userSetKey);
        } catch (DataAccessException | io.lettuce.core.RedisException ex) {
            log.warn("Failed to revoke refresh token family for userId={} ({})", userId, ex.getClass().getSimpleName());
        }
    }

    public String hashToken(String rawToken) {
        return sha256Hex(authSettings.refreshTokenPepper() + ":" + rawToken);
    }

    public static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    public static String generateOpaqueToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private void storeActiveHash(StringRedisTemplate redis, long userId, String hash) {
        Duration ttl = Duration.ofDays(authSettings.refreshTokenDays());
        redis.opsForValue().set(RedisKeys.refreshToken(hash), String.valueOf(userId), ttl);
        String userSetKey = RedisKeys.userTokens(userId);
        redis.opsForSet().add(userSetKey, hash);
        redis.expire(userSetKey, ttl);
    }

    private StringRedisTemplate requireRedis() {
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis == null) {
            throw new ServiceUnavailableException("Session store temporarily unavailable");
        }
        return redis;
    }
}
