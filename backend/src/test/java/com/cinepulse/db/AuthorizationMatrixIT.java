package com.cinepulse.db;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Exhaustive table-driven authorization matrix asserting access control across EVERY
 * registered Spring {@code @RequestMapping} in {@code com.cinepulse..}. Unknown mappings
 * fail the test immediately.
 */
@SpringBootTest
@AutoConfigureMockMvc
class AuthorizationMatrixIT extends AbstractSpringFoundationIT {

    enum AccessLevel {
        PUBLIC,
        AUTHENTICATED,
        ADMIN
    }

    private record RouteSpec(HttpMethod method, String pattern, AccessLevel access) {
        String key() {
            return method.name() + " " + pattern;
        }
    }

    private static final Map<String, RouteSpec> EXPECTED_ROUTES = buildExpectedMatrix();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    private String userToken;
    private String adminToken;

    @BeforeEach
    void setupCallers() throws Exception {
        stringRedisTemplate.delete("ratelimit:login:127.0.0.1");
        stringRedisTemplate.delete("ratelimit:forgot:127.0.0.1");
        String tag = UUID.randomUUID().toString().substring(0, 8);
        String userEmail = "matrix_u_" + tag + "@cinepulse.local";
        String adminEmail = "matrix_a_" + tag + "@cinepulse.local";

        registerCustomer(userEmail);
        long adminId = registerCustomer(adminEmail);
        Long adminRoleId = SUPERUSER_JDBC.queryForObject("SELECT id FROM public.roles WHERE name = 'ADMIN'", Long.class);
        SUPERUSER_JDBC.update("UPDATE public.users SET role_id = ?, authz_version = authz_version + 1 WHERE id = ?", adminRoleId, adminId);

        userToken = loginMobileAccessToken(userEmail);
        adminToken = loginMobileAccessToken(adminEmail);
    }

    @Test
    void everyRegisteredEndpointMatchesExpectedAccessMatrixForAnonymousUserAndAdmin() throws Exception {
        Set<String> actualKeys = new TreeSet<>();
        handlerMapping.getHandlerMethods().forEach((info, method) -> {
            if (!method.getBeanType().getPackageName().startsWith("com.cinepulse")) {
                return;
            }
            Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
            for (String pattern : info.getPatternValues()) {
                assertThat(methods)
                        .as("Endpoint %s must declare explicit HTTP method(s)", pattern)
                        .isNotEmpty();
                for (RequestMethod rm : methods) {
                    actualKeys.add(rm.name() + " " + pattern);
                }
            }
        });

        // Unknown or missing mappings fail the test immediately
        assertThat(actualKeys).containsExactlyInAnyOrderElementsOf(EXPECTED_ROUTES.keySet());

        // Integration check: webhook path is the ONLY unauthenticated write path besides auth endpoints
        for (RouteSpec spec : EXPECTED_ROUTES.values()) {
            if (spec.access() == AccessLevel.PUBLIC && spec.method() != HttpMethod.GET) {
                boolean isAuthWrite = spec.pattern().startsWith("/api/v1/users/")
                        || spec.pattern().startsWith("/api/v1/mobile/auth/");
                boolean isWebhookWrite = spec.pattern().equals("/api/v1/webhooks/whatsapp");
                assertThat(isAuthWrite || isWebhookWrite)
                        .as("Unexpected public non-GET endpoint: %s", spec.key())
                        .isTrue();
            }
        }

        for (RouteSpec spec : EXPECTED_ROUTES.values()) {
            String concretePath = instantiatePathParams(spec.pattern());

            int anonStatus = performCall(spec.method(), concretePath, null);
            int userStatus = performCall(spec.method(), concretePath, userToken);
            int adminStatus = performCall(spec.method(), concretePath, adminToken);

            switch (spec.access()) {
                case PUBLIC -> {
                    assertThat(anonStatus)
                            .as("PUBLIC anonymous %s status", spec.key())
                            .isNotEqualTo(401);
                    if (!spec.pattern().contains("/users/refresh") && !spec.pattern().contains("/users/logout")) {
                        assertThat(anonStatus).isNotEqualTo(403);
                    }
                    assertThat(userStatus).as("PUBLIC user %s", spec.key()).isNotEqualTo(401);
                    assertThat(adminStatus).as("PUBLIC admin %s", spec.key()).isNotEqualTo(401);
                }
                case AUTHENTICATED -> {
                    assertThat(anonStatus).as("AUTH anonymous %s", spec.key()).isEqualTo(401);
                    assertThat(userStatus)
                            .as("AUTH user %s", spec.key())
                            .isNotIn(401, 403);
                    assertThat(adminStatus)
                            .as("AUTH admin %s", spec.key())
                            .isNotIn(401, 403);
                }
                case ADMIN -> {
                    assertThat(anonStatus).as("ADMIN anonymous %s", spec.key()).isEqualTo(401);
                    assertThat(userStatus).as("ADMIN user %s", spec.key()).isEqualTo(403);
                    assertThat(adminStatus)
                            .as("ADMIN admin %s", spec.key())
                            .isNotIn(401, 403);
                    if (spec.method() == HttpMethod.GET && !spec.pattern().contains("{id}")) {
                        assertThat(adminStatus).as("ADMIN list %s returns 200", spec.key()).isEqualTo(200);
                    }
                }
            }
        }
    }

