package com.cinepulse.catalog;

import com.cinepulse.catalog.CatalogDtos.CityDto;
import com.cinepulse.catalog.CatalogDtos.MovieCardDto;
import com.cinepulse.common.PageResponse;
import com.cinepulse.common.RedisGuard;
import com.cinepulse.common.RedisKeys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Manual fail-open Redis 7 catalog cache backed by {@link RedisGuard}.
 * Caches unfiltered city list ({@code cache:cities:all}, 3600s) and default city movie listing
 * ({@code cache:movies:city:{cityId}:p:{p}}, 300s), evicting with {@code SCAN} (never {@code KEYS}).
 */
@Service
public class CatalogCacheService {

    public static final Duration CITIES_TTL = Duration.ofSeconds(3600);
    public static final Duration MOVIES_DEFAULT_TTL = Duration.ofSeconds(300);

    private static final Logger log = LoggerFactory.getLogger(CatalogCacheService.class);
    private static final TypeReference<List<CityDto>> CITY_LIST_TYPE = new TypeReference<>() { };
    private static final TypeReference<PageResponse<MovieCardDto>> MOVIE_PAGE_TYPE = new TypeReference<>() { };

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final JsonMapper jsonMapper;
    private final RedisGuard redisGuard;

    public CatalogCacheService(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            JsonMapper jsonMapper,
            RedisGuard redisGuard
    ) {
        this.redisTemplateProvider = redisTemplateProvider;
        this.jsonMapper = jsonMapper;
        this.redisGuard = redisGuard;
    }

    public List<CityDto> getOrLoadCities(Supplier<List<CityDto>> loader) {
        String key = RedisKeys.citiesAll();
        Optional<List<CityDto>> cached = readJson(key, CITY_LIST_TYPE);
        if (cached.isPresent()) {
            return cached.get();
        }
        List<CityDto> loaded = loader.get();
        writeJson(key, loaded, CITIES_TTL);
        return loaded;
    }

    public PageResponse<MovieCardDto> getOrLoadDefaultMoviesPage(
            long cityId,
            int page,
            Supplier<PageResponse<MovieCardDto>> loader
    ) {
        String key = RedisKeys.moviesByCityPage(cityId, page);
        Optional<PageResponse<MovieCardDto>> cached = readJson(key, MOVIE_PAGE_TYPE);
        if (cached.isPresent()) {
            return cached.get();
        }
        PageResponse<MovieCardDto> loaded = loader.get();
        writeJson(key, loaded, MOVIES_DEFAULT_TTL);
        return loaded;
    }

    public void evictCatalogCachesAfterCommit() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    evictCatalogCachesNow();
                }
            });
        } else {
            evictCatalogCachesNow();
        }
    }

    public void evictCatalogCachesNow() {
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis == null) {
            return;
        }
        redisGuard.callOrFallback(
                () -> {
                    redis.execute((RedisCallback<Void>) connection -> {
                        List<byte[]> keys = new ArrayList<>();
                        keys.add(RedisKeys.citiesAll().getBytes(StandardCharsets.UTF_8));
                        ScanOptions options = ScanOptions.scanOptions()
                                .match("cache:movies:city:*")
                                .count(200)
                                .build();
                        try (Cursor<byte[]> cursor = connection.keyCommands().scan(options)) {
                            while (cursor.hasNext()) {
                                keys.add(cursor.next());
                            }
                        }
                        if (!keys.isEmpty()) {
                            connection.keyCommands().del(keys.toArray(new byte[0][]));
                        }
                        return null;
                    });
                    return true;
                },
                () -> {
                    log.warn("Skipped Redis catalog cache eviction due to Redis fallback");
                    return false;
                }
        );
    }

    private <T> Optional<T> readJson(String key, TypeReference<T> typeRef) {
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis == null) {
            return Optional.empty();
        }
        String raw = redisGuard.callOrFallback(
                () -> redis.opsForValue().get(key),
                () -> null
        );
        if (raw == null) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(jsonMapper.readValue(raw, typeRef));
        } catch (RuntimeException ex) {
            log.warn("Corrupt catalog cache entry for key={}; ignoring and reloading from DB", key);
            return Optional.empty();
        }
    }

    private void writeJson(String key, Object value, Duration ttl) {
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis == null) {
            return;
        }
        final String serialized;
        try {
            serialized = jsonMapper.writeValueAsString(value);
        } catch (RuntimeException ex) {
            log.warn("Failed to serialize catalog cache entry for key={}", key);
            return;
        }
        redisGuard.callOrFallback(
                () -> {
                    redis.opsForValue().set(key, serialized, ttl);
                    return true;
                },
                () -> false
        );
    }
}
