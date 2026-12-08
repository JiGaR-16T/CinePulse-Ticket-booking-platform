package com.cinepulse.db;

import com.cinepulse.auth.AuthController;
import jakarta.servlet.http.Cookie;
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

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AuthWebCookieAndCsrfIT extends AbstractSpringFoundationIT {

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
    void registrationValidatesFieldsBlocksEscalationAndHashesWithBcrypt12() throws Exception {
        String email = "reg_" + UUID.randomUUID() + "@cinepulse.local";
        String body = """
                {
                  "name": "Aarav Sharma",
                  "email": "%s",
                  "phone": "+919876543210",
                  "whatsappNumber": "+919876543210",
                  "whatsappOptIn": true,
                  "password": "Password123"
                }
                """.formatted(email);

        MvcResult created = mockMvc.perform(post("/api/v1/users/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Aarav Sharma"))
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.ticketMode").value("M_TICKET"))
                .andExpect(content().string(not(containsString("password"))))
                .andExpect(content().string(not(containsString("$2"))))
                .andReturn();

        JsonNode createdJson = jsonMapper.readTree(created.getResponse().getContentAsString());
        long userId = createdJson.get("userId").asLong();

        Map<String, Object> dbUser = SUPERUSER_JDBC.queryForMap(
                """
                SELECT u.password, r.name AS role_name, u.whatsapp_opt_in
                FROM public.users u
                JOIN public.roles r ON r.id = u.role_id
                WHERE u.id = ?
                """,
                userId
        );
        assertThat(dbUser.get("role_name")).isEqualTo("USER");
        assertThat(dbUser.get("whatsapp_opt_in")).isEqualTo(true);
        assertThat(dbUser.get("password").toString()).matches("^\\$2[aby]\\$12\\$[./A-Za-z0-9]{53}$");

        // Duplicate email (mixed case) -> 409 Conflict
        String dupBody = """
                {
                  "name": "Other Person",
                  "email": " %s ",
                  "whatsappNumber": "+919876543211",
                  "whatsappOptIn": true,
                  "password": "Password123"
                }
                """.formatted(email.toUpperCase());
        mockMvc.perform(post("/api/v1/users/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(dupBody))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("DUPLICATE_RESOURCE"));

        // Weak passwords -> 400
        for (String weak : List.of("short", "onlyletters", "12345678", "a".repeat(72) + "1")) {
            mockMvc.perform(post("/api/v1/users/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"Test User\",\"email\":\"w_" + UUID.randomUUID() + "@x.com\",\"password\":\"" + weak + "\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }

        // Extra privilege / id fields -> 400 UNKNOWN_PROPERTY (roleId, isAdmin, id, roleName, privilegeLevel)
        for (String badFieldJson : List.of(
                "{\"name\":\"Hacker\",\"email\":\"h1@x.com\",\"password\":\"Password123\",\"roleId\":2}",
                "{\"name\":\"Hacker\",\"email\":\"h2@x.com\",\"password\":\"Password123\",\"isAdmin\":true,\"id\":1}",
                "{\"name\":\"Hacker\",\"email\":\"h3@x.com\",\"password\":\"Password123\",\"roleName\":\"ADMIN\"}",
                "{\"name\":\"Hacker\",\"email\":\"h4@x.com\",\"password\":\"Password123\",\"privilegeLevel\":\"SUPER\"}"
        )) {
            mockMvc.perform(post("/api/v1/users/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(badFieldJson))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("UNKNOWN_PROPERTY"))
                    .andExpect(content().string(not(containsString("Password123"))))
                    .andExpect(content().string(not(containsString("$2"))));
        }
    }

    @Test
    void webLoginRefreshCsrfOriginReplayAndLogoutFullLifecycle() throws Exception {
        String email = "web_" + UUID.randomUUID() + "@cinepulse.local";
        registerUser(email, "Web User", "Password123");

        // Wrong password and unknown email return identical 401 bodies (status, code, title, detail)
        MvcResult wrongPass = mockMvc.perform(post("/api/v1/users/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"WrongPass123\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andReturn();

        MvcResult unknownEmail = mockMvc.perform(post("/api/v1/users/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"missing_" + email + "\",\"password\":\"WrongPass123\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andReturn();

        JsonNode wpJson = jsonMapper.readTree(wrongPass.getResponse().getContentAsString());
        JsonNode ueJson = jsonMapper.readTree(unknownEmail.getResponse().getContentAsString());
        assertThat(wpJson.get("status").asInt()).isEqualTo(ueJson.get("status").asInt());
        assertThat(wpJson.get("code").asText()).isEqualTo(ueJson.get("code").asText());
        assertThat(wpJson.get("title").asText()).isEqualTo(ueJson.get("title").asText());
        assertThat(wpJson.get("detail").asText()).isEqualTo(ueJson.get("detail").asText());

        // Valid login sets HttpOnly, SameSite=Lax, Path=/api/v1/users, Max-Age=604800, Secure (cookie-secure=true) & XSRF-TOKEN cookie, no refreshToken in JSON
        MvcResult loginResult = mockMvc.perform(post("/api/v1/users/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.expiresInSec").value(900))
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andExpect(jsonPath("$.user.role").value("USER"))
                .andReturn();

        List<String> setCookies = loginResult.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        assertThat(setCookies).anyMatch(h -> h.startsWith("cinepulse_refresh=")
                && h.contains("HttpOnly")
                && h.contains("SameSite=Lax")
                && h.contains("Path=/api/v1/users")
                && h.contains("Max-Age=604800")
                && h.contains("Secure"));
        assertThat(setCookies).anyMatch(h -> h.startsWith("XSRF-TOKEN=")
                && !h.contains("HttpOnly")
                && h.contains("Path=/")
                && h.contains("SameSite=Lax")
                && h.contains("Max-Age=604800"));

        Cookie refreshCookie1 = loginResult.getResponse().getCookie(AuthController.REFRESH_COOKIE_NAME);
        Cookie xsrfCookie1 = loginResult.getResponse().getCookie(AuthController.XSRF_COOKIE_NAME);
        assertThat(refreshCookie1).isNotNull();
        assertThat(xsrfCookie1).isNotNull();
        JsonNode loginJson = jsonMapper.readTree(loginResult.getResponse().getContentAsString());
        assertThat(loginJson.get("csrfToken").asString()).isEqualTo(xsrfCookie1.getValue());

        // Missing XSRF header -> 403
        mockMvc.perform(post("/api/v1/users/refresh")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .cookie(refreshCookie1, xsrfCookie1))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_TOKEN_INVALID"));

        // Mismatched XSRF header -> 403
        mockMvc.perform(post("/api/v1/users/refresh")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(AuthController.XSRF_HEADER_NAME, "mismatched-xsrf")
                        .cookie(refreshCookie1, xsrfCookie1))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_TOKEN_INVALID"));

        // Wrong or missing Origin -> 403
        mockMvc.perform(post("/api/v1/users/refresh")
                        .header(HttpHeaders.ORIGIN, "https://evil.example")
                        .header(AuthController.XSRF_HEADER_NAME, xsrfCookie1.getValue())
                        .cookie(refreshCookie1, xsrfCookie1))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/users/refresh")
                        .header(AuthController.XSRF_HEADER_NAME, xsrfCookie1.getValue())
                        .cookie(refreshCookie1, xsrfCookie1))
                .andExpect(status().isForbidden());

        // Valid refresh rotates cookie and XSRF token
        MvcResult refreshResult = mockMvc.perform(post("/api/v1/users/refresh")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(AuthController.XSRF_HEADER_NAME, xsrfCookie1.getValue())
                        .cookie(refreshCookie1, xsrfCookie1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andReturn();

        Cookie refreshCookie2 = refreshResult.getResponse().getCookie(AuthController.REFRESH_COOKIE_NAME);
        Cookie xsrfCookie2 = refreshResult.getResponse().getCookie(AuthController.XSRF_COOKIE_NAME);
        assertThat(refreshCookie2).isNotNull();
        assertThat(refreshCookie2.getValue()).isNotEqualTo(refreshCookie1.getValue());
        assertThat(xsrfCookie2).isNotNull();
        JsonNode refreshJson = jsonMapper.readTree(refreshResult.getResponse().getContentAsString());
        assertThat(refreshJson.get("csrfToken").asString()).isEqualTo(xsrfCookie2.getValue());

        // Replay of OLD token -> 401 and revokes entire family (so refreshCookie2 is also rejected!)
        mockMvc.perform(post("/api/v1/users/refresh")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(AuthController.XSRF_HEADER_NAME, xsrfCookie1.getValue())
                        .cookie(refreshCookie1, xsrfCookie1))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("REFRESH_TOKEN_REUSE_DETECTED"));

        mockMvc.perform(post("/api/v1/users/refresh")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(AuthController.XSRF_HEADER_NAME, xsrfCookie2.getValue())
                        .cookie(refreshCookie2, xsrfCookie2))
                .andExpect(status().isUnauthorized());

        // Fresh login then empty-body logout with form Content-Type (matching PowerShell/curl defaults),
        // verifying allSessions JSON body also works on a subsequent login
        MvcResult login2 = mockMvc.perform(post("/api/v1/users/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        Cookie refreshCookie3 = login2.getResponse().getCookie(AuthController.REFRESH_COOKIE_NAME);
        Cookie xsrfCookie3 = login2.getResponse().getCookie(AuthController.XSRF_COOKIE_NAME);

        // Missing Origin on /logout -> 403
        mockMvc.perform(post("/api/v1/users/logout")
                        .header(AuthController.XSRF_HEADER_NAME, xsrfCookie3.getValue())
                        .cookie(refreshCookie3, xsrfCookie3))
                .andExpect(status().isForbidden());

        MvcResult emptyBodyLogout = mockMvc.perform(post("/api/v1/users/logout")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(AuthController.XSRF_HEADER_NAME, xsrfCookie3.getValue())
                        .cookie(refreshCookie3, xsrfCookie3))
                .andExpect(status().isNoContent())
                .andReturn();
        assertThat(emptyBodyLogout.getResponse().getCookie(AuthController.REFRESH_COOKIE_NAME).getMaxAge()).isZero();
        assertThat(emptyBodyLogout.getResponse().getCookie(AuthController.XSRF_COOKIE_NAME).getMaxAge()).isZero();

        // Single-session logout revokes the refresh hash
        mockMvc.perform(post("/api/v1/users/refresh")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(AuthController.XSRF_HEADER_NAME, xsrfCookie3.getValue())
                        .cookie(refreshCookie3, xsrfCookie3))
                .andExpect(status().isUnauthorized());

        Long verBeforeAllLogout = SUPERUSER_JDBC.queryForObject(
                "SELECT authz_version FROM public.users WHERE email = ?", Long.class, email
        );

        // Login again and logout with JSON allSessions=true body -> bumps authz_version & invalidates access token too
        MvcResult login3 = mockMvc.perform(post("/api/v1/users/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String accessToken3 = jsonMapper.readTree(login3.getResponse().getContentAsString()).get("accessToken").asText();
        Cookie refreshCookie4 = login3.getResponse().getCookie(AuthController.REFRESH_COOKIE_NAME);
        Cookie xsrfCookie4 = login3.getResponse().getCookie(AuthController.XSRF_COOKIE_NAME);

        MvcResult logoutRes = mockMvc.perform(post("/api/v1/users/logout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"allSessions\":true}")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(AuthController.XSRF_HEADER_NAME, xsrfCookie4.getValue())
                        .cookie(refreshCookie4, xsrfCookie4))
                .andExpect(status().isNoContent())
                .andReturn();

        assertThat(logoutRes.getResponse().getCookie(AuthController.REFRESH_COOKIE_NAME).getMaxAge()).isZero();
        assertThat(logoutRes.getResponse().getCookie(AuthController.XSRF_COOKIE_NAME).getMaxAge()).isZero();

        Long verAfterAllLogout = SUPERUSER_JDBC.queryForObject(
                "SELECT authz_version FROM public.users WHERE email = ?", Long.class, email
        );
        assertThat(verAfterAllLogout).isEqualTo(verBeforeAllLogout + 1);

        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken3))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void inactiveUserCannotLoginOrRefresh() throws Exception {
        String email = "inactive_" + UUID.randomUUID() + "@cinepulse.local";
        long userId = registerUser(email, "Inactive User", "Password123");

        MvcResult login = mockMvc.perform(post("/api/v1/users/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        Cookie refreshCookie = login.getResponse().getCookie(AuthController.REFRESH_COOKIE_NAME);
        Cookie xsrfCookie = login.getResponse().getCookie(AuthController.XSRF_COOKIE_NAME);

        SUPERUSER_JDBC.update(
                "UPDATE public.users SET is_active = FALSE, authz_version = authz_version + 1 WHERE id = ?",
                userId
        );

        mockMvc.perform(post("/api/v1/users/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_DEACTIVATED"));

        mockMvc.perform(post("/api/v1/users/refresh")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(AuthController.XSRF_HEADER_NAME, xsrfCookie.getValue())
                        .cookie(refreshCookie, xsrfCookie))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_DEACTIVATED"));
    }

    private long registerUser(String email, String name, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/users/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\",\"email\":\"" + email + "\",\"whatsappNumber\":\"+919876543210\",\"whatsappOptIn\":true,\"password\":\"" + password + "\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        return jsonMapper.readTree(res.getResponse().getContentAsString()).get("userId").asLong();
    }
}
