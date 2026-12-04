package com.cinepulse.common;

import io.lettuce.core.RedisException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * Sliding-window Redis rate limiter ({@code INCR} + {@code EXPIRE 60}).
 * Uses fail-open ({@code failClosed=false}) by default when Redis is unavailable,
 * with optional {@code failClosed=true} mode for high-sensitivity endpoints when configured.
 */
@Component
public class RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);
    private static final long WINDOW_SECONDS = 60L;

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;

    public RateLimiter(ObjectProvider<StringRedisTemplate> redisTemplateProvider) {
        this.redisTemplateProvider = redisTemplateProvider;
    }

    public void check(String keyPrefix, String id, int maxPerMinute) {
        check(keyPrefix, id, maxPerMinute, false);
    }

    public void check(String keyPrefix, String id, int maxPerMinute, boolean failClosed) {
        String key = RedisKeys.rateLimit(keyPrefix, id);
        StringRedisTemplate template = redisTemplateProvider.getIfAvailable();
        if (template == null) {
            handleRedisUnavailable(keyPrefix, failClosed, "StringRedisTemplate unavailable");
            return;
        }
        try {
            Long count = template.opsForValue().increment(key);
            if (count == null) {
                handleRedisUnavailable(keyPrefix, failClosed, "Null INCR response");
                return;
            }
            if (count == 1L) {
                template.expire(key, Duration.ofSeconds(WINDOW_SECONDS));
            } else {
                Long existingTtl = template.getExpire(key, TimeUnit.SECONDS);
                if (existingTtl == null || existingTtl < 0L) {
                    template.expire(key, Duration.ofSeconds(WINDOW_SECONDS));
                }
            }
            if (count > maxPerMinute) {
                Long ttl = template.getExpire(key, TimeUnit.SECONDS);
                long retryAfter = (ttl != null && ttl > 0L) ? ttl : WINDOW_SECONDS;
                throw new TooManyRequestsException(
                        "Rate limit exceeded for " + keyPrefix + "; retry in " + retryAfter + " seconds",
                        retryAfter
                );
            }
        } catch (DataAccessException | RedisException ex) {
            handleRedisUnavailable(keyPrefix, failClosed, ex.getClass().getSimpleName());
        }
    }

    private static void handleRedisUnavailable(String keyPrefix, boolean failClosed, String reason) {
        if (failClosed) {
            log.warn("Rate limiter unavailable ({}); blocking request (fail-closed) for prefix={}", reason, keyPrefix);
            throw new ServiceUnavailableException("Rate limiting service temporarily unavailable");
        }
        log.warn("Rate limiter unavailable ({}); allowing request (fail-open) for prefix={}", reason, keyPrefix);
    }
}
