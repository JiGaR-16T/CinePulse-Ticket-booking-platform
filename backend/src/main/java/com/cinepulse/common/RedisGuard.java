package com.cinepulse.common;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.lettuce.core.RedisException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

/**
 * Resilience4j circuit breaker wrapper around Redis operations ({@code redisSeatLock}),
 * degrading cleanly to PostgreSQL fallback when Redis experiences connection or timeout failures.
 */
@Component
public class RedisGuard {

    public static final String CIRCUIT_BREAKER_NAME = "redisSeatLock";

    private static final Logger log = LoggerFactory.getLogger(RedisGuard.class);

    private final CircuitBreaker circuitBreaker;

    public RedisGuard(CircuitBreakerRegistry circuitBreakerRegistry) {
        this.circuitBreaker = circuitBreakerRegistry.circuitBreaker(CIRCUIT_BREAKER_NAME);
    }

    public <T> T callOrFallback(Supplier<T> redisCall, Supplier<T> fallback) {
        Supplier<T> guarded = CircuitBreaker.decorateSupplier(circuitBreaker, redisCall);
        try {
            return guarded.get();
        } catch (CallNotPermittedException ex) {
            log.warn("Redis circuit breaker '{}' is OPEN; invoking PostgreSQL fallback", CIRCUIT_BREAKER_NAME);
            return fallback.get();
        } catch (DataAccessException | RedisException ex) {
            log.warn("Redis operation failed ({}); invoking PostgreSQL fallback", ex.getClass().getSimpleName());
            return fallback.get();
        }
    }

    public CircuitBreaker.State currentState() {
        return circuitBreaker.getState();
    }
}
