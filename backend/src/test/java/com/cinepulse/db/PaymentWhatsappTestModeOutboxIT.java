package com.cinepulse.db;

import com.cinepulse.common.RedisKeys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class PaymentWhatsappTestModeOutboxIT extends AbstractPostgresIT {

    private static final String TEST_JWT_SECRET = randomHex32();
    private static final String TEST_REFRESH_PEPPER = randomHex32();
    private static final String TEST_HMAC_KEY_1 = randomHex32();

    @DynamicPropertySource
    static void registerTestWhatsappModeProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", () -> "cinepulse_app");
        registry.add("spring.datasource.password", AbstractPostgresIT::appPassword);

        registry.add("spring.flyway.url", POSTGRES::getJdbcUrl);
        registry.add("spring.flyway.user", () -> "cinepulse_migrator");
        registry.add("spring.flyway.password", AbstractPostgresIT::migratorPassword);

        registry.add("cinepulse.role-manager-datasource.url", POSTGRES::getJdbcUrl);
        registry.add("cinepulse.role-manager-datasource.username", () -> "cinepulse_role_manager");
        registry.add("cinepulse.role-manager-datasource.password", AbstractPostgresIT::roleManagerPassword);

        registry.add("spring.data.redis.host", AbstractSpringFoundationIT.REDIS::getHost);
        registry.add("spring.data.redis.port", () -> AbstractSpringFoundationIT.REDIS.getMappedPort(6379));

        registry.add("cinepulse.payment.mode", () -> "MOCK");
        registry.add("cinepulse.whatsapp.mode", () -> "TEST");
        registry.add("cinepulse.whatsapp.test-enabled", () -> "true");
        registry.add("cinepulse.whatsapp.graph-api-version", () -> "v21.0");
        registry.add("cinepulse.whatsapp.phone-number-id", () -> "100200300400");
        registry.add("cinepulse.whatsapp.access-token", () -> "test-wa-token-placeholder-value");
        registry.add("cinepulse.whatsapp.verify-token", () -> "test-wa-verify-token-value");
        registry.add("cinepulse.whatsapp.app-secret", () -> "test-wa-app-secret-placeholder-value");
        registry.add("cinepulse.whatsapp.worker-enabled", () -> "false");
        registry.add("cinepulse.whatsapp.lease-recovery-enabled", () -> "false");

        registry.add("cinepulse.security.jwt-secret", () -> TEST_JWT_SECRET);
        registry.add("cinepulse.security.refresh-token-pepper", () -> TEST_REFRESH_PEPPER);
        registry.add("cinepulse.security.ticket-hmac-keys", () -> "{\"1\":\"" + TEST_HMAC_KEY_1 + "\"}");
        registry.add("cinepulse.security.ticket-active-key-version", () -> "1");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Test
    void testModeInsertsWhatsappOutboxRowWithStatusQueuedAndMaskedPhone() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        String tag = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("ntest_" + tag, new BigDecimal("200.00"), 1);

        String email = "nt_" + tag + "@cinepulse.local";
        String hash = new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, 12).encode("Password123");
        long userId = APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, NULL)",
                Long.class, "Rohan Verma", email, hash
        );
        APP_JDBC.update(
                "UPDATE public.users SET whatsapp_number = '+919876543210', whatsapp_opt_in = TRUE, whatsapp_opted_in_at = NOW(), whatsapp_consent_source = 'PROFILE_SETTINGS' WHERE id = ?",
                userId
        );
        stringRedisTemplate.delete(RedisKeys.rateLimitHold(userId));

        MvcResult loginRes = mockMvc.perform(post("/api/v1/mobile/auth/login")
                        .with(req -> {
                            req.setRemoteAddr("10.24.2.1");
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String token = jsonMapper.readTree(loginRes.getResponse().getContentAsString()).get("accessToken").asString();

        MvcResult holdRes = mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showId\":" + show.showId() + ",\"seatIds\":[" + show.seatIds().get(0) + "]}"))
                .andExpect(status().isCreated())
                .andReturn();
        tools.jackson.databind.JsonNode holdJson = jsonMapper.readTree(holdRes.getResponse().getContentAsString());
        long bookingId = holdJson.get("bookingId").asLong();
        String bookingRef = holdJson.get("bookingReference").asString();

        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + bookingId + ",\"paymentMethod\":\"CARD\",\"simulateOutcome\":\"SUCCESS\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.whatsappMode").value("TEST"))
                .andExpect(jsonPath("$.notificationStatus").value("QUEUED"));

        Map<String, Object> wa = APP_JDBC.queryForMap(
                "SELECT delivery_mode, status, destination_masked, rendered_message FROM public.notifications WHERE booking_id = ? AND channel = 'WHATSAPP'",
                bookingId
        );
        assertThat(wa.get("delivery_mode")).isEqualTo("TEST");
        assertThat(wa.get("status")).isEqualTo("QUEUED");
        assertThat(wa.get("destination_masked")).isEqualTo("+91******3210");

        Map<String, Object> ctxRow = APP_JDBC.queryForMap(
                """
                SELECT m.title AS movie_title, t.name AS theater_name, t.timezone, sh.start_at
                FROM public.shows sh
                INNER JOIN public.movies m ON m.id = sh.movie_id
                INNER JOIN public.screens sc ON sc.id = sh.screen_id
                INNER JOIN public.theaters t ON t.id = sc.theater_id
                WHERE sh.id = ?
                """,
                show.showId()
        );
        ZonedDateTime localStart = ((Timestamp) ctxRow.get("start_at")).toInstant()
                .atZone(ZoneId.of((String) ctxRow.get("timezone")));
        String localDate = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH).format(localStart);
        String localTime = DateTimeFormatter.ofPattern("hh:mm a", Locale.ENGLISH).format(localStart);
        String expectedRendered = "\uD83C\uDF89 Your CinePulse movie booking is confirmed!\n\n"
                + "Hello Rohan Verma,\n\n"
                + "Your movie tickets have been successfully booked.\n\n"
                + "\uD83C\uDFAC Movie: " + ctxRow.get("movie_title") + "\n"
                + "\uD83C\uDFE2 Theatre: " + ctxRow.get("theater_name") + "\n"
                + "\uD83D\uDCC5 Date: " + localDate + "\n"
                + "\uD83D\uDD52 Showtime: " + localTime + "\n"
                + "\uD83D\uDCBA Seats: A1\n"
                + "\uD83C\uDF9F\uFE0F Booking ID: " + bookingRef + "\n"
                + "\uD83D\uDCB0 Amount: \u20B9220.00\n\n"
                + "Payment: Demo Payment \u2013 No real money charged.\n\n"
                + "Your digital ticket is ready. Open the CinePulse application and visit My Bookings to view your ticket.\n\n"
                + "Enjoy your movie! \uD83C\uDF7F";
        assertThat((String) wa.get("rendered_message"))
                .isEqualTo(expectedRendered)
                .doesNotContain("Demo WhatsApp Preview");
    }

    private static String randomHex32() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
