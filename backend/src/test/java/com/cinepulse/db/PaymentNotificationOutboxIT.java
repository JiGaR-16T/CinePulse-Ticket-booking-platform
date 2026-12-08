package com.cinepulse.db;

import com.cinepulse.common.RedisKeys;
import com.cinepulse.common.WhatsAppMode;
import com.cinepulse.notification.BookingNotificationOutbox;
import com.cinepulse.notification.NotificationStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class PaymentNotificationOutboxIT extends AbstractSpringFoundationIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private BookingNotificationOutbox bookingNotificationOutbox;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    void mockModeInsertsInAppDeliveredAndWhatsappMockGeneratedWithExactTemplateAndDedupKeys() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        String tag = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("notif_" + tag, new BigDecimal("250.00"), 2);

        String email = "nm_" + tag + "@cinepulse.local";
        String hash = new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, 12).encode("Password123");
        long userId = APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, NULL)",
                Long.class, "Ananya Sharma", email, hash
        );
        APP_JDBC.update(
                "UPDATE public.users SET whatsapp_number = '+919876543210', whatsapp_opt_in = TRUE, whatsapp_opted_in_at = NOW(), whatsapp_consent_source = 'CHECKOUT' WHERE id = ?",
                userId
        );
        stringRedisTemplate.delete(RedisKeys.rateLimitHold(userId));

        Map<String, Object> userRow = APP_JDBC.queryForMap(
                "SELECT whatsapp_opt_in, whatsapp_number FROM public.users WHERE id = ?", userId
        );
        assertThat(userRow.get("whatsapp_opt_in")).isEqualTo(true);
        assertThat(userRow.get("whatsapp_number")).isEqualTo("+919876543210");

        MvcResult loginRes = mockMvc.perform(post("/api/v1/mobile/auth/login")
                        .with(req -> {
                            req.setRemoteAddr("10.24.1.1");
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
                        .content("{\"showId\":" + show.showId() + ",\"seatIds\":[" + show.seatIds().get(0)
                                + "," + show.seatIds().get(1) + "]}"))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode holdJson = jsonMapper.readTree(holdRes.getResponse().getContentAsString());
        long bookingId = holdJson.get("bookingId").asLong();
        String bookingRef = holdJson.get("bookingReference").asString();

        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + bookingId + ",\"paymentMethod\":\"UPI\",\"simulateOutcome\":\"SUCCESS\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.whatsappMode").value("MOCK"))
                .andExpect(jsonPath("$.notificationStatus").value("MOCK_GENERATED"));

        Map<String, Object> inApp = APP_JDBC.queryForMap(
                "SELECT channel, delivery_mode, status, idempotency_key, rendered_message, delivered_at FROM public.notifications WHERE booking_id = ? AND channel = 'IN_APP'",
                bookingId
        );
        assertThat(inApp.get("delivery_mode")).isEqualTo("MOCK");
        assertThat(inApp.get("status")).isEqualTo("DELIVERED");
        assertThat(inApp.get("idempotency_key")).isEqualTo("BOOKING_CONFIRMED:" + bookingId + ":IN_APP");
        assertThat(inApp.get("delivered_at")).isNotNull();
        assertThat((String) inApp.get("rendered_message")).contains(bookingRef);

        Map<String, Object> wa = APP_JDBC.queryForMap(
                "SELECT channel, delivery_mode, status, idempotency_key, template_name, rendered_message, destination_masked FROM public.notifications WHERE booking_id = ? AND channel = 'WHATSAPP'",
                bookingId
        );
        assertThat(wa.get("delivery_mode")).isEqualTo("MOCK");
        assertThat(wa.get("status")).isEqualTo("MOCK_GENERATED");
        assertThat(wa.get("idempotency_key")).isEqualTo("BOOKING_CONFIRMED:" + bookingId + ":WHATSAPP");
        assertThat(wa.get("template_name")).isEqualTo("cinepulse_booking_confirmed_v1");

        String rendered = (String) wa.get("rendered_message");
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
                + "Hello Ananya Sharma,\n\n"
                + "Your movie tickets have been successfully booked.\n\n"
                + "\uD83C\uDFAC Movie: " + ctxRow.get("movie_title") + "\n"
                + "\uD83C\uDFE2 Theatre: " + ctxRow.get("theater_name") + "\n"
                + "\uD83D\uDCC5 Date: " + localDate + "\n"
                + "\uD83D\uDD52 Showtime: " + localTime + "\n"
                + "\uD83D\uDCBA Seats: A1, A2\n"
                + "\uD83C\uDF9F\uFE0F Booking ID: " + bookingRef + "\n"
                + "\uD83D\uDCB0 Amount: \u20B9550.00\n\n"
                + "Payment: Demo Payment \u2013 No real money charged.\n\n"
                + "Your digital ticket is ready. Open the CinePulse application and visit My Bookings to view your ticket.\n\n"
                + "Enjoy your movie! \uD83C\uDF7F\n\n"
                + "Demo WhatsApp Preview \u2014 Not Externally Delivered";

        assertThat(rendered).isEqualTo(expectedRendered);
        assertThat(rendered)
                .doesNotContain("http://")
                .doesNotContain("https://")
                .doesNotContain("/bookings/")
                .doesNotContain("TKT-");

        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.notification_delivery_attempts nda INNER JOIN public.notifications n ON n.id = nda.notification_id WHERE n.booking_id = ?",
                Integer.class, bookingId
        )).isZero();

        BookingNotificationOutbox.OutboxResult dupResult = transactionTemplate.execute(status ->
                bookingNotificationOutbox.writeBookingConfirmedOutbox(bookingId, Instant.now())
        );
        assertThat(dupResult.whatsappMode()).isEqualTo(WhatsAppMode.MOCK);
        assertThat(dupResult.whatsappStatus()).isEqualTo(NotificationStatus.MOCK_GENERATED);
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.notifications WHERE booking_id = ?",
                Integer.class, bookingId
        )).isEqualTo(2);
    }
}
