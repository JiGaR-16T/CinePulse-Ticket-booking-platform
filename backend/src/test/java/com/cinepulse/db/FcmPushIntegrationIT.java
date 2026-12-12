package com.cinepulse.db;

import com.cinepulse.notification.FirebasePushDispatcher;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class FcmPushIntegrationIT extends AbstractSpringFoundationIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private FirebasePushDispatcher firebasePushDispatcher;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private String loginUser(String email, String ip) throws Exception {
        MvcResult loginRes = mockMvc.perform(post("/api/v1/mobile/auth/login")
                        .with(req -> {
                            req.setRemoteAddr(ip);
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"Password123"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn();
        return jsonMapper.readTree(loginRes.getResponse().getContentAsString())
                .get("accessToken").asText();
    }

    @Test
    void multiUserTokenIsolationReassignmentAndBookingConfirmationOutboxWork() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        String tag = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("fcm_" + tag, new BigDecimal("250.00"), 2);

        String hash = new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, 12).encode("Password123");
        String userAEmail = "fcma_" + tag + "@cinepulse.local";
        String userBEmail = "fcmb_" + tag + "@cinepulse.local";
        long userAId = SUPERUSER_JDBC.queryForObject(
                """
                INSERT INTO public.users (role_id, name, email, password, whatsapp_number, whatsapp_opt_in, whatsapp_opted_in_at, whatsapp_consent_source, is_active, authz_version)
                SELECT id, 'User A', ?, ?, '+919800001001', TRUE, NOW(), 'REGISTRATION', TRUE, 1
                FROM public.roles WHERE name = 'USER'
                RETURNING id
                """,
                Long.class, userAEmail, hash
        );
        long userBId = SUPERUSER_JDBC.queryForObject(
                """
                INSERT INTO public.users (role_id, name, email, password, whatsapp_number, whatsapp_opt_in, whatsapp_opted_in_at, whatsapp_consent_source, is_active, authz_version)
                SELECT id, 'User B', ?, ?, '+919800001002', TRUE, NOW(), 'REGISTRATION', TRUE, 1
                FROM public.roles WHERE name = 'USER'
                RETURNING id
                """,
                Long.class, userBEmail, hash
        );

        String tokenA = loginUser(userAEmail, "10.60.1.1");
        String tokenB = loginUser(userBEmail, "10.60.1.2");

        String sharedFcmToken = "fcm-shared-device-token-" + tag;

        // 1. User A registers Android + Web tokens
        mockMvc.perform(post("/api/v1/notifications/push-tokens")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"platform":"ANDROID","token":"%s","deviceIdentifier":"pixel-a"}
                                """.formatted("fcm-android-a-" + tag)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.platform").value("ANDROID"))
                .andExpect(jsonPath("$.deviceIdentifier").value("pixel-a"));

        mockMvc.perform(post("/api/v1/notifications/push-tokens")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"platform":"WEB","token":"%s","deviceIdentifier":"chrome-shared"}
                                """.formatted(sharedFcmToken)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.platform").value("WEB"));

        // 2. User B cannot see User A's devices and cannot delete User A's token
        mockMvc.perform(get("/api/v1/notifications/push-tokens")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(delete("/api/v1/notifications/push-tokens")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB)
                        .param("token", "fcm-android-a-" + tag))
                .andExpect(status().isNoContent());

        // User A's android token must still be active
        Integer aActiveCount = APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.device_push_tokens WHERE user_id = ? AND is_active = TRUE",
                Integer.class, userAId
        );
        assertThat(aActiveCount).isEqualTo(2);

        // 3. Account switch: User B registers sharedFcmToken -> reassigned exclusively to User B
        mockMvc.perform(post("/api/v1/notifications/push-tokens")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"platform":"WEB","token":"%s","deviceIdentifier":"chrome-shared"}
                                """.formatted(sharedFcmToken)))
                .andExpect(status().isCreated());

        Long ownerOfShared = APP_JDBC.queryForObject(
                "SELECT user_id FROM public.device_push_tokens WHERE token = ? AND is_active = TRUE",
                Long.class, sharedFcmToken
        );
        assertThat(ownerOfShared).isEqualTo(userBId);

        // 4. User A holds seat & confirms payment -> push_notification_outbox row created idempotently
        String holdRes = mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"showId":%d,"seatIds":[%d]}
                                """.formatted(show.showId(), show.seatIds().getFirst())))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        JsonNode holdJson = jsonMapper.readTree(holdRes);
        long bookingId = holdJson.get("bookingId").asLong();

        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"bookingId":%d,"simulateOutcome":"SUCCESS","paymentMethod":"UPI","deliveryMode":"M_TICKET"}
                                """.formatted(bookingId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingStatus").value("CONFIRMED"));

        Integer outboxCount = APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.push_notification_outbox WHERE booking_id = ? AND notification_type = 'BOOKING_CONFIRMED'",
                Integer.class, bookingId
        );
        assertThat(outboxCount).isEqualTo(1);

        String title = APP_JDBC.queryForObject(
                "SELECT title FROM public.push_notification_outbox WHERE booking_id = ? AND notification_type = 'BOOKING_CONFIRMED'",
                String.class, bookingId
        );
        assertThat(title).contains("Booking Confirmed!");

        // Idempotent duplicate enqueue does not throw or insert second row
        firebasePushDispatcher.enqueueBookingOutbox(new FirebasePushDispatcher.PushNotificationEvent(
                userAId, bookingId, "BOOKING_CONFIRMED", "Duplicate", "Duplicate", "REF", "Movie", "Theatre", "/bookings/" + bookingId + "/confirmation"
        ));
        Integer outboxCountAfterDup = APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.push_notification_outbox WHERE booking_id = ? AND notification_type = 'BOOKING_CONFIRMED'",
                Integer.class, bookingId
        );
        assertThat(outboxCountAfterDup).isEqualTo(1);

        // 5. Rollback safety: rolled-back transaction must NOT persist outbox row
        try {
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                firebasePushDispatcher.enqueueBookingOutbox(new FirebasePushDispatcher.PushNotificationEvent(
                        userAId, bookingId, "BOOKING_CANCELLED", "Cancelled", "Body", "REF", "Movie", "Theatre", "/bookings/" + bookingId
                ));
                throw new RuntimeException("Simulated rollback");
            });
        } catch (RuntimeException ignored) {
        }
        Integer rolledBackCount = APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.push_notification_outbox WHERE booking_id = ? AND notification_type = 'BOOKING_CANCELLED'",
                Integer.class, bookingId
        );
        assertThat(rolledBackCount).isZero();

        // 6. Test push endpoint degrades safely when Firebase isn't configured
        mockMvc.perform(post("/api/v1/notifications/push-tokens/test")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeDeviceCount").value(1))
                .andExpect(jsonPath("$.firebaseConfigured").value(false));
    }
}
