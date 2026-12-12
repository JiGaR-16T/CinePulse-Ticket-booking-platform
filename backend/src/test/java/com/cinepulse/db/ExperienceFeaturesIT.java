package com.cinepulse.db;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class ExperienceFeaturesIT extends AbstractSpringFoundationIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    private String loginMobile(String email) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/mobile/auth/login")
                        .with(req -> {
                            req.setRemoteAddr("10.0.8." + (Math.abs(email.hashCode()) % 200 + 1));
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return jsonMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asText();
    }

    @Test
    void remindersSupportTicketsEventsLoyaltyAndSettingsWorkEndToEnd() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        String tag = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String hash = new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, 12).encode("Password123");
        String userEmail = "exp_u_" + tag + "@cinepulse.local";
        String adminEmail = "exp_a_" + tag + "@cinepulse.local";
        APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, NULL)",
                Long.class, "Exp User", userEmail, hash
        );
        Long adminId = APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, NULL)",
                Long.class, "Exp Admin", adminEmail, hash
        );
        Long adminRoleId = SUPERUSER_JDBC.queryForObject("SELECT id FROM public.roles WHERE name = 'ADMIN'", Long.class);
        SUPERUSER_JDBC.update("UPDATE public.users SET role_id = ?, authz_version = authz_version + 1 WHERE id = ?", adminRoleId, adminId);
        String userToken = loginMobile(userEmail);
        String adminToken = loginMobile(adminEmail);

        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("exp_" + tag, new BigDecimal("200.00"), 2);
        Long cityId = SUPERUSER_JDBC.queryForObject(
                "SELECT t.city_id FROM public.shows sh JOIN public.screens sc ON sc.id = sh.screen_id JOIN public.theaters t ON t.id = sc.theater_id WHERE sh.id = ?",
                Long.class, show.showId());

        // 1. Movie Release Reminders (Notify Me)
        mockMvc.perform(post("/api/v1/reminders/" + show.movieId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.movieId").value(show.movieId()));

        mockMvc.perform(get("/api/v1/reminders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].movieId").value(show.movieId()));

        mockMvc.perform(delete("/api/v1/reminders/" + show.movieId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isNoContent());

        // 2. Support Tickets (customer create + admin resolve + non-admin blocked)
        MvcResult ticketRes = mockMvc.perform(post("/api/v1/support/tickets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"category":"BOOKING","subject":"Need invoice copy","message":"Please share demo booking summary."}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andReturn();
        long ticketId = jsonMapper.readTree(ticketRes.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(patch("/api/v1/admin/support/tickets/" + ticketId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"RESOLVED\",\"adminReply\":\"Forbidden\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(patch("/api/v1/admin/support/tickets/" + ticketId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"RESOLVED\",\"adminReply\":\"Available in My Bookings.\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"));

        // 3. Events + Mock Booking + Demo Loyalty Points
        MvcResult evtRes = mockMvc.perform(post("/api/v1/admin/events")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Demo Jazz Night %s",
                                  "category": "CONCERT",
                                  "cityId": %d,
                                  "venueName": "CinePulse Arena",
                                  "artistName": "The Quartet",
                                  "description": "Live demo show",
                                  "eventDate": "%s",
                                  "basePrice": 500.00,
                                  "availableSeats": 50,
                                  "isActive": true
                                }
                                """.formatted(tag, cityId, Instant.now().plus(3, ChronoUnit.DAYS).toString())))
                .andExpect(status().isCreated())
                .andReturn();
        long eventId = jsonMapper.readTree(evtRes.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(post("/api/v1/events/" + eventId + "/book")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":2}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalAmount").value(1000.00))
                .andExpect(jsonPath("$.paymentMode").value("MOCK"));

        mockMvc.perform(get("/api/v1/loyalty/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pointsBalance").value(50))
                .andExpect(jsonPath("$.demoProgramme").value(true));

        // 4. Admin System Settings
        mockMvc.perform(put("/api/v1/admin/settings/seat_lock_minutes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":\"12\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.value").value("12"));
    }
}
