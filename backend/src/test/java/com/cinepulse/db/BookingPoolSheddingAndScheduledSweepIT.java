package com.cinepulse.db;

import com.cinepulse.common.RedisGuard;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies HikariCP connection-pool saturation 503 load shedding during OPEN {@code redisSeatLock}
 * circuit breaker state AND automatic background {@code @Scheduled} fixed-delay execution of
 * {@link com.cinepulse.booking.HoldExpiryScheduler}.
 */
@SpringBootTest(properties = {
        "spring.datasource.hikari.maximum-pool-size=10",
        "spring.datasource.hikari.minimum-idle=2",
        "cinepulse.booking.db-pool-shed-threshold=0.85",
        "cinepulse.booking.hold-sweep-fixed-delay-ms=100"
})
@AutoConfigureMockMvc
class BookingPoolSheddingAndScheduledSweepIT extends AbstractSpringFoundationIT {

    @DynamicPropertySource
    static void noop(DynamicPropertyRegistry registry) {
        // Uses AbstractSpringFoundationIT properties with @SpringBootTest property overrides above
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @Autowired
    @Qualifier("dataSource")
    private DataSource primaryDataSource;

    @Test
    void openCircuitBreakerShedsDegradedHoldsAt503WhenPoolSaturatedAndSchedulerRunsAutomatically() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        String tag = UUID.randomUUID().toString().substring(0, 8);
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("shed_" + tag, new BigDecimal("200.00"), 3);

        String email = "shed_" + tag + "@cinepulse.local";
        String hash = new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, 12).encode("Password123");
        long userId = APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, NULL)",
                Long.class, "Shed User", email, hash
        );
        MvcResult loginRes = mockMvc.perform(post("/api/v1/mobile/auth/login")
                        .with(req -> {
                            req.setRemoteAddr("10.4.0.1");
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String token = jsonMapper.readTree(loginRes.getResponse().getContentAsString()).get("accessToken").asString();

        // Warm authz Redis cache for user before saturating the DB pool
        mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showId\":" + show.showId() + ",\"seatIds\":[" + show.seatIds().get(2) + "]}"))
                .andExpect(status().isCreated());

        // Verify automatic @Scheduled fixed-delay sweep expires an old hold cleanly without manual runOnce()
        FixtureBuilder.HoldFixture autoExpired = fx.createHoldBooking(
                userId, show, List.of(show.seatIds().get(0)),
                BigDecimal.ZERO, null, Instant.now().minus(1, ChronoUnit.MINUTES)
        );
        long deadline = System.currentTimeMillis() + 5000L;
        String sweptStatus = "HOLD";
        while (System.currentTimeMillis() < deadline) {
            sweptStatus = APP_JDBC.queryForObject(
                    "SELECT status FROM public.bookings WHERE id = ?", String.class, autoExpired.bookingId()
            );
            if ("EXPIRED".equals(sweptStatus)) {
                break;
            }
            Thread.sleep(50);
        }
        assertThat(sweptStatus).isEqualTo("EXPIRED");

        // Force redisSeatLock circuit breaker OPEN and occupy 9/10 connections (90% >= 85% threshold)
        // leaving 10% headroom for lightweight auth filter reads while shedding heavy hold transactions.
        CircuitBreaker cb = circuitBreakerRegistry.circuitBreaker(RedisGuard.CIRCUIT_BREAKER_NAME);
        cb.transitionToOpenState();
        java.util.List<Connection> held = new java.util.ArrayList<>(9);
        try {
            for (int i = 0; i < 9; i++) {
                Connection c = primaryDataSource.getConnection();
                assertThat(c.isClosed()).isFalse();
                held.add(c);
            }

            mockMvc.perform(post("/api/v1/bookings/hold")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"showId\":" + show.showId() + ",\"seatIds\":[" + show.seatIds().get(1) + "]}"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
        } finally {
            for (Connection c : held) {
                try {
                    c.close();
                } catch (Exception ignored) {
                }
            }
            cb.reset();
        }

        // Once connections are returned and CB reset, normal hold succeeds cleanly
        mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showId\":" + show.showId() + ",\"seatIds\":[" + show.seatIds().get(1) + "]}"))
                .andExpect(status().isCreated());
    }
}
