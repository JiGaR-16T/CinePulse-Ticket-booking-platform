package com.cinepulse.db;

import com.cinepulse.common.RedisKeys;
import com.cinepulse.notification.OutboxWorker;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class NotificationReadAndOutboxMockIT extends AbstractSpringFoundationIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private OutboxWorker outboxWorker;

    @Test
    void customerReadsFilteredPaginatedNotificationsMarksInAppReadEnforcesOwnershipAndMockRemainsOffline() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        String tag = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("nread_" + tag, new BigDecimal("200.00"), 3);

        String hash = new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, 12).encode("Password123");
        String userAEmail = "nra_" + tag + "@cinepulse.local";
        String userBEmail = "nrb_" + tag + "@cinepulse.local";
        long userAId = APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, NULL)", Long.class, "User A", userAEmail, hash);
        APP_JDBC.update(
                "UPDATE public.users SET whatsapp_number = '+919876543210', whatsapp_opt_in = TRUE, whatsapp_opted_in_at = NOW(), whatsapp_consent_source = 'REGISTRATION' WHERE id = ?",
                userAId);
        APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, NULL)", Long.class, "User B", userBEmail, hash);

        stringRedisTemplate.delete(RedisKeys.rateLimitHold(userAId));
        String tokenA = login(userAEmail, "10.30.1.1");
        String tokenB = login(userBEmail, "10.30.1.2");

        long booking1 = holdAndPaySuccess(tokenA, show.showId(), show.seatIds().get(0));
        long booking2 = holdAndPaySuccess(tokenA, show.showId(), show.seatIds().get(1));

        // OutboxWorker must process 0 rows and create 0 attempts for User A in MOCK mode
        assertThat(outboxWorker.processBatch()).isZero();
        Integer attemptsCount = APP_JDBC.queryForObject(
                """
                SELECT COUNT(*)
                FROM public.notification_delivery_attempts nda
                INNER JOIN public.notifications n ON n.id = nda.notification_id
                WHERE n.user_id = ?
                """,
                Integer.class,
                userAId
        );
        assertThat(attemptsCount).isZero();

        // Filter by bookingId and check both channels
        MvcResult filteredRes = mockMvc.perform(get("/api/v1/notifications/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .param("bookingId", String.valueOf(booking1))
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andReturn();
        JsonNode content = jsonMapper.readTree(filteredRes.getResponse().getContentAsString()).get("content");
        long inAppId = -1L;
        long waId = -1L;
        for (JsonNode item : content) {
            if ("IN_APP".equals(item.get("channel").asString())) {
                inAppId = item.get("id").asLong();
                assertThat(item.get("status").asString()).isEqualTo("DELIVERED");
                assertThat(item.get("inAppRead").asBoolean()).isFalse();
            } else if ("WHATSAPP".equals(item.get("channel").asString())) {
                waId = item.get("id").asLong();
                assertThat(item.get("deliveryMode").asString()).isEqualTo("MOCK");
                assertThat(item.get("status").asString()).isEqualTo("MOCK_GENERATED");
                assertThat(item.get("renderedMessage").asString())
                        .contains("Demo WhatsApp Preview \u2014 Not Externally Delivered");
            }
        }
        assertThat(inAppId).isPositive();
        assertThat(waId).isPositive();

        // Newest-first across both bookings + page size
        MvcResult page0 = mockMvc.perform(get("/api/v1/notifications/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .param("page", "0")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(4))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.last").value(false))
                .andReturn();
        JsonNode page0Content = jsonMapper.readTree(page0.getResponse().getContentAsString()).get("content");
        assertThat(page0Content.get(0).get("bookingId").asLong()).isEqualTo(booking2);

        // User B cannot see User A notifications
        mockMvc.perform(get("/api/v1/notifications/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        // Channel filter
        mockMvc.perform(get("/api/v1/notifications/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .param("channel", "WHATSAPP"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));

        // Ownership, 404, 400 on WHATSAPP, and idempotent IN_APP read
        mockMvc.perform(patch("/api/v1/notifications/{id}/read", inAppId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isForbidden());

        mockMvc.perform(patch("/api/v1/notifications/{id}/read", 999_999_999L)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isNotFound());

        mockMvc.perform(patch("/api/v1/notifications/{id}/read", waId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isBadRequest());

        mockMvc.perform(patch("/api/v1/notifications/{id}/read", inAppId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(inAppId))
                .andExpect(jsonPath("$.inAppRead").value(true));

        // Idempotent second call
        mockMvc.perform(patch("/api/v1/notifications/{id}/read", inAppId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inAppRead").value(true));
    }

    private String login(String email, String ip) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/mobile/auth/login")
                        .with(req -> { req.setRemoteAddr(ip); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return jsonMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asString();
    }

    private long holdAndPaySuccess(String token, long showId, long seatId) throws Exception {
        MvcResult holdRes = mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showId\":" + showId + ",\"seatIds\":[" + seatId + "]}"))
                .andExpect(status().isCreated())
                .andReturn();
        long bookingId = jsonMapper.readTree(holdRes.getResponse().getContentAsString()).get("bookingId").asLong();
        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + bookingId + ",\"paymentMethod\":\"UPI\",\"simulateOutcome\":\"SUCCESS\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingStatus").value("CONFIRMED"));
        return bookingId;
    }
}
