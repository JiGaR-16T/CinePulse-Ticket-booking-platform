package com.cinepulse.auth;

import com.cinepulse.common.AuthSettings;
import com.cinepulse.common.RedisGuard;
import com.cinepulse.common.RedisKeys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * Authoritative authorization state resolver backed by Redis {@code auth:authz:{userId}}
 * ({@code "{authzVersion}:{isActive}:{role}"}, TTL = {@code authzCacheSeconds}) with
 * automatic fallback to PostgreSQL {@code users JOIN roles} on cache miss or Redis outage.
 */
@Service
public class AuthzCacheService {

    private static final Logger log = LoggerFactory.getLogger(AuthzCacheService.class);

    private static final String LOAD_SQL = """
            SELECT u.authz_version, u.is_active, r.name AS role_name
            FROM public.users u
            INNER JOIN public.roles r ON r.id = u.role_id
            WHERE u.id = ?
            """;

    public record AuthzState(long authzVersion, boolean active, String role) {
    }

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectProvider<JdbcTemplate> jdbcTemplateProvider;
    private final AuthSettings authSettings;
    private final RedisGuard redisGuard;

    public AuthzCacheService(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectProvider<JdbcTemplate> jdbcTemplateProvider,
            AuthSettings authSettings,
            RedisGuard redisGuard
    ) {
        this.redisTemplateProvider = redisTemplateProvider;
        this.jdbcTemplateProvider = jdbcTemplateProvider;
        this.authSettings = authSettings;
        this.redisGuard = redisGuard;
    }

    public Optional<AuthzState> getCurrentAuthzState(long userId) {
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis != null) {
            CacheLookup lookup = redisGuard.callOrFallback(
                    () -> {
                        String raw = redis.opsForValue().get(RedisKeys.authz(userId));
                        if (raw == null) {
                            return CacheLookup.miss();
                        }
                        return parseCached(raw)
                                .map(CacheLookup::hit)
                                .orElseGet(CacheLookup::miss);
                    },
                    CacheLookup::redisUnavailable
            );
            if (lookup.hitState != null) {
                return Optional.of(lookup.hitState);
            }
            Optional<AuthzState> dbState = loadFreshFromDb(userId);
            if (dbState.isPresent() && !lookup.unavailable) {
                writeCacheQuietly(redis, userId, dbState.get());
            }
            return dbState;
        }
        return loadFreshFromDb(userId);
    }

    public Optional<AuthzState> loadFreshFromDb(long userId) {
        JdbcTemplate jdbc = jdbcTemplateProvider.getIfAvailable();
        if (jdbc == null) {
            return Optional.empty();
        }
        List<AuthzState> rows = jdbc.query(
                LOAD_SQL,
                (rs, rowNum) -> new AuthzState(
                        rs.getLong("authz_version"),
                        rs.getBoolean("is_active"),
                        rs.getString("role_name")
                ),
                userId
        );
        return rows.stream().findFirst();
    }

    public void evict(long userId) {
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis == null) {
            return;
        }
        try {
            redis.delete(RedisKeys.authz(userId));
        } catch (DataAccessException | io.lettuce.core.RedisException ex) {
            log.warn("Failed to evict authz cache for userId={} ({})", userId, ex.getClass().getSimpleName());
        }
    }

    private void writeCacheQuietly(StringRedisTemplate redis, long userId, AuthzState state) {
        try {
            String value = state.authzVersion() + ":" + state.active() + ":" + state.role();
            redis.opsForValue().set(
                    RedisKeys.authz(userId),
                    value,
                    Duration.ofSeconds(authSettings.authzCacheSeconds())
            );
        } catch (DataAccessException | io.lettuce.core.RedisException ex) {
            log.warn("Failed to populate authz cache for userId={} ({})", userId, ex.getClass().getSimpleName());
        }
    }

    private static Optional<AuthzState> parseCached(String raw) {
        String[] parts = raw.split(":", 3);
        if (parts.length != 3) {
            return Optional.empty();
        }
        try {
            long version = Long.parseLong(parts[0]);
            boolean active = Boolean.parseBoolean(parts[1]);
            String role = parts[2];
            if (role.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(new AuthzState(version, active, role));
        } catch (NumberFormatException ex) {
            return Optional.empty();
        }
    }

    private record CacheLookup(AuthzState hitState, boolean unavailable) {
        static CacheLookup hit(AuthzState state) {
            return new CacheLookup(state, false);
        }

        static CacheLookup miss() {
            return new CacheLookup(null, false);
        }

        static CacheLookup redisUnavailable() {
            return new CacheLookup(null, true);
        }
    }
}