    private int performCall(HttpMethod method, String path, String bearerToken) throws Exception {
        MockHttpServletRequestBuilder builder = MockMvcRequestBuilders.request(method, path);
        if (bearerToken != null) {
            builder.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearerToken);
        }
        if (path.contains("/users/refresh") || path.contains("/users/logout")) {
            builder.header(HttpHeaders.ORIGIN, "http://localhost:5173");
        }
        if (method == HttpMethod.POST || method == HttpMethod.PUT || method == HttpMethod.PATCH) {
            builder.contentType(MediaType.APPLICATION_JSON).content("{}");
        }
        return mockMvc.perform(builder).andReturn().getResponse().getStatus();
    }

    private static String instantiatePathParams(String pattern) {
        return pattern
                .replace("{id}", "9999999")
                .replace("{reviewId}", "9999999")
                .replace("{cityId}", "9999999")
                .replace("{movieId}", "9999999")
                .replace("{theaterId}", "9999999")
                .replace("{showId}", "9999999")
                .replace("{category}", "now_playing")
                .replace("{tmdbId}", "9999999")
                .replace("{key}", "seat_lock_minutes");
    }

    private long registerCustomer(String email) {
        String hash = new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, 12).encode("Password123");
        return APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, NULL)",
                Long.class,
                "Matrix User",
                email,
                hash
        );
    }

    private String loginMobileAccessToken(String email) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/mobile/auth/login")
                        .with(req -> { req.setRemoteAddr("10.0.9." + (Math.abs(email.hashCode()) % 200 + 1)); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return jsonMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private static Map<String, RouteSpec> buildExpectedMatrix() {
        Map<String, RouteSpec> map = new HashMap<>();
        RouteSpec[] specs = {
                // Public Auth
                new RouteSpec(HttpMethod.POST, "/api/v1/users/register", AccessLevel.PUBLIC),
                new RouteSpec(HttpMethod.POST, "/api/v1/users/login", AccessLevel.PUBLIC),
                new RouteSpec(HttpMethod.POST, "/api/v1/users/refresh", AccessLevel.PUBLIC),
                new RouteSpec(HttpMethod.POST, "/api/v1/users/logout", AccessLevel.PUBLIC),
                new RouteSpec(HttpMethod.POST, "/api/v1/users/forgot-password", AccessLevel.PUBLIC),
                new RouteSpec(HttpMethod.POST, "/api/v1/users/reset-password", AccessLevel.PUBLIC),
                new RouteSpec(HttpMethod.POST, "/api/v1/mobile/auth/login", AccessLevel.PUBLIC),
                new RouteSpec(HttpMethod.POST, "/api/v1/mobile/auth/refresh", AccessLevel.PUBLIC),
                new RouteSpec(HttpMethod.POST, "/api/v1/mobile/auth/logout", AccessLevel.PUBLIC),

                // Authenticated Profile
                new RouteSpec(HttpMethod.GET, "/api/v1/users/me", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.PUT, "/api/v1/users/me", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.PUT, "/api/v1/users/me/password", AccessLevel.AUTHENTICATED),

                // Admin Users
                new RouteSpec(HttpMethod.GET, "/api/v1/admin/users", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.PATCH, "/api/v1/admin/users/{id}/status", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.PATCH, "/api/v1/admin/users/{id}/role", AccessLevel.ADMIN),

                // Public Catalog Discovery (Prompt #8)
                new RouteSpec(HttpMethod.GET, "/api/v1/config/booking-window", AccessLevel.PUBLIC),
                new RouteSpec(HttpMethod.GET, "/api/v1/cities", AccessLevel.PUBLIC),
                new RouteSpec(HttpMethod.GET, "/api/v1/genres", AccessLevel.PUBLIC),
                new RouteSpec(HttpMethod.GET, "/api/v1/languages", AccessLevel.PUBLIC),
                new RouteSpec(HttpMethod.GET, "/api/v1/formats", AccessLevel.PUBLIC),
                new RouteSpec(HttpMethod.GET, "/api/v1/movies/filter", AccessLevel.PUBLIC),
                new RouteSpec(HttpMethod.GET, "/api/v1/movies/{id}", AccessLevel.PUBLIC),
                new RouteSpec(HttpMethod.GET, "/api/v1/theaters/city/{cityId}", AccessLevel.PUBLIC),

                // Admin Catalog CRUD (Prompt #8)
                new RouteSpec(HttpMethod.GET, "/api/v1/admin/cities", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.GET, "/api/v1/admin/cities/{id}", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.POST, "/api/v1/admin/cities", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.PUT, "/api/v1/admin/cities/{id}", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.DELETE, "/api/v1/admin/cities/{id}", AccessLevel.ADMIN),

                new RouteSpec(HttpMethod.GET, "/api/v1/admin/genres", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.GET, "/api/v1/admin/genres/{id}", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.POST, "/api/v1/admin/genres", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.PUT, "/api/v1/admin/genres/{id}", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.DELETE, "/api/v1/admin/genres/{id}", AccessLevel.ADMIN),

                new RouteSpec(HttpMethod.GET, "/api/v1/admin/languages", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.GET, "/api/v1/admin/languages/{id}", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.POST, "/api/v1/admin/languages", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.PUT, "/api/v1/admin/languages/{id}", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.DELETE, "/api/v1/admin/languages/{id}", AccessLevel.ADMIN),

                new RouteSpec(HttpMethod.GET, "/api/v1/admin/formats", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.GET, "/api/v1/admin/formats/{id}", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.POST, "/api/v1/admin/formats", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.PUT, "/api/v1/admin/formats/{id}", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.DELETE, "/api/v1/admin/formats/{id}", AccessLevel.ADMIN),

                new RouteSpec(HttpMethod.GET, "/api/v1/admin/movies", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.GET, "/api/v1/admin/movies/{id}", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.POST, "/api/v1/admin/movies", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.PUT, "/api/v1/admin/movies/{id}", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.DELETE, "/api/v1/admin/movies/{id}", AccessLevel.ADMIN),

                new RouteSpec(HttpMethod.GET, "/api/v1/admin/theaters", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.GET, "/api/v1/admin/theaters/{id}", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.POST, "/api/v1/admin/theaters", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.PUT, "/api/v1/admin/theaters/{id}", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.DELETE, "/api/v1/admin/theaters/{id}", AccessLevel.ADMIN),

                new RouteSpec(HttpMethod.GET, "/api/v1/admin/screens", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.GET, "/api/v1/admin/screens/{id}", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.POST, "/api/v1/admin/screens", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.PUT, "/api/v1/admin/screens/{id}", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.DELETE, "/api/v1/admin/screens/{id}", AccessLevel.ADMIN),

                new RouteSpec(HttpMethod.GET, "/api/v1/admin/seat-categories", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.POST, "/api/v1/admin/seat-categories", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.PUT, "/api/v1/admin/seat-categories/{id}", AccessLevel.ADMIN),

                new RouteSpec(HttpMethod.GET, "/api/v1/admin/screens/{id}/seats", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.POST, "/api/v1/admin/screens/{id}/seats/bulk", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.PATCH, "/api/v1/admin/seats/{id}", AccessLevel.ADMIN),

                // Shows & Seat Layout (Prompt #9)
                new RouteSpec(HttpMethod.GET, "/api/v1/shows/movie/{movieId}/grouped", AccessLevel.PUBLIC),
                new RouteSpec(HttpMethod.GET, "/api/v1/shows/theater/{theaterId}/grouped", AccessLevel.PUBLIC),
                new RouteSpec(HttpMethod.GET, "/api/v1/shows/{showId}/seat-layout", AccessLevel.PUBLIC),
                new RouteSpec(HttpMethod.GET, "/api/v1/admin/shows", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.GET, "/api/v1/admin/shows/{id}", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.POST, "/api/v1/admin/shows", AccessLevel.ADMIN),

                // Bookings & Seat Holds (Prompt #10)
                new RouteSpec(HttpMethod.POST, "/api/v1/bookings/hold", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.PUT, "/api/v1/bookings/{id}/cancel-hold", AccessLevel.AUTHENTICATED),

                // Coupons, Offers & Simulated Payments (Prompt #11)
                new RouteSpec(HttpMethod.GET, "/api/v1/offers", AccessLevel.PUBLIC),
                new RouteSpec(HttpMethod.POST, "/api/v1/coupons/validate", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.GET, "/api/v1/admin/coupons", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.GET, "/api/v1/admin/coupons/{id}", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.POST, "/api/v1/admin/coupons", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.PUT, "/api/v1/admin/coupons/{id}", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.DELETE, "/api/v1/admin/coupons/{id}", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.POST, "/api/v1/payments/simulate", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.GET, "/api/v1/payments/{id}", AccessLevel.AUTHENTICATED),

                // Post-Payment Bookings, Cancellation, Tickets, Refunds & Show Cancel (Prompt #12)
                new RouteSpec(HttpMethod.GET, "/api/v1/bookings/user/me", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.GET, "/api/v1/bookings/{id}", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.GET, "/api/v1/bookings/{id}/ticket", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.PUT, "/api/v1/bookings/{id}/cancel", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.GET, "/api/v1/admin/bookings", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.PUT, "/api/v1/admin/bookings/{id}/cancel", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.GET, "/api/v1/admin/refunds", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.POST, "/api/v1/admin/refunds/{id}/retry", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.POST, "/api/v1/admin/tickets/validate", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.POST, "/api/v1/admin/tickets/manual-verify", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.PUT, "/api/v1/admin/shows/{id}/cancel", AccessLevel.ADMIN),

                // Customer Notifications (Prompt #13 + #27 Push Tokens)
                new RouteSpec(HttpMethod.GET, "/api/v1/notifications/me", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.PATCH, "/api/v1/notifications/{id}/read", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.GET, "/api/v1/notifications/push-tokens", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.POST, "/api/v1/notifications/push-tokens", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.DELETE, "/api/v1/notifications/push-tokens", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.POST, "/api/v1/notifications/push-tokens/test", AccessLevel.AUTHENTICATED),

                // Food & Interval Delivery (Add-On)
                new RouteSpec(HttpMethod.GET, "/api/v1/food/menu", AccessLevel.PUBLIC),
                new RouteSpec(HttpMethod.GET, "/api/v1/bookings/{id}/food", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.PUT, "/api/v1/bookings/{id}/food", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.POST, "/api/v1/bookings/{id}/food/cancel", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.GET, "/api/v1/admin/food/menu", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.POST, "/api/v1/admin/food/items", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.PUT, "/api/v1/admin/food/items/{id}", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.GET, "/api/v1/admin/food/orders", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.PATCH, "/api/v1/admin/food/orders/{id}/status", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.POST, "/api/v1/admin/food/orders/simulate-step", AccessLevel.ADMIN),

                // Public Webhooks & Admin Notifications (Prompt #14)
                new RouteSpec(HttpMethod.GET, "/api/v1/webhooks/whatsapp", AccessLevel.PUBLIC),
                new RouteSpec(HttpMethod.POST, "/api/v1/webhooks/whatsapp", AccessLevel.PUBLIC),
                new RouteSpec(HttpMethod.GET, "/api/v1/admin/notifications", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.POST, "/api/v1/admin/notifications/{id}/retry", AccessLevel.ADMIN),

                // Reviews, Admin Dashboard, Payments Monitor, Audit Logs & Reports (Prompt #15)
                new RouteSpec(HttpMethod.GET, "/api/v1/movies/{id}/reviews", AccessLevel.PUBLIC),
                new RouteSpec(HttpMethod.POST, "/api/v1/movies/{id}/reviews", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.PUT, "/api/v1/movies/{id}/reviews/{reviewId}", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.DELETE, "/api/v1/movies/{id}/reviews/{reviewId}", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.GET, "/api/v1/admin/reviews", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.DELETE, "/api/v1/admin/reviews/{id}", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.GET, "/api/v1/admin/dashboard/stats", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.GET, "/api/v1/admin/payments", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.GET, "/api/v1/admin/audit-logs", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.GET, "/api/v1/admin/reports/shows-revenue", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.GET, "/api/v1/admin/reports/occupancy", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.GET, "/api/v1/admin/reports/export", AccessLevel.ADMIN),

                // Upgrade Program (Prompt #27 D3/D4)
                new RouteSpec(HttpMethod.GET, "/api/v1/tmdb/status", AccessLevel.PUBLIC),
                new RouteSpec(HttpMethod.GET, "/api/v1/tmdb/movies/{category}", AccessLevel.PUBLIC),
                new RouteSpec(HttpMethod.GET, "/api/v1/tmdb/search", AccessLevel.PUBLIC),
                new RouteSpec(HttpMethod.GET, "/api/v1/tmdb/movie/{tmdbId}", AccessLevel.PUBLIC),
                new RouteSpec(HttpMethod.POST, "/api/v1/admin/tmdb/sync", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.POST, "/api/v1/admin/catalog/import", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.POST, "/api/v1/admin/shows/auto-schedule", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.GET, "/api/v1/users/me/preferences", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.PUT, "/api/v1/users/me/preferences", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.GET, "/api/v1/users/me/watchlist", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.POST, "/api/v1/users/me/watchlist/{movieId}", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.DELETE, "/api/v1/users/me/watchlist/{movieId}", AccessLevel.AUTHENTICATED),

                // UI Transformation Features (V7: Reminders, Support, Events, Loyalty, System Settings)
                new RouteSpec(HttpMethod.GET, "/api/v1/reminders", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.POST, "/api/v1/reminders/{movieId}", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.DELETE, "/api/v1/reminders/{movieId}", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.GET, "/api/v1/support/tickets", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.POST, "/api/v1/support/tickets", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.GET, "/api/v1/events", AccessLevel.PUBLIC),
                new RouteSpec(HttpMethod.GET, "/api/v1/events/{id}", AccessLevel.PUBLIC),
                new RouteSpec(HttpMethod.POST, "/api/v1/events/{id}/book", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.GET, "/api/v1/events/bookings/me", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.GET, "/api/v1/loyalty/me", AccessLevel.AUTHENTICATED),
                new RouteSpec(HttpMethod.GET, "/api/v1/admin/support/tickets", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.PATCH, "/api/v1/admin/support/tickets/{id}", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.GET, "/api/v1/admin/events", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.POST, "/api/v1/admin/events", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.PUT, "/api/v1/admin/events/{id}", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.DELETE, "/api/v1/admin/events/{id}", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.GET, "/api/v1/admin/settings", AccessLevel.ADMIN),
                new RouteSpec(HttpMethod.PUT, "/api/v1/admin/settings/{key}", AccessLevel.ADMIN)
        };
        for (RouteSpec s : specs) {
            map.put(s.key(), s);
        }
        return Map.copyOf(map);
    }
}
