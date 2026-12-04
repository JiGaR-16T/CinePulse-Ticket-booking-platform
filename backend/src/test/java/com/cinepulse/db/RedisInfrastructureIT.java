package com.cinepulse.db;

import com.cinepulse.common.RateLimiter;
import com.cinepulse.common.RedisGuard;
import com.cinepulse.common.RedisKeys;
import com.cinepulse.common.RedisScripts;
import com.cinepulse.common.ServiceUnavailableException;
import com.cinepulse.common.TooManyRequestsException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SpringBootTest
class RedisInfrastructureIT extends AbstractSpringFoundationIT {

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private RedisScripts redisScripts;

    @Autowired
    private RateLimiter rateLimiter;

    @Autowired
    private RedisGuard redisGuard;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @Test
    void redisKeysMatchExactSpecificationFormats() {
        UUID keyUuid = UUID.fromString("11111111-2222-3333-4444-555555555555");
        assertThat(RedisKeys.holdSeat(10L, 25L)).isEqualTo("hold:show:10:seat:25");
        assertThat(RedisKeys.holdValue(42L, keyUuid)).isEqualTo("42:11111111-2222-3333-4444-555555555555");
        assertThat(RedisKeys.citiesAll()).isEqualTo("cache:cities:all");
        assertThat(RedisKeys.moviesByCityPage(3L, 2)).isEqualTo("cache:movies:city:3:p:2");
        assertThat(RedisKeys.rateLimitLogin("127.0.0.1")).isEqualTo("ratelimit:login:127.0.0.1");
        assertThat(RedisKeys.rateLimitHold(42L)).isEqualTo("ratelimit:hold:42");
        assertThat(RedisKeys.refreshToken("abc123")).isEqualTo("auth:refresh:abc123");
        assertThat(RedisKeys.userTokens(42L)).isEqualTo("auth:user_tokens:42");
        assertThat(RedisKeys.authz(42L)).isEqualTo("auth:authz:42");
        assertThat(RedisKeys.passwordReset("hash999")).isEqualTo("auth:pwreset:hash999");
    }

    @Test
    void compareAndDeleteDeletesOnlyWhenExpectedValueMatches() {
        String key = RedisKeys.holdSeat(999L, 888L);
        String ownerValue = RedisKeys.holdValue(7L, UUID.randomUUID());
        stringRedisTemplate.opsForValue().set(key, ownerValue, Duration.ofSeconds(600));

        boolean deletedWrong = redisScripts.executeCompareAndDelete(key, "999:wrong-owner");
        assertThat(deletedWrong).isFalse();
        assertThat(stringRedisTemplate.opsForValue().get(key)).isEqualTo(ownerValue);

        boolean deletedMatch = redisScripts.executeCompareAndDelete(key, ownerValue);
        assertThat(deletedMatch).isTrue();
        assertThat(stringRedisTemplate.opsForValue().get(key)).isNull();
    }

    @Test
    void rateLimiterBlocksExceedingRequestsWithRetryAfter() {
        String bucketId = "test-user-" + UUID.randomUUID();
        rateLimiter.check("hold", bucketId, 3);
        rateLimiter.check("hold", bucketId, 3);
        rateLimiter.check("hold", bucketId, 3);

        assertThatThrownBy(() -> rateLimiter.check("hold", bucketId, 3))
                .isInstanceOf(TooManyRequestsException.class)
                .satisfies(ex -> {
                    TooManyRequestsException rateEx = (TooManyRequestsException) ex;
                    assertThat(rateEx.getRetryAfterSeconds()).isBetween(1L, 60L);
                });
    }

    @Test
    void circuitBreakerOpensAfterConfiguredFailuresAndInvokesFallbackDirectly() {
        CircuitBreaker cb = circuitBreakerRegistry.circuitBreaker(RedisGuard.CIRCUIT_BREAKER_NAME);
        cb.reset();
        try {
            AtomicInteger redisInvocations = new AtomicInteger();

            for (int i = 0; i < 5; i++) {
                String result = redisGuard.callOrFallback(
                        () -> {
                            redisInvocations.incrementAndGet();
                            throw new RedisConnectionFailureException("Simulated Redis outage");
                        },
                        () -> "pg-fallback-" + redisInvocations.get()
                );
                assertThat(result).startsWith("pg-fallback-");
            }

            assertThat(redisGuard.currentState()).isEqualTo(CircuitBreaker.State.OPEN);
            int countBeforeOpenCall = redisInvocations.get();

            String openResult = redisGuard.callOrFallback(
                    () -> {
                        redisInvocations.incrementAndGet();
                        return "redis-ok";
                    },
                    () -> "pg-fallback-open"
            );
            assertThat(openResult).isEqualTo("pg-fallback-open");
            assertThat(redisInvocations.get()).isEqualTo(countBeforeOpenCall);
        } finally {
            cb.reset();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void rateLimiterFailOpenAllowsAndFailClosedBlocksWhenRedisIsDown() {
        StringRedisTemplate failingTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(failingTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.increment(anyString())).thenThrow(new RedisConnectionFailureException("Redis unreachable"));

        ObjectProvider<StringRedisTemplate> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(failingTemplate);
        RateLimiter outageLimiter = new RateLimiter(provider);

        assertThatCode(() -> outageLimiter.check("hold", "user-1", 5))
                .doesNotThrowAnyException();

        assertThatThrownBy(() -> outageLimiter.check("login", "127.0.0.1", 5, true))
                .isInstanceOf(ServiceUnavailableException.class);
    }
}
