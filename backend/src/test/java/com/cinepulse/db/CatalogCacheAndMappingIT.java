package com.cinepulse.db;

import com.cinepulse.catalog.CatalogCacheService;
import com.cinepulse.catalog.CatalogDtos.CityDto;
import com.cinepulse.common.RedisGuard;
import com.cinepulse.common.RedisKeys;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class CatalogCacheAndMappingIT extends AbstractSpringFoundationIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private CatalogCacheService cacheService;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    private String adminToken;

    @BeforeEach
    void setupAdminAndClearCache() throws Exception {
        stringRedisTemplate.delete("ratelimit:login:127.0.0.1");
        cacheService.evictCatalogCachesNow();

        String email = "cache_admin_" + UUID.randomUUID().toString().substring(0, 8) + "@cinepulse.local";
        String hash = new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, 12).encode("Password123");
        long uid = APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, NULL)",
                Long.class,
                "Cache Admin",
                email,
                hash
        );
        Long adminRoleId = SUPERUSER_JDBC.queryForObject("SELECT id FROM public.roles WHERE name = 'ADMIN'", Long.class);
        SUPERUSER_JDBC.update("UPDATE public.users SET role_id = ?, authz_version = authz_version + 1 WHERE id = ?", adminRoleId, uid);

        MvcResult login = mockMvc.perform(post("/api/v1/mobile/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        adminToken = jsonMapper.readTree(login.getResponse().getContentAsString()).get("accessToken").asText();
    }

    @Test
    void citiesAndDefaultMoviesPopulateRedisServeFromCacheAndEvictOnAdminWrite() throws Exception {
        String tag = UUID.randomUUID().toString().substring(0, 6);
        MvcResult cityRes = mockMvc.perform(post("/api/v1/admin/cities")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"CacheCity-" + tag + "\",\"state\":\"MH\",\"isPopular\":true}"))
                .andExpect(status().isCreated()).andReturn();
        long cityId = jsonMapper.readTree(cityRes.getResponse().getContentAsString()).get("id").asLong();

        cacheService.evictCatalogCachesNow();
        assertThat(stringRedisTemplate.hasKey(RedisKeys.citiesAll())).isFalse();
        assertThat(stringRedisTemplate.hasKey(RedisKeys.moviesByCityPage(cityId, 0))).isFalse();

        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        try {
            // 1. First GET /cities hits DB and populates cache:cities:all with TTL <= 3600s
            stats.clear();
            mockMvc.perform(get("/api/v1/cities")).andExpect(status().isOk());
            assertThat(stats.getPrepareStatementCount()).isPositive();
            assertThat(stringRedisTemplate.hasKey(RedisKeys.citiesAll())).isTrue();
            Long citiesTtl = stringRedisTemplate.getExpire(RedisKeys.citiesAll(), TimeUnit.SECONDS);
            assertThat(citiesTtl).isNotNull().isPositive().isLessThanOrEqualTo(3600L);

            // 2. Second GET /cities served strictly from Redis (0 Hibernate SQL statements)
            stats.clear();
            mockMvc.perform(get("/api/v1/cities")).andExpect(status().isOk());
            assertThat(stats.getPrepareStatementCount()).isZero();

            // 3. First default GET /movies/filter?cityId=X&status=NOW_SHOWING&page=0&size=12 populates cache:movies:city:X:p:0
            stats.clear();
            mockMvc.perform(get("/api/v1/movies/filter?cityId=" + cityId + "&status=NOW_SHOWING&page=0&size=12"))
                    .andExpect(status().isOk());
            assertThat(stats.getPrepareStatementCount()).isPositive();
            String moviesKey = RedisKeys.moviesByCityPage(cityId, 0);
            assertThat(stringRedisTemplate.hasKey(moviesKey)).isTrue();
            Long moviesTtl = stringRedisTemplate.getExpire(moviesKey, TimeUnit.SECONDS);
            assertThat(moviesTtl).isNotNull().isPositive().isLessThanOrEqualTo(300L);

            // 4. Second default GET served from Redis (0 Hibernate SQL statements)
            stats.clear();
            mockMvc.perform(get("/api/v1/movies/filter?cityId=" + cityId + "&status=NOW_SHOWING&page=0&size=12"))
                    .andExpect(status().isOk());
            assertThat(stats.getPrepareStatementCount()).isZero();

            // Non-default listing (size=6 or status=ALL) does NOT cache under cache:movies:city:X:p:0
            cacheService.evictCatalogCachesNow();
            mockMvc.perform(get("/api/v1/movies/filter?cityId=" + cityId + "&status=NOW_SHOWING&page=0&size=6"))
                    .andExpect(status().isOk());
            assertThat(stringRedisTemplate.hasKey(moviesKey)).isFalse();

            // Re-populate both keys, then mutate city via Admin API -> both keys evicted via SCAN
            mockMvc.perform(get("/api/v1/cities")).andExpect(status().isOk());
            mockMvc.perform(get("/api/v1/movies/filter?cityId=" + cityId)).andExpect(status().isOk());
            assertThat(stringRedisTemplate.hasKey(RedisKeys.citiesAll())).isTrue();
            assertThat(stringRedisTemplate.hasKey(moviesKey)).isTrue();

            mockMvc.perform(post("/api/v1/admin/cities")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"EvictTrigger-" + tag + "\",\"state\":\"MH\",\"isPopular\":false}"))
                    .andExpect(status().isCreated());

            assertThat(stringRedisTemplate.hasKey(RedisKeys.citiesAll())).isFalse();
            assertThat(stringRedisTemplate.hasKey(moviesKey)).isFalse();
        } finally {
            stats.setStatisticsEnabled(false);
        }
    }

    @Test
    void redisDownDegradesGracefullyToDatabaseWithout500() {
        StringRedisTemplate failingRedis = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(failingRedis.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(anyString())).thenThrow(new RedisConnectionFailureException("Simulated Redis outage"));
        when(failingRedis.execute(org.mockito.ArgumentMatchers.<org.springframework.data.redis.core.RedisCallback<Object>>any()))
                .thenThrow(new RedisConnectionFailureException("Simulated Redis outage"));

        @SuppressWarnings("unchecked")
        ObjectProvider<StringRedisTemplate> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(failingRedis);

        CatalogCacheService resilientCache = new CatalogCacheService(
                provider,
                jsonMapper,
                new RedisGuard(CircuitBreakerRegistry.of(CircuitBreakerConfig.ofDefaults()))
        );

        List<CityDto> cities = resilientCache.getOrLoadCities(() -> List.of(new CityDto(1L, "Mumbai", "MH", true)));
        assertThat(cities).hasSize(1);
        assertThat(cities.getFirst().name()).isEqualTo("Mumbai");

        resilientCache.evictCatalogCachesNow();
    }

    @Test
    void allRequestMappingsAreUniqueNoControllerReturnsEntityAndCatalogRoutesEnforceSecurity() throws Exception {
        Set<String> methodPatternKeys = new HashSet<>();
        Set<String> allPatterns = new HashSet<>();

        handlerMapping.getHandlerMethods().forEach((info, method) -> {
            if (!method.getBeanType().getPackageName().startsWith("com.cinepulse")) {
                return;
            }
            Class<?> returnType = method.getMethod().getReturnType();
            assertThat(returnType.isAnnotationPresent(Entity.class))
                    .as("Controller %s must never return @Entity", method)
                    .isFalse();

            Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
            for (String pattern : info.getPatternValues()) {
                allPatterns.add(pattern);
                if (methods.isEmpty()) {
                    assertThat(methodPatternKeys.add("*:" + pattern))
                            .as("Duplicate RequestMapping for %s", pattern)
                            .isTrue();
                } else {
                    for (RequestMethod m : methods) {
                        String key = m.name() + ":" + pattern;
                        assertThat(methodPatternKeys.add(key))
                                .as("Duplicate RequestMapping for %s", key)
                                .isTrue();
                    }
                }
            }
        });

        assertThat(allPatterns).contains(
                "/api/v1/cities",
                "/api/v1/genres",
                "/api/v1/languages",
                "/api/v1/formats",
                "/api/v1/movies/filter",
                "/api/v1/movies/{id}",
                "/api/v1/theaters/city/{cityId}",
                "/api/v1/admin/cities",
                "/api/v1/admin/genres",
                "/api/v1/admin/languages",
                "/api/v1/admin/formats",
                "/api/v1/admin/movies",
                "/api/v1/admin/theaters",
                "/api/v1/admin/screens",
                "/api/v1/admin/seat-categories",
                "/api/v1/admin/screens/{id}/seats",
                "/api/v1/admin/screens/{id}/seats/bulk",
                "/api/v1/admin/seats/{id}"
        );

        // Public catalog endpoints succeed anonymously
        mockMvc.perform(get("/api/v1/cities")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/genres")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/languages")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/formats")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/movies/filter")).andExpect(status().isOk());
    }
}
