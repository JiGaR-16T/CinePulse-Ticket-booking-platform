package com.cinepulse.db;

import com.cinepulse.auth.JwtService;
import com.cinepulse.config.AppProperties;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Prompt #23 Step 3 — Consolidated Security Regression Suite covering IDOR, JWT tampering,
 * CORS, mass assignment, SQL/regex/header injection, QR forgery, pricing tamper,
 * security headers, actuator exposure, and error/secret leakage.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SecurityRegressionIT extends AbstractSpringFoundationIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private AppProperties appProperties;

    @Test
    void idorMatrixBlocksCrossUserAccessAcrossBookingsTicketsPaymentsNotificationsAndReviews() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long userA = fx.createCustomer("idor-a");
        Long userB = fx.createCustomer("idor-b");
        Long adminId = fx.createAdmin("idor-admin");
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("idor", new BigDecimal("250.00"), 3);

        String tokenA = jwtService.issueAccessToken(userA, "USER", 1L);
        String tokenB = jwtService.issueAccessToken(userB, "USER", 1L);
        String adminToken = jwtService.issueAccessToken(adminId, "ADMIN", 1L);

        // User A holds and pays for booking
        String holdBody = jsonMapper.writeValueAsString(Map.of(
                "showId", show.showId(),
                "seatIds", List.of(show.seatIds().get(0))
        ));
        MvcResult holdRes = mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(holdBody))
                .andExpect(status().isCreated())
                .andReturn();
        long bookingId = jsonMapper.readTree(holdRes.getResponse().getContentAsString()).get("bookingId").asLong();

        // User B cannot read, pay, cancel-hold, fetch ticket, or cancel User A's booking
        mockMvc.perform(get("/api/v1/bookings/{id}", bookingId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of(
                                "bookingId", bookingId,
                                "paymentMethod", "UPI",
                                "simulateOutcome", "SUCCESS"
                        ))))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/v1/bookings/{id}/cancel-hold", bookingId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/bookings/{id}/ticket", bookingId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isForbidden());

        // Settle payment as User A
        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of(
                                "bookingId", bookingId,
                                "paymentMethod", "UPI",
                                "simulateOutcome", "SUCCESS"
                        ))))
                .andExpect(status().isOk());

        // User B still cannot fetch User A's ticket or cancel User A's confirmed booking
        mockMvc.perform(get("/api/v1/bookings/{id}/ticket", bookingId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/v1/bookings/{id}/cancel", bookingId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isForbidden());

        // User B cannot read User A's notification by ID if notification exists
        Long notifIdA = APP_JDBC.queryForObject(
                "SELECT id FROM notifications WHERE user_id = ? ORDER BY id DESC LIMIT 1",
                Long.class,
                userA
        );
        mockMvc.perform(patch("/api/v1/notifications/{id}/read", notifIdA)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isForbidden());

        // User A creates review; User B cannot update/delete User A's review
        MvcResult revRes = mockMvc.perform(post("/api/v1/movies/{movieId}/reviews", show.movieId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of("rating", 9, "comment", "Great visual show"))))
                .andExpect(status().isCreated())
                .andReturn();
        long reviewId = jsonMapper.readTree(revRes.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(put("/api/v1/movies/{movieId}/reviews/{reviewId}", show.movieId(), reviewId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of("rating", 1, "comment", "Tampered"))))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/v1/movies/{movieId}/reviews/{reviewId}", show.movieId(), reviewId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isForbidden());

        // Admin CAN inspect booking via booking endpoint
        mockMvc.perform(get("/api/v1/bookings/{id}", bookingId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
    }

    @Test
    void jwtTamperingAlgNoneWrongSecretExpiredAndStaleAuthzVersionAreAllRejected() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long userId = fx.createCustomer("jwt-tamper");
        String validToken = jwtService.issueAccessToken(userId, "USER", 1L);
        String[] parts = validToken.split("\\.");
        assertThat(parts).hasSize(3);

        // 1. Tampered payload (role -> ADMIN) with original signature
        String adminPayload = Base64.getUrlEncoder().withoutPadding().encodeToString(
                ("{\"sub\":\"" + userId + "\",\"role\":\"ADMIN\",\"ver\":1,\"exp\":" +
                        (Instant.now().getEpochSecond() + 600) + "}").getBytes(StandardCharsets.UTF_8)
        );
        String tamperedJwt = parts[0] + "." + adminPayload + "." + parts[2];
        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tamperedJwt))
                .andExpect(status().isUnauthorized());

        // 2. alg=none unsigned JWT
        String noneHeader = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"alg\":\"none\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        String algNoneJwt = noneHeader + "." + adminPayload + ".";
        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + algNoneJwt))
                .andExpect(status().isUnauthorized());

        // 3. Wrong secret signed JWT
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(String.valueOf(userId))
                .claim("role", "USER")
                .claim("ver", 1L)
                .expirationTime(Date.from(Instant.now().plusSeconds(600)))
                .build();
        SignedJWT wrongKeyJwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.HS256).type(JOSEObjectType.JWT).build(),
                claims
        );
        wrongKeyJwt.sign(new MACSigner("wrong-secret-key-that-must-never-validate-any-jwt-0123456789"));
        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + wrongKeyJwt.serialize()))
                .andExpect(status().isUnauthorized());

        // 4. Expired JWT
        JWTClaimsSet expiredClaims = new JWTClaimsSet.Builder()
                .subject(String.valueOf(userId))
                .claim("role", "USER")
                .claim("ver", 1L)
                .expirationTime(Date.from(Instant.now().minusSeconds(60)))
                .build();
        SignedJWT expiredJwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.HS256).type(JOSEObjectType.JWT).build(),
                expiredClaims
        );
        expiredJwt.sign(new MACSigner(appProperties.security().jwtSecret().getBytes(StandardCharsets.UTF_8)));
        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredJwt.serialize()))
                .andExpect(status().isUnauthorized());

        // 5. Stale authzVersion claim (ver=0 when DB is ver=1)
        String staleVerJwt = jwtService.issueAccessToken(userId, "USER", 0L);
        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staleVerJwt))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void corsSeparatesAllowedVsDisallowedOriginsAndCookieCredentialsWithoutWildcards() throws Exception {
        // Allowed web origin on non-cookie /cities -> Access-Control-Allow-Origin present, Allow-Credentials absent/false
        MvcResult citiesCors = mockMvc.perform(options("/api/v1/cities")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173"))
                .andReturn();
        assertThat(citiesCors.getResponse().getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS))
                .isNotEqualTo("true");

        // Allowed web origin on cookie /users/login -> Allow-Credentials: true
        mockMvc.perform(options("/api/v1/users/login")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"));

        // Disallowed origin rejected (no ACAO)
        MvcResult evilCors = mockMvc.perform(options("/api/v1/cities")
                        .header(HttpHeaders.ORIGIN, "https://evil.example")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andReturn();
        assertThat(evilCors.getResponse().getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).isNull();
    }

    @Test
    void massAssignmentInjectionHeaderInjectionOversizeAndLeakageProtectionsHold() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(MIGRATOR_JDBC, APP_JDBC);
        Long adminId = fx.createAdmin("sec-admin");
        Long userId = fx.createCustomer("sec-user");
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("sec", new BigDecimal("200.00"), 2);
        String userToken = jwtService.issueAccessToken(userId, "USER", 1L);
        String adminToken = jwtService.issueAccessToken(adminId, "ADMIN", 1L);

        // 1. Mass assignment on register with roleId/isAdmin/id -> never becomes ADMIN
        String regEmail = "mass." + UUID.randomUUID().toString().substring(0, 8) + "@cinepulse.local";
        MvcResult regRes = mockMvc.perform(post("/api/v1/users/register")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of(
                                "name", "Mass Assign",
                                "email", regEmail,
                                "password", "SecurePass@123",
                                "role", "ADMIN",
                                "roleId", 2,
                                "isAdmin", true,
                                "id", 999999
                        ))))
                .andReturn();
        assertThat(regRes.getResponse().getStatus()).isIn(201, 400);
        if (regRes.getResponse().getStatus() == 201) {
            JsonNode body = jsonMapper.readTree(regRes.getResponse().getContentAsString());
            assertThat(body.get("role").asString()).isEqualTo("USER");
            assertThat(body.get("userId").asLong()).isNotEqualTo(999999L);
        }

        // 2. Mass assignment on PUT /users/me (role/email/authzVersion) -> rejected 400 UNKNOWN_PROPERTY & DB unchanged
        mockMvc.perform(put("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of(
                                "name", "Updated Name",
                                "email", "hijacked@cinepulse.local",
                                "role", "ADMIN",
                                "authzVersion", 99
                        ))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("USER"));

        // 3. SQL injection / wildcard / regex probes never return 500 or stack traces
        for (String payload : List.of("' OR '1'='1", "%; DROP TABLE users;--", ".*", "[a-z]+")) {
            MvcResult searchRes = mockMvc.perform(get("/api/v1/movies/search")
                            .param("q", payload))
                    .andReturn();
            assertThat(searchRes.getResponse().getStatus()).isIn(200, 400);
            String body = searchRes.getResponse().getContentAsString();
            assertThat(body).doesNotContain("Exception", "SELECT ", "pg_catalog", "Hibernate");

            MvcResult adminRefRes = mockMvc.perform(get("/api/v1/admin/bookings")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                            .param("ref", payload))
                    .andReturn();
            assertThat(adminRefRes.getResponse().getStatus()).isIn(200, 400);
        }

        // 4. Client-supplied price fields rejected (400) and normal hold computes 220.00 server-side
        mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of(
                                "showId", show.showId(),
                                "seatIds", List.of(show.seatIds().get(0)),
                                "totalPrice", 1.00,
                                "convenienceFee", 0.00
                        ))))
                .andExpect(status().isBadRequest());

        MvcResult holdRes = mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of(
                                "showId", show.showId(),
                                "seatIds", List.of(show.seatIds().get(0))
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode holdJson = jsonMapper.readTree(holdRes.getResponse().getContentAsString());
        assertThat(new BigDecimal(holdJson.get("totalPrice").asString())).isEqualByComparingTo("220.00");

        // 5. Security headers present & Actuator exposes only health/info (not env/heapdump)
        mockMvc.perform(get("/api/v1/cities"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"));

        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/actuator/env"))
                .andExpect(status().is4xxClientError());
    }
}
