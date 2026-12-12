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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class FoodAndIntervalDeliveryIT extends AbstractSpringFoundationIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Test
    void grabABitePricingSeatOwnershipPaymentAndStaffLifecycleWorkEndToEnd() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        String tag = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("food_" + tag, new BigDecimal("220.00"), 3);

        // Seed food category + item
        Long catId = SUPERUSER_JDBC.queryForObject(
                "INSERT INTO public.food_categories (name, display_order, is_active) VALUES (?, 1, TRUE) RETURNING id",
                Long.class, "Snacks-" + tag
        );
        Long itemId = SUPERUSER_JDBC.queryForObject(
                """
                INSERT INTO public.food_items (category_id, name, description, portion_label, price, is_veg, is_available, is_active, max_qty_per_order)
                VALUES (?, ?, 'Butter popcorn', 'Tub', 210.00, TRUE, TRUE, TRUE, 5)
                RETURNING id
                """,
                Long.class, catId, "Popcorn-" + tag
        );

        String hash = new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, 12).encode("Password123");
        String userEmail = "foodu_" + tag + "@cinepulse.local";
        String adminEmail = "fooda_" + tag + "@cinepulse.local";
        long userId = APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, NULL)", Long.class, "Food User", userEmail, hash);
        APP_JDBC.update(
                "UPDATE public.users SET whatsapp_number = '+919876543210', whatsapp_opt_in = TRUE, whatsapp_opted_in_at = NOW(), whatsapp_consent_source = 'REGISTRATION' WHERE id = ?",
                userId);
        long adminId = APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, NULL)", Long.class, "Food Admin", adminEmail, hash);
        Long adminRoleId = SUPERUSER_JDBC.queryForObject("SELECT id FROM public.roles WHERE name = 'ADMIN'", Long.class);
        SUPERUSER_JDBC.update("UPDATE public.users SET role_id = ?, authz_version = authz_version + 1 WHERE id = ?", adminRoleId, adminId);

        stringRedisTemplate.delete(RedisKeys.rateLimitHold(userId));
        String userToken = login(userEmail, "10.50.1.1");
        String adminToken = login(adminEmail, "10.50.1.2");

        // 1. Public menu contains seeded item
        mockMvc.perform(get("/api/v1/food/menu"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.id==" + itemId + ")].price").value(210.0));

        // 2. Hold seat 0
        long heldSeatId = show.seatIds().get(0);
        long unownedSeatId = show.seatIds().get(1);
        MvcResult holdRes = mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showId\":" + show.showId() + ",\"seatIds\":[" + heldSeatId + "]}"))
                .andExpect(status().isCreated())
                .andReturn();
        long bookingId = jsonMapper.readTree(holdRes.getResponse().getContentAsString()).get("bookingId").asLong();

        // 3. Rejects delivery seat not belonging to booking
        mockMvc.perform(put("/api/v1/bookings/" + bookingId + "/food")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderType\":\"INTERVAL_SEAT_DELIVERY\",\"deliverySeatId\":" + unownedSeatId + ",\"items\":[{\"foodItemId\":" + itemId + ",\"quantity\":2}]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_DELIVERY_SEAT"));

        // 4. Rejects quantity > max_qty_per_order (5)
        mockMvc.perform(put("/api/v1/bookings/" + bookingId + "/food")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderType\":\"INTERVAL_SEAT_DELIVERY\",\"deliverySeatId\":" + heldSeatId + ",\"items\":[{\"foodItemId\":" + itemId + ",\"quantity\":6}]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("FOOD_QTY_EXCEEDED"));

        // 5. Attaches 2x Popcorn (420.00) + 25.00 interval delivery fee = 445.00
        MvcResult attachRes = mockMvc.perform(put("/api/v1/bookings/" + bookingId + "/food")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderType\":\"INTERVAL_SEAT_DELIVERY\",\"deliverySeatId\":" + heldSeatId + ",\"items\":[{\"foodItemId\":" + itemId + ",\"quantity\":2}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.foodSubtotal").value(420.0))
                .andExpect(jsonPath("$.deliveryFee").value(25.0))
                .andExpect(jsonPath("$.foodTotal").value(445.0))
                .andExpect(jsonPath("$.status").value("PENDING_PAYMENT"))
                .andReturn();
        long foodOrderId = jsonMapper.readTree(attachRes.getResponse().getContentAsString()).get("id").asLong();

        // 6. Payment confirmation transitions food order PENDING_PAYMENT -> ORDER_RECEIVED
        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + bookingId + ",\"paymentMethod\":\"UPI\",\"simulateOutcome\":\"SUCCESS\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingStatus").value("CONFIRMED"));

        mockMvc.perform(get("/api/v1/bookings/" + bookingId + "/food")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ORDER_RECEIVED"));

        // 7. Staff advances ORDER_RECEIVED -> PREPARING; user cannot cancel once PREPARING
        mockMvc.perform(patch("/api/v1/admin/food/orders/" + foodOrderId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newStatus\":\"PREPARING\",\"note\":\"Popping now\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PREPARING"));

        mockMvc.perform(post("/api/v1/bookings/" + bookingId + "/food/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("FOOD_ORDER_ALREADY_PREPARING"));

        // 8. Illegal jump PREPARING -> DELIVERED -> ORDER_RECEIVED rejected
        mockMvc.perform(patch("/api/v1/admin/food/orders/" + foodOrderId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newStatus\":\"DELIVERED\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/v1/admin/food/orders/" + foodOrderId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newStatus\":\"ORDER_RECEIVED\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));
    }

    private String login(String email, String ip) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/mobile/auth/login")
                        .with(req -> {
                            req.setRemoteAddr(ip);
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return jsonMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asString();
    }
}
