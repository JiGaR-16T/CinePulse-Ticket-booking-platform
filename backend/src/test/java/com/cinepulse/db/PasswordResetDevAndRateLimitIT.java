package com.cinepulse.db;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@TestPropertySource(properties = {
        "spring.flyway.locations=classpath:db/migration/common",
        "cinepulse.security.password-reset-ttl-seconds=2",
        "cinepulse.security.login-rate-limit-per-minute=3",
        "cinepulse.security.forgot-password-rate-limit-per-minute=2"
})
class PasswordResetDevAndRateLimitIT extends AbstractSpringFoundationIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void devForgotPasswordReturnsSingleUseAndTtlExpiringResetTokenAndRateLimitsEnforce429() throws Exception {
        String email = "devreset_" + UUID.randomUUID() + "@cinepulse.local";
        mockMvc.perform(post("/api/v1/users/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Dev Reset\",\"email\":\"" + email + "\",\"whatsappNumber\":\"+919876543210\",\"whatsappOptIn\":true,\"password\":\"Password123\"}"))
                .andExpect(status().isCreated());

        // Login before reset using isolated test IP
        MvcResult loginRes = mockMvc.perform(post("/api/v1/mobile/auth/login")
                        .with(req -> { req.setRemoteAddr("10.0.1.99"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String oldAccessToken = jsonMapper.readTree(loginRes.getResponse().getContentAsString()).get("accessToken").asText();
        String oldRefresh = jsonMapper.readTree(loginRes.getResponse().getContentAsString()).get("refreshToken").asText();

        // Dev forgot-password returns devResetToken
        MvcResult forgot1 = mockMvc.perform(post("/api/v1/users/forgot-password")
                        .with(req -> { req.setRemoteAddr("10.0.1.10"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.devResetToken").isNotEmpty())
                .andReturn();
        String resetToken1 = jsonMapper.readTree(forgot1.getResponse().getContentAsString()).get("devResetToken").asText();

        Long verBeforeReset = SUPERUSER_JDBC.queryForObject(
                "SELECT authz_version FROM public.users WHERE email = ?", Long.class, email
        );

        // Single-use reset updates password, bumps authz_version, and revokes existing sessions
        mockMvc.perform(post("/api/v1/users/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + resetToken1 + "\",\"newPassword\":\"ResetPass456\"}"))
                .andExpect(status().isOk());

        Long verAfterReset = SUPERUSER_JDBC.queryForObject(
                "SELECT authz_version FROM public.users WHERE email = ?", Long.class, email
        );
        org.assertj.core.api.Assertions.assertThat(verAfterReset).isEqualTo(verBeforeReset + 1);

        // Replay of used reset token -> 410 Gone
        mockMvc.perform(post("/api/v1/users/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + resetToken1 + "\",\"newPassword\":\"ResetPass789\"}"))
                .andExpect(status().isGone());

        // Existing JWT & refresh revoked
        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + oldAccessToken))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/mobile/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + oldRefresh + "\"}"))
                .andExpect(status().isUnauthorized());

        // Short TTL expiry test (2 seconds)
        MvcResult forgot2 = mockMvc.perform(post("/api/v1/users/forgot-password")
                        .with(req -> { req.setRemoteAddr("10.0.1.10"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String resetToken2 = jsonMapper.readTree(forgot2.getResponse().getContentAsString()).get("devResetToken").asText();

        // 3rd forgot-password call from same IP within window -> 429 with Retry-After
        mockMvc.perform(post("/api/v1/users/forgot-password")
                        .with(req -> { req.setRemoteAddr("10.0.1.10"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));

        Thread.sleep(2300L);
        mockMvc.perform(post("/api/v1/users/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + resetToken2 + "\",\"newPassword\":\"ResetPass999\"}"))
                .andExpect(status().isGone());

        // Login rate limit: 3 allowed, 4th blocked 429 with Retry-After
        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post("/api/v1/users/login")
                            .with(req -> { req.setRemoteAddr("10.0.2.20"); return req; })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"" + email + "\",\"password\":\"WrongPass123\"}"))
                    .andExpect(status().isUnauthorized());
        }
        mockMvc.perform(post("/api/v1/users/login")
                        .with(req -> { req.setRemoteAddr("10.0.2.20"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"WrongPass123\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));

        // Verify dev profile omits Secure flag on web refresh cookie (cookie-secure: false in application-dev.yml)
        MvcResult devWebLogin = mockMvc.perform(post("/api/v1/users/login")
                        .with(req -> { req.setRemoteAddr("10.0.2.21"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"ResetPass456\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String setCookieHeader = devWebLogin.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        org.assertj.core.api.Assertions.assertThat(setCookieHeader)
                .startsWith("cinepulse_refresh=")
                .contains("HttpOnly")
                .doesNotContain("Secure");

        // OpenAPI docs available in dev profile and document new auth/user endpoints
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/users/login']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/mobile/auth/login']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/admin/users']").exists());
    }
}
