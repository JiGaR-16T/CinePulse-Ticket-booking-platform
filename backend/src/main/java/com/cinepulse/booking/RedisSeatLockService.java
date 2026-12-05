package com.cinepulse.booking;

import com.cinepulse.common.ConflictException;
import com.cinepulse.common.RedisGuard;
import com.cinepulse.common.RedisKeys;
import com.cinepulse.common.RedisScripts;
import com.cinepulse.common.ServiceUnavailableException;
import com.cinepulse.config.AppProperties;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.lettuce.core.RedisException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Coordinates ephemeral Redis 7 seat hold locks ({@code SET NX EX}) wrapped by the
 * {@code redisSeatLock} circuit breaker, with ownership-verified Lua compare-and-delete cleanup
 * and HikariCP saturation shedding when Redis is unavailable.
 */
@Service
@Profile("!foundation-smoke")
public class RedisSeatLockService {

    private static final Logger log = LoggerFactory.getLogger(RedisSeatLockService.class);

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final RedisGuard redisGuard;
    private final RedisScripts redisScripts;
    private final DataSource dataSource;
    private final AppProperties appProperties;

    public RedisSeatLockService(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            RedisGuard redisGuard,
            RedisScripts redisScripts,
            @Qualifier("dataSource") DataSource dataSource,
            AppProperties appProperties
    ) {
        this.redisTemplateProvider = redisTemplateProvider;
        this.redisGuard = redisGuard;
        this.redisScripts = redisScripts;
        this.dataSource = dataSource;
        this.appProperties = appProperties;
    }

    public record LockAcquisitionResult(
            List<String> acquiredKeys,
            String lockToken,
            boolean degradedMode
    ) {
        static LockAcquisitionResult degraded(String lockToken) {
            return new LockAcquisitionResult(List.of(), lockToken, true);
        }
    }

    /**
     * Acquires fast-path Redis hold locks in deterministic ascending {@code seatId} order.
     * Any partial {@code NX} collision immediately compare-and-deletes keys acquired by this call
     * and throws {@link ConflictException} ({@code SEAT_UNAVAILABLE}) without hitting PostgreSQL writes.
     * On Redis outages / open circuit breaker, checks DB connection saturation and degrades cleanly
     * to PostgreSQL {@code SELECT ... FOR UPDATE} unless pool utilization exceeds threshold ({@code 503}).
     */
    public LockAcquisitionResult acquireAll(
            long userId,
            UUID idempotencyKey,
            long showId,
            List<Long> sortedSeatIds
    ) {
        String lockToken = RedisKeys.holdValue(userId, idempotencyKey);
        Duration ttl = Duration.ofMinutes(appProperties.booking().holdMinutes());

        return redisGuard.callOrFallback(
                () -> acquireViaRedis(showId, sortedSeatIds, lockToken, ttl),
                () -> {
                    checkDbPoolCapacityOrShed();
                    return LockAcquisitionResult.degraded(lockToken);
                }
        );
    }

    /**
     * Proactively sheds new hold requests before touching PostgreSQL read queries when
     * the {@code redisSeatLock} circuit breaker is already OPEN and Hikari pool utilization
     * meets or exceeds {@code cinepulse.booking.db-pool-shed-threshold}.
     */
    public void shedIfDegradedAndPoolSaturated() {
        if (redisGuard.currentState() == CircuitBreaker.State.OPEN) {
            checkDbPoolCapacityOrShed();
        }
    }

    public void releaseAll(LockAcquisitionResult acquisitionResult) {
        if (acquisitionResult == null || acquisitionResult.acquiredKeys().isEmpty()) {
            return;
        }
        releaseAll(acquisitionResult.acquiredKeys(), acquisitionResult.lockToken());
    }

    public void releaseAll(Collection<String> keys, String expectedToken) {
        if (keys == null || keys.isEmpty() || expectedToken == null) {
            return;
        }
        for (String key : keys) {
            compareAndDeleteQuietly(key, expectedToken);
        }
    }

    public boolean compareAndDeleteQuietly(String key, String expectedToken) {
        if (key == null || expectedToken == null) {
            return false;
        }
        try {
            return redisScripts.executeCompareAndDelete(key, expectedToken);
        } catch (DataAccessException | RedisException | IllegalStateException ex) {
            log.warn("Skipped Redis seat lock cleanup for key={} due to {}", key, ex.getClass().getSimpleName());
            return false;
        }
    }

    private LockAcquisitionResult acquireViaRedis(
            long showId,
            List<Long> sortedSeatIds,
            String lockToken,
            Duration ttl
    ) {
        StringRedisTemplate template = redisTemplateProvider.getIfAvailable();
        if (template == null) {
            log.warn("StringRedisTemplate unavailable; invoking degraded PostgreSQL lock path");
            checkDbPoolCapacityOrShed();
            return LockAcquisitionResult.degraded(lockToken);
        }

        List<String> acquired = new ArrayList<>(sortedSeatIds.size());
        try {
            for (Long seatId : sortedSeatIds) {
                String key = RedisKeys.holdSeat(showId, seatId);
                Boolean locked = template.opsForValue().setIfAbsent(key, lockToken, ttl);
                if (Boolean.TRUE.equals(locked)) {
                    acquired.add(key);
                } else {
                    releaseAll(acquired, lockToken);
                    throw new ConflictException(
                            "SEAT_UNAVAILABLE",
                            "One or more selected seats are temporarily held or unavailable"
                    );
                }
            }
            return new LockAcquisitionResult(List.copyOf(acquired), lockToken, false);
        } catch (DataAccessException | RedisException ex) {
            releaseAll(acquired, lockToken);
            throw ex;
        }
    }

    void checkDbPoolCapacityOrShed() {
        if (!(dataSource instanceof HikariDataSource hikari)) {
            return;
        }
        HikariPoolMXBean pool = hikari.getHikariPoolMXBean();
        int maxPoolSize = hikari.getMaximumPoolSize();
        if (pool == null || maxPoolSize <= 0) {
            return;
        }
        int activeConnections = pool.getActiveConnections();
        double utilization = (double) activeConnections / (double) maxPoolSize;
        double threshold = appProperties.booking().dbPoolShedThreshold();
        if (utilization >= threshold) {
            log.warn(
                    "Shedding degraded-mode seat hold: pool utilization={}/{} ({}%) >= threshold {}%",
                    activeConnections,
                    maxPoolSize,
                    Math.round(utilization * 100.0),
                    Math.round(threshold * 100.0)
            );
            throw new ServiceUnavailableException(
                    "SERVICE_UNAVAILABLE",
                    "Booking service is temporarily at capacity; please retry shortly"
            );
        }
    }
}
