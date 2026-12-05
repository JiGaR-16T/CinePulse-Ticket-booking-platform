package com.cinepulse.db;

import com.cinepulse.booking.Booking;
import com.cinepulse.booking.BookingRepository;
import com.cinepulse.common.RedisKeys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies Scenario 1 rollback behavior: when PostgreSQL fails after Redis lock acquisition,
 * Lua compare-and-delete removes ONLY keys carrying the failing caller's ownership token and
 * preserves any key currently holding a foreign token.
 */
@SpringBootTest
@AutoConfigureMockMvc
class BookingFailureCleanupIT extends AbstractSpringFoundationIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @MockitoSpyBean
    private BookingRepository bookingRepository;

    @Test
    void pgFailureAfterRedisAcquireDeletesCallerKeysOnlyAndPreservesForeignToken() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        String tag = UUID.randomUUID().toString().substring(0, 8);
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("failclean_" + tag, new BigDecimal("200.00"), 2);

        String email = "fc_" + tag + "@cinepulse.local";
        String hash = new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, 12).encode("Password123");
        APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, NULL)",
                Long.class, "FailClean User", email, hash
        );
        MvcResult loginRes = mockMvc.perform(post("/api/v1/mobile/auth/login")
                        .with(req -> {
                            req.setRemoteAddr("10.5.0.1");
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String token = jsonMapper.readTree(loginRes.getResponse().getContentAsString()).get("accessToken").asText();

        long seat0 = show.seatIds().get(0);
        long seat1 = show.seatIds().get(1);
        String key0 = RedisKeys.holdSeat(show.showId(), seat0);
        String key1 = RedisKeys.holdSeat(show.showId(), seat1);
        String foreignToken = "99999:" + UUID.randomUUID();

        // After Redis keys are acquired and TX reaches bookingRepository.save(...), overwrite key1 with
        // a foreign token and abort the PG transaction.
        doAnswer(inv -> {
            assertThat(stringRedisTemplate.hasKey(key0)).isTrue();
            stringRedisTemplate.opsForValue().set(key1, foreignToken, 600, TimeUnit.SECONDS);
            throw new DataAccessResourceFailureException("Simulated PG failure after Redis lock");
        }).when(bookingRepository).save(any(Booking.class));

        int status = mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showId\":" + show.showId() + ",\"seatIds\":"
                                + jsonMapper.writeValueAsString(List.of(seat0, seat1)) + "}"))
                .andReturn()
                .getResponse()
                .getStatus();

        assertThat(status).isGreaterThanOrEqualTo(500);
        // Caller's key0 was deleted by Lua compare-DEL; foreign token key1 was preserved untouched!
        assertThat(stringRedisTemplate.hasKey(key0)).isFalse();
        assertThat(stringRedisTemplate.opsForValue().get(key1)).isEqualTo(foreignToken);

        // PG rolled back cleanly
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.bookings WHERE show_id = ?", Integer.class, show.showId()
        )).isZero();
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.show_seats WHERE show_id = ? AND status = 'AVAILABLE'",
                Integer.class, show.showId()
        )).isEqualTo(2);
    }
}
