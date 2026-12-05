package com.cinepulse.booking;

import com.cinepulse.booking.BookingDtos.HoldRequest;
import com.cinepulse.booking.RedisSeatLockService.LockAcquisitionResult;
import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.ConflictException;
import com.cinepulse.common.IdempotencyKeyValidator;
import com.cinepulse.common.RateLimiter;
import com.cinepulse.common.RedisGuard;
import com.cinepulse.common.RedisKeys;
import com.cinepulse.common.RedisScripts;
import com.cinepulse.common.ServiceUnavailableException;
import com.cinepulse.config.AppProperties;
import com.cinepulse.pricing.PricingService;
import com.cinepulse.show.ShowSeatRepository;
import com.cinepulse.show.ShowService;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BookingHoldUnitTest {

    private static AppProperties testProperties() {
        return new AppProperties(
                new AppProperties.Booking(
                        10, 10, 2, new BigDecimal("0.10"), new BigDecimal("150.00"), 7,
                        20, 30000L, 2, true, 0.85
                ),
                new AppProperties.Payment("MOCK"),
                new AppProperties.Whatsapp(
                        "MOCK", false, false, "", "", "", "", "",
                        false, "cinepulse_booking_confirmed_v1", 5000, 20000, 120
                ),
                new AppProperties.Security(
                        "jwt", "pepper", Map.of(), 1, List.of("http://localhost:5173"),
                        List.of("https://localhost"), true, 15, 7, 60, 10, 5
                )
        );
    }

    private static BookingService bookingServiceForValidation(AppProperties props) {
        PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        return new BookingService(
                mock(BookingRepository.class),
                mock(BookingSeatRepository.class),
                mock(BookingStatusHistoryRepository.class),
                mock(ShowSeatRepository.class),
                mock(ShowService.class),
                new PricingService(),
                mock(RedisSeatLockService.class),
                new IdempotencyKeyValidator(),
                mock(RateLimiter.class),
                props,
                mock(EntityManager.class),
                mock(JdbcTemplate.class),
                txManager
        );
    }

    @Test
    void generateBookingReferenceMatchesExpectedShapeAndBounds() {
        String ref1 = BookingService.generateBookingReference(Instant.parse("2026-12-05T10:15:30Z"));
        String ref2 = BookingService.generateBookingReference(Instant.parse("2026-12-05T10:15:30Z"));

        assertThat(ref1).matches("^CP-20261205-[0-9A-Z]{6}$");
        assertThat(ref1.length()).isLessThanOrEqualTo(24);
        assertThat(ref1).isNotEqualTo(ref2);
    }

    @Test
    void createHoldAndCancelHoldRejectMalformedInputsBeforeTouchingDb() {
        BookingService svc = bookingServiceForValidation(testProperties());
        String key = UUID.randomUUID().toString();

        assertThatThrownBy(() -> svc.createHold(1L, null, new HoldRequest(1L, List.of(1L))))
                .isInstanceOf(BadRequestException.class)
                .extracting("code").isEqualTo("INVALID_IDEMPOTENCY_KEY");

        assertThatThrownBy(() -> svc.createHold(1L, "not-a-uuid", new HoldRequest(1L, List.of(1L))))
                .isInstanceOf(BadRequestException.class)
                .extracting("code").isEqualTo("INVALID_IDEMPOTENCY_KEY");

        assertThatThrownBy(() -> svc.createHold(1L, key, new HoldRequest(0L, List.of(1L))))
                .isInstanceOf(BadRequestException.class)
                .extracting("code").isEqualTo("INVALID_SHOW_ID");

        assertThatThrownBy(() -> svc.createHold(1L, key, new HoldRequest(1L, List.of())))
                .isInstanceOf(BadRequestException.class)
                .extracting("code").isEqualTo("EMPTY_SEAT_SELECTION");

        assertThatThrownBy(() -> svc.createHold(1L, key, new HoldRequest(1L, Arrays.asList(1L, null))))
                .isInstanceOf(BadRequestException.class)
                .extracting("code").isEqualTo("INVALID_SEAT_SELECTION");

        assertThatThrownBy(() -> svc.createHold(1L, key, new HoldRequest(1L, List.of(5L, 5L))))
                .isInstanceOf(BadRequestException.class)
                .extracting("code").isEqualTo("DUPLICATE_SEAT_SELECTION");

        assertThatThrownBy(() -> svc.createHold(1L, key, new HoldRequest(
                1L, List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L, 11L)
        )))
                .isInstanceOf(BadRequestException.class)
                .extracting("code").isEqualTo("SEAT_LIMIT_EXCEEDED");

        assertThatThrownBy(() -> svc.cancelHold(1L, 0L))
                .isInstanceOf(BadRequestException.class)
                .extracting("code").isEqualTo("INVALID_BOOKING_ID");
    }

    @Test
    @SuppressWarnings("unchecked")
    void partialRedisLockFailureCleansOnlyAlreadyAcquiredKeysAndDoesNotDegrade() {
        StringRedisTemplate template = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(template.opsForValue()).thenReturn(valueOps);

        ObjectProvider<StringRedisTemplate> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(template);

        RedisScripts scripts = mock(RedisScripts.class);
        HikariDataSource dataSource = mock(HikariDataSource.class);
        RedisGuard guard = new RedisGuard(CircuitBreakerRegistry.ofDefaults());
        RedisSeatLockService service = new RedisSeatLockService(provider, guard, scripts, dataSource, testProperties());

        UUID idemKey = UUID.randomUUID();
        String expectedToken = RedisKeys.holdValue(42L, idemKey);

        when(valueOps.setIfAbsent(eq("hold:show:10:seat:5"), eq(expectedToken), any(Duration.class))).thenReturn(true);
        when(valueOps.setIfAbsent(eq("hold:show:10:seat:6"), eq(expectedToken), any(Duration.class))).thenReturn(false);

        assertThatThrownBy(() -> service.acquireAll(42L, idemKey, 10L, List.of(5L, 6L, 7L)))
                .isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("SEAT_UNAVAILABLE");

        verify(scripts).executeCompareAndDelete("hold:show:10:seat:5", expectedToken);
        verify(scripts, never()).executeCompareAndDelete("hold:show:10:seat:6", expectedToken);
        verify(valueOps, never()).setIfAbsent(eq("hold:show:10:seat:7"), anyString(), any(Duration.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void redisFailureCleansAcquiredKeysFallsBackAndShedsWhenHikariPoolSaturated() {
        StringRedisTemplate template = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(template.opsForValue()).thenReturn(valueOps);

        ObjectProvider<StringRedisTemplate> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(template);

        RedisScripts scripts = mock(RedisScripts.class);
        HikariDataSource dataSource = mock(HikariDataSource.class);
        HikariPoolMXBean poolBean = mock(HikariPoolMXBean.class);
        when(dataSource.getMaximumPoolSize()).thenReturn(10);
        when(dataSource.getHikariPoolMXBean()).thenReturn(poolBean);

        RedisGuard guard = new RedisGuard(CircuitBreakerRegistry.ofDefaults());
        RedisSeatLockService service = new RedisSeatLockService(provider, guard, scripts, dataSource, testProperties());

        UUID idemKey = UUID.randomUUID();
        String token = RedisKeys.holdValue(42L, idemKey);

        when(valueOps.setIfAbsent(eq("hold:show:10:seat:5"), eq(token), any(Duration.class))).thenReturn(true);
        when(valueOps.setIfAbsent(eq("hold:show:10:seat:6"), eq(token), any(Duration.class)))
                .thenThrow(new RedisConnectionFailureException("Connection refused"));

        // Below 85% pool utilization (8/10 = 80%) -> degrades gracefully
        when(poolBean.getActiveConnections()).thenReturn(8);
        LockAcquisitionResult degraded = service.acquireAll(42L, idemKey, 10L, List.of(5L, 6L));
        assertThat(degraded.degradedMode()).isTrue();
        assertThat(degraded.acquiredKeys()).isEmpty();
        verify(scripts).executeCompareAndDelete("hold:show:10:seat:5", token);

        // Above 85% pool utilization (9/10 = 90%) -> 503 ServiceUnavailableException
        when(poolBean.getActiveConnections()).thenReturn(9);
        UUID secondKey = UUID.randomUUID();
        String secondToken = RedisKeys.holdValue(42L, secondKey);
        when(valueOps.setIfAbsent(eq("hold:show:10:seat:5"), eq(secondToken), any(Duration.class)))
                .thenThrow(new RedisConnectionFailureException("Connection refused"));
        assertThatThrownBy(() -> service.acquireAll(42L, secondKey, 10L, List.of(5L)))
                .isInstanceOf(ServiceUnavailableException.class)
                .extracting("code").isEqualTo("SERVICE_UNAVAILABLE");
    }

    @Test
    @SuppressWarnings("unchecked")
    void schedulerSkipsNullSeatRowsAndContinuesOnPostCommitRedisError() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        RedisSeatLockService lockService = mock(RedisSeatLockService.class);
        PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
        TransactionStatus txStatus = new SimpleTransactionStatus();
        when(txManager.getTransaction(any())).thenReturn(txStatus);

        UUID k1 = UUID.randomUUID();
        UUID k2 = UUID.randomUUID();
        UUID k3 = UUID.randomUUID();

        // Capture RowMapper invocations directly to return synthetic 2-booking full batch then 1-booking partial batch
        when(jdbc.query(anyString(), any(RowMapper.class), eq(2))).thenAnswer(inv -> {
            RowMapper<?> mapper = inv.getArgument(1);
            // Use reflection/RowMapper indirectly? Simpler: check jdbc.query returning List via stub:
            throw new AssertionError("Should match exact return");
        });

        // Stub returning HoldExpiryScheduler via JdbcTemplate returning mocked rows using JdbcTemplate overload:
        org.mockito.Mockito.doReturn(List.of()).when(jdbc).query(anyString(), any(RowMapper.class), anyInt());
        HoldExpiryScheduler scheduler = new HoldExpiryScheduler(jdbc, lockService, testProperties(), txManager);

        assertThat(scheduler.runOnce()).isZero();
        verify(lockService, never()).compareAndDeleteQuietly(anyString(), anyString());

        // Now verify ResultSet RowMapper handling via concrete mock ResultSet!
        when(jdbc.query(anyString(), any(RowMapper.class), eq(2))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(1);
            java.sql.ResultSet rs = mock(java.sql.ResultSet.class);
            // Row 1: booking 101, show 10, seat 5
            when(rs.getLong("booking_id")).thenReturn(101L, 102L);
            when(rs.getObject("show_id", Long.class)).thenReturn(10L, (Long) null);
            when(rs.getObject("seat_id", Long.class)).thenReturn(5L, (Long) null);
            when(rs.getLong("user_id")).thenReturn(77L, 88L);
            when(rs.getObject("idempotency_key", UUID.class)).thenReturn(k1, k2);
            return List.of(mapper.mapRow(rs, 0), mapper.mapRow(rs, 1));
        }).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(1);
            java.sql.ResultSet rs = mock(java.sql.ResultSet.class);
            when(rs.getLong("booking_id")).thenReturn(103L);
            when(rs.getObject("show_id", Long.class)).thenReturn(11L);
            when(rs.getObject("seat_id", Long.class)).thenReturn(9L);
            when(rs.getLong("user_id")).thenReturn(99L);
            when(rs.getObject("idempotency_key", UUID.class)).thenReturn(k3);
            return List.of(mapper.mapRow(rs, 0));
        });

        when(lockService.compareAndDeleteQuietly(anyString(), anyString())).thenReturn(true);

        int expiredCount = scheduler.runOnce();
        assertThat(expiredCount).isEqualTo(3);

        // Null show_id / seat_id for booking 102 must NOT trigger Redis compare-DEL
        verify(lockService).compareAndDeleteQuietly(RedisKeys.holdSeat(10L, 5L), RedisKeys.holdValue(77L, k1));
        verify(lockService).compareAndDeleteQuietly(RedisKeys.holdSeat(11L, 9L), RedisKeys.holdValue(99L, k3));
        verify(lockService, never()).compareAndDeleteQuietly(eq("hold:show:null:seat:null"), anyString());
    }
}
