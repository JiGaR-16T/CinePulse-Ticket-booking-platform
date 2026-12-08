package com.cinepulse.db;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ProfileAndPasswordResetIT extends AbstractSpringFoundationIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @BeforeEach
    void clearDefaultIpRateLimit() {
        stringRedisTemplate.delete("ratelimit:login:127.0.0.1");
        stringRedisTemplate.delete("ratelimit:forgot:127.0.0.1");
    }

    @Test
    void profileMaskingWhatsappOptInValidationAndPasswordChangeWorkEndToEnd() throws Exception {
        String email = "prof_" + UUID.randomUUID() + "@cinepulse.local";
        mockMvc.perform(post("/api/v1/users/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Priya Nair\",\"email\":\"" + email + "\",\"whatsappNumber\":\"+919876543210\",\"whatsappOptIn\":true,\"password\":\"Password123\"}"))
                .andExpect(status().isCreated());

        MvcResult login = mockMvc.perform(post("/api/v1/mobile/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode loginJson = jsonMapper.readTree(login.getResponse().getContentAsString());
        String accessToken = loginJson.get("accessToken").asText();
        String refreshToken = loginJson.get("refreshToken").asText();
        long userId = loginJson.get("user").get("userId").asLong();

        // Forbidden privilege/immutable fields (role, email, isActive, authzVersion) & invalid enums on PUT /users/me -> 400
        for (String extraFieldJson : new String[]{
                "{\"name\":\"Priya Nair\",\"whatsappOptIn\":false,\"ticketMode\":\"M_TICKET\",\"fbPreference\":true,\"role\":\"ADMIN\"}",
                "{\"name\":\"Priya Nair\",\"whatsappOptIn\":false,\"ticketMode\":\"M_TICKET\",\"fbPreference\":true,\"email\":\"evil@x.com\"}",
                "{\"name\":\"Priya Nair\",\"whatsappOptIn\":false,\"ticketMode\":\"M_TICKET\",\"fbPreference\":true,\"isActive\":false}",
                "{\"name\":\"Priya Nair\",\"whatsappOptIn\":false,\"ticketMode\":\"M_TICKET\",\"fbPreference\":true,\"authzVersion\":99}"
        }) {
            mockMvc.perform(put("/api/v1/users/me")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(extraFieldJson))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("UNKNOWN_PROPERTY"));
        }

        // Invalid ticketMode enum or invalid fbPreference type -> 400 ProblemDetail
        mockMvc.perform(put("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Priya Nair\",\"whatsappOptIn\":false,\"ticketMode\":\"DRONE\",\"fbPreference\":true}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
        mockMvc.perform(put("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Priya Nair\",\"whatsappOptIn\":false,\"ticketMode\":\"M_TICKET\",\"fbPreference\":\"notbool\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));

        // Opt-in without valid E.164 WhatsApp number -> 400
        mockMvc.perform(put("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Priya Nair",
                                  "whatsappNumber": "9876543210",
                                  "whatsappOptIn": true,
                                  "ticketMode": "M_TICKET",
                                  "fbPreference": false
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_WHATSAPP_NUMBER"));

        // Valid opt-in with E.164 sets timestamp and consent source = PROFILE_SETTINGS; GET /me masks number
        mockMvc.perform(put("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Priya K Nair",
                                  "phone": "+919876543210",
                                  "whatsappNumber": "+919876543210",
                                  "whatsappOptIn": true,
                                  "ticketMode": "BOX_OFFICE_PICKUP",
                                  "fbPreference": false
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Priya K Nair"))
                .andExpect(jsonPath("$.whatsappNumber").value("+91******3210"))
                .andExpect(jsonPath("$.whatsappOptIn").value(true))
                .andExpect(jsonPath("$.whatsappOptedInAt").isNotEmpty())
                .andExpect(jsonPath("$.ticketMode").value("BOX_OFFICE_PICKUP"))
                .andExpect(jsonPath("$.fbPreference").value(false));

        Map<String, Object> consentCols = SUPERUSER_JDBC.queryForMap(
                "SELECT whatsapp_consent_source, whatsapp_opted_in_at FROM public.users WHERE id = ?",
                userId
        );
        assertThat(consentCols.get("whatsapp_consent_source")).isEqualTo("PROFILE_SETTINGS");
        assertThat(consentCols.get("whatsapp_opted_in_at")).isNotNull();

        // Wrong current password -> 400
        mockMvc.perform(put("/api/v1/users/me/password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"WrongOld123\",\"newPassword\":\"NewPassword123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CURRENT_PASSWORD"));

        // Valid password change -> 204, revokes existing JWT and refresh tokens
        mockMvc.perform(put("/api/v1/users/me/password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"Password123\",\"newPassword\":\"NewPassword123\"}"))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/mobile/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void nonDevForgotPasswordOmitsResetTokenAndPreventsEnumeration() throws Exception {
        String existing = "nondev_" + UUID.randomUUID() + "@cinepulse.local";
        mockMvc.perform(post("/api/v1/users/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Reset User\",\"email\":\"" + existing + "\",\"whatsappNumber\":\"+919876543210\",\"whatsappOptIn\":true,\"password\":\"Password123\"}"))
                .andExpect(status().isCreated());

        MvcResult r1 = mockMvc.perform(post("/api/v1/users/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + existing + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.devResetToken").doesNotExist())
                .andReturn();

        MvcResult r2 = mockMvc.perform(post("/api/v1/users/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"unknown_" + existing + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.devResetToken").doesNotExist())
                .andReturn();

        assertThat(r1.getResponse().getContentAsString()).isEqualTo(r2.getResponse().getContentAsString());
    }
}
