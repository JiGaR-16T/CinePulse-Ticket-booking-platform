package com.cinepulse.db;

import com.cinepulse.booking.HoldExpiryScheduler;
import com.cinepulse.common.RedisGuard;
import com.cinepulse.common.RedisKeys;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Isolated integration test verifying full-stack behavior when Redis 7 stops mid-flight:
 * circuit breaker {@code redisSeatLock} trips to OPEN, 20-thread seat hold concurrency still serializes
 * cleanly via PostgreSQL {@code SELECT ... FOR UPDATE}, and {@link HoldExpiryScheduler} completes PG
 * cleanup without failing on unreachable post-commit Redis delete.
 */
@SpringBootTest
@AutoConfigureMockMvc
class BookingRedisDownFallbackIT extends AbstractPostgresIT {

    @SuppressWarnings("resource")
    private static final GenericContainer<?> DISPOSABLE_REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
                    .withExposedPorts(6379);

    private static final String JWT_SECRET = randomHex32();
    private static final String PEPPER = randomHex32();
    private static final String HMAC_KEY = randomHex32();

    static {
        DISPOSABLE_REDIS.start();
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", () -> "cinepulse_app");
        registry.add("spring.datasource.password", AbstractPostgresIT::appPassword);

        registry.add("spring.flyway.url", POSTGRES::getJdbcUrl);
        registry.add("spring.flyway.user", () -> "cinepulse_migrator");
        registry.add("spring.flyway.password", AbstractPostgresIT::migratorPassword);

        registry.add("cinepulse.role-manager-datasource.url", POSTGRES::getJdbcUrl);
        registry.add("cinepulse.role-manager-datasource.username", () -> "cinepulse_role_manager");
        registry.add("cinepulse.role-manager-datasource.password", AbstractPostgresIT::roleManagerPassword);

        registry.add("spring.data.redis.host", DISPOSABLE_REDIS::getHost);
        registry.add("spring.data.redis.port", () -> DISPOSABLE_REDIS.getMappedPort(6379));
        registry.add("spring.data.redis.timeout", () -> "500ms");

        registry.add("cinepulse.payment.mode", () -> "MOCK");
        registry.add("cinepulse.whatsapp.mode", () -> "MOCK");
        registry.add("cinepulse.security.jwt-secret", () -> JWT_SECRET);
        registry.add("cinepulse.security.refresh-token-pepper", () -> PEPPER);
        registry.add("cinepulse.security.ticket-hmac-keys", () -> "{\"1\":\"" + HMAC_KEY + "\"}");
        registry.add("cinepulse.security.ticket-active-key-version", () -> "1");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private RedisGuard redisGuard;

    @Autowired
    private HoldExpiryScheduler holdExpiryScheduler;

    @Test
    void stoppedRedisTripsCircuitBreakerAndSerializes20ThreadsAndSchedulerInPostgres() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        String tag = UUID.randomUUID().toString().substring(0, 8);
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("rdown_" + tag, new BigDecimal("200.00"), 8);

        List<String> tokens = new ArrayList<>(20);
        Long user0Id = null;
        for (int i = 0; i < 20; i++) {
            String email = "rd_" + i + "_" + tag + "@cinepulse.local";
            long uid = registerCustomer(email);
            if (i == 0) {
                user0Id = uid;
            }
            tokens.add(loginMobile(email, 20 + i));
        }

        // Stop disposable Redis completely to simulate sudden Redis outage
        DISPOSABLE_REDIS.stop();

        // Trip slidingWindowSize=5 circuit breaker via 5 real failed Redis acquisitions -> all 5 degrade to 201
        for (int i = 0; i < 5; i++) {
            int st = postHoldStatus(tokens.get(i), UUID.randomUUID(), show.showId(), List.of(show.seatIds().get(i)));
            assertThat(st).isEqualTo(201);
        }
        assertThat(redisGuard.currentState()).isEqualTo(CircuitBreaker.State.OPEN);

        // Mode 3: 20 concurrent threads race on seat[6] while Redis is STOPPED & CB is OPEN -> 1 winner, 19 conflicts
        CyclicBarrier barrier = new CyclicBarrier(20);
        try (ExecutorService pool = Executors.newFixedThreadPool(20)) {
            List<Callable<Integer>> tasks = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                final String tok = tokens.get(i);
                tasks.add(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    return postHoldStatus(tok, UUID.randomUUID(), show.showId(), List.of(show.seatIds().get(6)));
                });
            }
            List<Future<Integer>> futures = new ArrayList<>();
            for (Callable<Integer> t : tasks) {
                futures.add(pool.submit(t));
            }
            int created = 0;
            int conflicts = 0;
            for (Future<Integer> f : futures) {
                int st = f.get(20, TimeUnit.SECONDS);
                if (st == 201) {
                    created++;
                } else if (st == 409) {
                    conflicts++;
                } else {
                    throw new AssertionError("Unexpected status during Redis-stopped concurrency: " + st);
                }
            }
            assertThat(created).isEqualTo(1);
            assertThat(conflicts).isEqualTo(19);
        }

        // Scheduler post-commit Redis failure resilience (Scenario 9): expired hold releases cleanly in PG without throwing
        FixtureBuilder.HoldFixture expired = fx.createHoldBooking(
                user0Id, show, List.of(show.seatIds().get(7)),
                BigDecimal.ZERO, null, Instant.now().minus(2, ChronoUnit.MINUTES)
        );
        Method runOnce = HoldExpiryScheduler.class.getDeclaredMethod("runOnce");
        runOnce.setAccessible(true);
        int swept = (int) runOnce.invoke(holdExpiryScheduler);
        assertThat(swept).isGreaterThanOrEqualTo(1);
        assertThat(APP_JDBC.queryForObject(
                "SELECT status FROM public.bookings WHERE id = ?", String.class, expired.bookingId()
        )).isEqualTo("EXPIRED");
        assertThat(APP_JDBC.queryForObject(
                "SELECT status FROM public.show_seats WHERE show_id = ? AND seat_id = ?",
                String.class, show.showId(), show.seatIds().get(7)
        )).isEqualTo("AVAILABLE");
    }

    private int postHoldStatus(String bearerToken, UUID idemKey, long showId, List<Long> seatIds) throws Exception {
        return mockMvc.perform(post("/api/v1/bookings/hold")
                        .header("Authorization", "Bearer " + bearerToken)
                        .header("Idempotency-Key", idemKey.toString())
                        .contentType("application/json")
                        .content("{\"showId\":" + showId + ",\"seatIds\":" + jsonMapper.writeValueAsString(seatIds) + "}"))
                .andReturn()
                .getResponse()
                .getStatus();
    }

    private long registerCustomer(String email) {
        String hash = new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, 12).encode("Password123");
        return APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, NULL)",
                Long.class,
                "RedisDown User",
                email,
                hash
        );
    }

    private String loginMobile(String email, int ipOctet) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/mobile/auth/login")
                        .with(req -> {
                            req.setRemoteAddr("10.3.0." + ipOctet);
                            return req;
                        })
                        .contentType("application/json")
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return jsonMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asString();
    }

    private static String randomHex32() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
