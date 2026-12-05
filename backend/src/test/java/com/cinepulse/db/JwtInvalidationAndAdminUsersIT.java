package com.cinepulse.db;

import com.cinepulse.auth.AuthController;
import com.cinepulse.auth.AuthzCacheService;
import com.cinepulse.auth.JwtService;
import com.cinepulse.common.AuthSettings;
import com.cinepulse.common.ConflictException;
import com.cinepulse.common.RedisGuard;
import com.cinepulse.common.RedisKeys;
import com.cinepulse.user.AdminRoleService;
import com.cinepulse.user.UserDtos;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import jakarta.persistence.Entity;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class JwtInvalidationAndAdminUsersIT extends AbstractSpringFoundationIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private AuthSettings authSettings;

    @Autowired
    private RedisGuard redisGuard;

    @Autowired
    private AdminRoleService adminRoleService;

    @Autowired
    private Map<String, SecurityFilterChain> securityFilterChains;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    @BeforeEach
    void clearDefaultIpRateLimit() {
        stringRedisTemplate.delete("ratelimit:login:127.0.0.1");
        stringRedisTemplate.delete("ratelimit:forgot:127.0.0.1");
    }

    @Test
    void roleDemotionAndDeactivationInvalidateAccessTokensImmediately() throws Exception {
        long admin1Id = createAdminUser("admin1_" + UUID.randomUUID() + "@cinepulse.local");
        long admin2Id = createAdminUser("admin2_" + UUID.randomUUID() + "@cinepulse.local");
        long customerId = registerCustomer("cust_" + UUID.randomUUID() + "@cinepulse.local");

        String admin1Email = emailOf(admin1Id);
        String admin2Email = emailOf(admin2Id);
        String customerEmail = emailOf(customerId);

        String admin1Jwt = loginMobileAccessToken(admin1Email, "Password123");
        MvcResult admin2WebLogin = loginWeb(admin2Email, "Password123");
        String admin2Jwt = jsonMapper.readTree(admin2WebLogin.getResponse().getContentAsString()).get("accessToken").asText();
        Cookie admin2Refresh = admin2WebLogin.getResponse().getCookie(AuthController.REFRESH_COOKIE_NAME);
        Cookie admin2Xsrf = admin2WebLogin.getResponse().getCookie(AuthController.XSRF_COOKIE_NAME);

        // #87: Active ADMIN #2 can access GET /api/v1/admin/users and filters (role, isActive, size > 50 -> 400)
        // First warm authz cache via GET /api/v1/users/me -> key auth:authz:{admin2Id} must be populated
        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin2Jwt))
                .andExpect(status().isOk());
        assertThat(stringRedisTemplate.opsForValue().get(RedisKeys.authz(admin2Id))).isNotNull();

        mockMvc.perform(get("/api/v1/admin/users")
                        .param("search", "admin2_")
                        .param("role", "ADMIN")
                        .param("isActive", "true")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin2Jwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].email").value(admin2Email))
                .andExpect(content().string(not(containsString("$2"))));

        mockMvc.perform(get("/api/v1/admin/users?size=51")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin2Jwt))
                .andExpect(status().isBadRequest());

        // #88: Admin #1 demotes Admin #2 -> authz_version increments, authz cache evicted, refresh tokens cleared, full response shape + audit row
        mockMvc.perform(patch("/api/v1/admin/users/" + admin2Id + "/role")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin1Jwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleName\":\"USER\",\"reason\":\"Quarterly audit demotion\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(admin2Id))
                .andExpect(jsonPath("$.email").value(admin2Email))
                .andExpect(jsonPath("$.previousRole").value("ADMIN"))
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.authzVersion").value(3))
                .andExpect(jsonPath("$.updatedAt").isNotEmpty());

        Integer roleAuditCount = SUPERUSER_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.audit_logs WHERE actor_user_id = ? AND action = 'ADMIN_USER_ROLE_CHANGE' AND entity_id = ?",
                Integer.class,
                admin1Id,
                admin2Id
        );
        assertThat(roleAuditCount).isGreaterThanOrEqualTo(1);

        assertThat(stringRedisTemplate.opsForValue().get(RedisKeys.authz(admin2Id))).isNull();
        assertThat(stringRedisTemplate.opsForSet().members(RedisKeys.userTokens(admin2Id))).isEmpty();

        // #89: Previously issued ADMIN #2 JWT is rejected immediately (<15m) with 401
        mockMvc.perform(get("/api/v1/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin2Jwt))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/users/refresh")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(AuthController.XSRF_HEADER_NAME, admin2Xsrf.getValue())
                        .cookie(admin2Refresh, admin2Xsrf))
                .andExpect(status().isUnauthorized());

        // #90: Re-authenticated demoted user has USER access on /me and 403 on /admin/**
        String freshUserJwt = loginMobileAccessToken(admin2Email, "Password123");
        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + freshUserJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("USER"));

        mockMvc.perform(get("/api/v1/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + freshUserJwt))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        // #91-#92: Status deactivation invalidates existing JWT, writes audit_logs, & blocks reactivation replay of old JWT
        MvcResult custLogin = loginWeb(customerEmail, "Password123");
        String custOldJwt = jsonMapper.readTree(custLogin.getResponse().getContentAsString()).get("accessToken").asText();
        Cookie custRefresh = custLogin.getResponse().getCookie(AuthController.REFRESH_COOKIE_NAME);
        Cookie custXsrf = custLogin.getResponse().getCookie(AuthController.XSRF_COOKIE_NAME);

        // Warm authz cache for customer before deactivation
        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + custOldJwt))
                .andExpect(status().isOk());
        assertThat(stringRedisTemplate.opsForValue().get(RedisKeys.authz(customerId))).isNotNull();

        mockMvc.perform(patch("/api/v1/admin/users/" + customerId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin1Jwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isActive\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isActive").value(false));

        assertThat(stringRedisTemplate.opsForValue().get(RedisKeys.authz(customerId))).isNull();
        Integer statusAuditCount = SUPERUSER_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.audit_logs WHERE actor_user_id = ? AND action = 'ADMIN_USER_STATUS_CHANGE' AND entity_id = ?",
                Integer.class,
                admin1Id,
                customerId
        );
        assertThat(statusAuditCount).isEqualTo(1);

        // Admin list filter by role=USER and isActive=false includes deactivated customer
        mockMvc.perform(get("/api/v1/admin/users")
                        .param("role", "USER")
                        .param("isActive", "false")
                        .param("search", customerEmail)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin1Jwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].email").value(customerEmail))
                .andExpect(jsonPath("$.content[0].isActive").value(false));

        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + custOldJwt))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/users/refresh")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(AuthController.XSRF_HEADER_NAME, custXsrf.getValue())
                        .cookie(custRefresh, custXsrf))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(patch("/api/v1/admin/users/" + customerId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin1Jwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isActive\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isActive").value(true));

        // Pre-deactivation JWT remains invalid after reactivation; fresh login works
        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + custOldJwt))
                .andExpect(status().isUnauthorized());

        String custFreshJwt = loginMobileAccessToken(customerEmail, "Password123");
        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + custFreshJwt))
                .andExpect(status().isOk());

        // Regression test: logout?allSessions=true with pre-warmed authz cache evicts post-commit and rejects old JWT
        MvcResult logoutTargetLogin = loginWeb(customerEmail, "Password123");
        String logoutTargetJwt = jsonMapper.readTree(logoutTargetLogin.getResponse().getContentAsString()).get("accessToken").asText();
        Cookie logoutRefresh = logoutTargetLogin.getResponse().getCookie(AuthController.REFRESH_COOKIE_NAME);
        Cookie logoutXsrf = logoutTargetLogin.getResponse().getCookie(AuthController.XSRF_COOKIE_NAME);
        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + logoutTargetJwt))
                .andExpect(status().isOk());
        assertThat(stringRedisTemplate.opsForValue().get(RedisKeys.authz(customerId))).isNotNull();

        mockMvc.perform(post("/api/v1/users/logout")
                        .param("allSessions", "true")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(AuthController.XSRF_HEADER_NAME, logoutXsrf.getValue())
                        .cookie(logoutRefresh, logoutXsrf))
                .andExpect(status().isNoContent());

        assertThat(stringRedisTemplate.opsForValue().get(RedisKeys.authz(customerId))).isNull();
        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + logoutTargetJwt))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void adminGuardsEnforceSelfProtectionActorSpoofRejectionRoleManagerIsolationAndLastAdminConflict() throws Exception {
        long adminId = createAdminUser("roleadm_" + UUID.randomUUID() + "@cinepulse.local");
        long targetId = registerCustomer("roletgt_" + UUID.randomUUID() + "@cinepulse.local");
        String adminEmail = emailOf(adminId);
        String adminJwt = loginMobileAccessToken(adminEmail, "Password123");

        // Confirm ordinary cinepulse_app cannot call fn_admin_change_user_role directly, while endpoint works via role_manager
        SqlAssertions.assertThrowsSqlState("42501", () ->
                APP_JDBC.queryForObject(
                        "SELECT fn_admin_change_user_role(?, ?, 'ADMIN', 'bypass') FROM (VALUES (1)) t",
                        Object.class,
                        adminId,
                        targetId
                )
        );

        // Self status & self role change rejected 400
        mockMvc.perform(patch("/api/v1/admin/users/" + adminId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isActive\":false}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SELF_STATUS_CHANGE_DENIED"));

        mockMvc.perform(patch("/api/v1/admin/users/" + adminId + "/role")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleName\":\"USER\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SELF_ROLE_CHANGE_DENIED"));

        // Spoofed actorAdminId rejected with 400 UNKNOWN_PROPERTY
        mockMvc.perform(patch("/api/v1/admin/users/" + targetId + "/role")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleName\":\"ADMIN\",\"actorAdminId\":999}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("UNKNOWN_PROPERTY"));

        // Unknown role -> 400; missing user on /role & /status -> 404
        mockMvc.perform(patch("/api/v1/admin/users/" + targetId + "/role")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleName\":\"SUPERUSER\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ROLE"));

        mockMvc.perform(patch("/api/v1/admin/users/9999999/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isActive\":false}"))
                .andExpect(status().isNotFound());

        mockMvc.perform(patch("/api/v1/admin/users/9999999/role")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleName\":\"ADMIN\"}"))
                .andExpect(status().isNotFound());

        // API-level #105 reciprocal concurrent admin demotion race -> 1 succeeds (200), 1 gets 409 ADMIN_ROLE_CONFLICT, 1 active admin remains
        long raceAdmin1 = createAdminUser("racea_" + UUID.randomUUID() + "@cinepulse.local");
        long raceAdmin2 = createAdminUser("raceb_" + UUID.randomUUID() + "@cinepulse.local");
        String raceJwt1 = loginMobileAccessToken(emailOf(raceAdmin1), "Password123");
        String raceJwt2 = loginMobileAccessToken(emailOf(raceAdmin2), "Password123");

        java.util.concurrent.CyclicBarrier barrier105 = new java.util.concurrent.CyclicBarrier(2);
        try (java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var f1 = pool.submit(() -> {
                barrier105.await(10, java.util.concurrent.TimeUnit.SECONDS);
                return mockMvc.perform(patch("/api/v1/admin/users/" + raceAdmin2 + "/role")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + raceJwt1)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"roleName\":\"USER\"}"))
                        .andReturn().getResponse().getStatus();
            });
            var f2 = pool.submit(() -> {
                barrier105.await(10, java.util.concurrent.TimeUnit.SECONDS);
                return mockMvc.perform(patch("/api/v1/admin/users/" + raceAdmin1 + "/role")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + raceJwt2)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"roleName\":\"USER\"}"))
                        .andReturn().getResponse().getStatus();
            });
            int s1 = f1.get(15, java.util.concurrent.TimeUnit.SECONDS);
            int s2 = f2.get(15, java.util.concurrent.TimeUnit.SECONDS);
            int winnerStatus = Math.min(s1, s2);
            int loserStatus = Math.max(s1, s2);
            assertThat(winnerStatus).isEqualTo(200);
            // At full HTTP layer, losing caller receives 409 (if both cleared JwtAuthenticationFilter before commit)
            // or 401 (if winning commit incremented loser's authz_version & evicted cache before loser cleared filter).
            assertThat(loserStatus).isIn(401, 409);
        }
        java.util.List<String> httpRaceRoles = SUPERUSER_JDBC.queryForList(
                "SELECT r.name FROM public.users u JOIN public.roles r ON r.id = u.role_id WHERE u.id IN (?, ?) AND u.is_active = TRUE ORDER BY r.name ASC",
                String.class, raceAdmin1, raceAdmin2
        );
        assertThat(httpRaceRoles).containsExactly("ADMIN", "USER");

        // Service-level #105 reciprocal concurrent admin demotion race (both callers already authenticated):
        // deterministically guarantees exactly 1 succeeds and 1 receives 409 ADMIN_ROLE_CONFLICT with zero deadlocks.
        long svcAdmin1 = createAdminUser("svca_" + UUID.randomUUID() + "@cinepulse.local");
        long svcAdmin2 = createAdminUser("svcb_" + UUID.randomUUID() + "@cinepulse.local");
        java.util.concurrent.CyclicBarrier svcBarrier = new java.util.concurrent.CyclicBarrier(2);
        try (java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var sf1 = pool.submit(() -> {
                svcBarrier.await(10, java.util.concurrent.TimeUnit.SECONDS);
                try {
                    adminRoleService.changeUserRole(svcAdmin1, svcAdmin2, new UserDtos.ChangeUserRoleRequest("USER", "Race 1"));
                    return "OK";
                } catch (ConflictException ex) {
                    return ex.getCode();
                }
            });
            var sf2 = pool.submit(() -> {
                svcBarrier.await(10, java.util.concurrent.TimeUnit.SECONDS);
                try {
                    adminRoleService.changeUserRole(svcAdmin2, svcAdmin1, new UserDtos.ChangeUserRoleRequest("USER", "Race 2"));
                    return "OK";
                } catch (ConflictException ex) {
                    return ex.getCode();
                }
            });
            String r1 = sf1.get(15, java.util.concurrent.TimeUnit.SECONDS);
            String r2 = sf2.get(15, java.util.concurrent.TimeUnit.SECONDS);
            assertThat(java.util.List.of(r1, r2)).containsExactlyInAnyOrder("OK", "ADMIN_ROLE_CONFLICT");
        }
        java.util.List<String> svcRaceRoles = SUPERUSER_JDBC.queryForList(
                "SELECT r.name FROM public.users u JOIN public.roles r ON r.id = u.role_id WHERE u.id IN (?, ?) ORDER BY r.name ASC",
                String.class, svcAdmin1, svcAdmin2
        );
        assertThat(svcRaceRoles).containsExactly("ADMIN", "USER");

        // Concurrent demotion / non-active admin race (#104) surfaces cleanly as 409 Conflict
        long demoterId = createAdminUser("demoter_" + UUID.randomUUID() + "@cinepulse.local");
        long demotableActorId = createAdminUser("demotable_" + UUID.randomUUID() + "@cinepulse.local");
        String actorEmail = emailOf(demotableActorId);
        String actorJwt = loginMobileAccessToken(actorEmail, "Password123");
        // Cache active ADMIN state in Redis briefly, then demote directly via DB without cache clear?
        // Actually: demote demotableActorId in DB without touching Redis or call role_manager while actor tries role change:
        ROLE_MANAGER_JDBC.queryForList(
                "SELECT * FROM public.fn_admin_change_user_role(?, ?, 'USER', 'Race demotion')",
                demoterId,
                demotableActorId
        );
        // Simulate in-flight thread whose cached JWT check passed right before commit -> fn_admin_change_user_role throws active ADMIN check
        // Test directly with AdminRoleService / fresh Redis state matching pre-demotion or direct service call:
        String staleCacheValue = "2:true:ADMIN";
        stringRedisTemplate.opsForValue().set(RedisKeys.authz(demotableActorId), staleCacheValue);
        mockMvc.perform(patch("/api/v1/admin/users/" + targetId + "/role")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + actorJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleName\":\"ADMIN\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ADMIN_ROLE_CONFLICT"));
        stringRedisTemplate.delete(RedisKeys.authz(demotableActorId));
    }

    @Test
    @SuppressWarnings("unchecked")
    void authzCacheFallsBackToDatabaseWhenRedisIsDown() {
        long userId = registerCustomer("fallback_" + UUID.randomUUID() + "@cinepulse.local");

        StringRedisTemplate failingRedis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(failingRedis.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(anyString())).thenThrow(new RedisConnectionFailureException("Redis unreachable"));

        ObjectProvider<StringRedisTemplate> redisProvider = mock(ObjectProvider.class);
        when(redisProvider.getIfAvailable()).thenReturn(failingRedis);

        ObjectProvider<org.springframework.jdbc.core.JdbcTemplate> jdbcProvider = mock(ObjectProvider.class);
        when(jdbcProvider.getIfAvailable()).thenReturn(APP_JDBC);

        AuthzCacheService fallbackService = new AuthzCacheService(redisProvider, jdbcProvider, authSettings, redisGuard);
        try {
            var state = fallbackService.getCurrentAuthzState(userId);
            assertThat(state).isPresent();
            assertThat(state.get().role()).isEqualTo("USER");
            assertThat(state.get().active()).isTrue();
        } finally {
            CircuitBreakerRegistry.ofDefaults();
        }
    }

    @Test
    void securityChainCountHandlerMappingsAndTokenRejectionVerified() throws Exception {
        // Exactly one SecurityFilterChain bean
        assertThat(securityFilterChains).hasSize(1);

        // Enumerate all mapped /api/v1 endpoints and verify expected access levels
        java.util.Set<String> publicAuthEndpoints = java.util.Set.of(
                "/api/v1/users/register",
                "/api/v1/users/login",
                "/api/v1/users/refresh",
                "/api/v1/users/logout",
                "/api/v1/users/forgot-password",
                "/api/v1/users/reset-password",
                "/api/v1/mobile/auth/login",
                "/api/v1/mobile/auth/refresh",
                "/api/v1/mobile/auth/logout"
        );
        java.util.Set<String> observedPaths = new java.util.HashSet<>();
        handlerMapping.getHandlerMethods().forEach((info, method) -> {
            Class<?> returnType = method.getMethod().getReturnType();
            assertThat(returnType.isAnnotationPresent(Entity.class))
                    .as("Controller %s must not return @Entity", method)
                    .isFalse();
            observedPaths.addAll(info.getPatternValues());
        });
        assertThat(observedPaths).containsAll(publicAuthEndpoints);
        assertThat(observedPaths).contains(
                "/api/v1/users/me",
                "/api/v1/users/me/password",
                "/api/v1/admin/users",
                "/api/v1/admin/users/{id}/status",
                "/api/v1/admin/users/{id}/role"
        );
        for (String publicPath : publicAuthEndpoints) {
            // Anonymous POST without body reaches validation (400/401/403-origin/csrf), NEVER 401/403 from Bearer auth denial except origin/csrf
            mockMvc.perform(post(publicPath).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(result -> {
                        int sc = result.getResponse().getStatus();
                        if ("/api/v1/users/refresh".equals(publicPath) || "/api/v1/users/logout".equals(publicPath)) {
                            assertThat(sc).isEqualTo(403); // OriginGuardFilter blocks missing Origin
                        } else {
                            assertThat(sc).isEqualTo(400); // Reached controller @Valid (permitted public path)
                        }
                    });
        }

        // Tampered, wrong-secret, alg=none, and missing-ver Bearer tokens rejected with 401 + RFC 9457 + security headers
        String adminForJwt = emailOf(createAdminUser("jwthdr_" + UUID.randomUUID() + "@cinepulse.local"));
        String goodJwt = loginMobileAccessToken(adminForJwt, "Password123");
        String[] jwtParts = goodJwt.split("\\.");
        String tamperedPayload = java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"sub\":\"1\",\"uid\":1,\"role\":\"ADMIN\",\"ver\":1,\"exp\":9999999999}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String tamperedJwt = jwtParts[0] + "." + tamperedPayload + "." + jwtParts[2];

        com.nimbusds.jwt.JWTClaimsSet noVerClaims = new com.nimbusds.jwt.JWTClaimsSet.Builder()
                .subject("1").claim("uid", 1L).claim("role", "ADMIN")
                .issueTime(new java.util.Date())
                .expirationTime(new java.util.Date(System.currentTimeMillis() + 600_000L))
                .jwtID("no-ver-http")
                .build();
        com.nimbusds.jwt.PlainJWT algNoneJwt = new com.nimbusds.jwt.PlainJWT(new com.nimbusds.jose.PlainHeader(), noVerClaims);
        com.nimbusds.jwt.SignedJWT missingVerSigned = new com.nimbusds.jwt.SignedJWT(
                new com.nimbusds.jose.JWSHeader.Builder(com.nimbusds.jose.JWSAlgorithm.HS256)
                        .type(com.nimbusds.jose.JOSEObjectType.JWT).build(),
                noVerClaims
        );
        missingVerSigned.sign(new com.nimbusds.jose.crypto.MACSigner(
                authSettings.jwtSecret().getBytes(java.nio.charset.StandardCharsets.UTF_8)
        ));
        String wrongSecretJwt = new JwtService(
                new AuthSettings(
                        "completely-different-secret-minimum-32-bytes!",
                        authSettings.refreshTokenPepper(),
                        authSettings.corsAllowedOrigins(),
                        authSettings.mobileAllowedOrigins(),
                        false, 15, 7, 60, 10, 5, 900
                ),
                java.time.Clock.systemUTC()
        ).issueAccessToken(1L, "ADMIN", 1L);

        for (String badBearer : java.util.List.of(
                "invalid.jwt.token",
                tamperedJwt,
                algNoneJwt.serialize(),
                missingVerSigned.serialize(),
                wrongSecretJwt
        )) {
            mockMvc.perform(get("/api/v1/users/me")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + badBearer))
                    .andExpect(status().isUnauthorized())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                    .andExpect(jsonPath("$.requestId").isNotEmpty())
                    .andExpect(content().string(not(containsString("Exception"))));
        }

        // ProblemDetail shape + security headers + zero stack traces across 401/403/404/405/415
        for (MvcResult errRes : java.util.List.of(
                mockMvc.perform(get("/api/v1/users/me")).andExpect(status().isUnauthorized()).andReturn(),
                mockMvc.perform(get("/api/v1/admin/users")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + loginMobileAccessToken(
                                        emailOf(registerCustomer("hdrusr_" + UUID.randomUUID() + "@cinepulse.local")),
                                        "Password123")))
                        .andExpect(status().isForbidden()).andReturn(),
                mockMvc.perform(patch("/api/v1/admin/users/9999999/status")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + goodJwt)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"isActive\":false}"))
                        .andExpect(status().isNotFound()).andReturn(),
                mockMvc.perform(post("/api/v1/users/me")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + goodJwt))
                        .andExpect(status().isMethodNotAllowed()).andReturn(),
                mockMvc.perform(post("/api/v1/users/login")
                                .contentType(MediaType.TEXT_PLAIN)
                                .content("plain text"))
                        .andExpect(status().isUnsupportedMediaType()).andReturn()
        )) {
            var resp = errRes.getResponse();
            assertThat(resp.getContentType()).contains("application/problem+json");
            assertThat(resp.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
            assertThat(resp.getHeader("X-Frame-Options")).isEqualTo("DENY");
            assertThat(resp.getHeader("Referrer-Policy")).isEqualTo("no-referrer");
            assertThat(resp.getHeader("Content-Security-Policy")).contains("default-src 'none'");
            String body = resp.getContentAsString();
            JsonNode errJson = jsonMapper.readTree(body);
            assertThat(errJson.hasNonNull("type")).isTrue();
            assertThat(errJson.hasNonNull("title")).isTrue();
            assertThat(errJson.hasNonNull("status")).isTrue();
            assertThat(errJson.hasNonNull("detail")).isTrue();
            assertThat(errJson.hasNonNull("code")).isTrue();
            assertThat(errJson.hasNonNull("requestId")).isTrue();
            assertThat(errJson.hasNonNull("timestamp")).isTrue();
            assertThat(body).doesNotContain("at com.cinepulse", "Exception");
        }

        String expiredToken = new JwtService(
                new AuthSettings(
                        authSettings.jwtSecret(), authSettings.refreshTokenPepper(),
                        authSettings.corsAllowedOrigins(), authSettings.mobileAllowedOrigins(),
                        false, 0, 7, 60, 10, 5, 900
                ),
                java.time.Clock.fixed(java.time.Instant.now().minusSeconds(60), java.time.ZoneOffset.UTC)
        ).issueAccessToken(1L, "USER", 1L);

        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredToken))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/users/me")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/users")).andExpect(status().isUnauthorized());
    }

    private long registerCustomer(String email) {
        String hash = new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(
                org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder.BCryptVersion.$2A, 12
        ).encode("Password123");
        return APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, NULL)",
                Long.class,
                "Test User",
                email,
                hash
        );
    }

    private long createAdminUser(String email) {
        long uid = registerCustomer(email);
        Long adminRoleId = SUPERUSER_JDBC.queryForObject("SELECT id FROM public.roles WHERE name = 'ADMIN'", Long.class);
        SUPERUSER_JDBC.update(
                "UPDATE public.users SET role_id = ?, authz_version = authz_version + 1 WHERE id = ?",
                adminRoleId,
                uid
        );
        return uid;
    }

    private String emailOf(long userId) {
        return SUPERUSER_JDBC.queryForObject("SELECT email FROM public.users WHERE id = ?", String.class, userId);
    }

    private MvcResult loginWeb(String email, String password) throws Exception {
        return mockMvc.perform(post("/api/v1/users/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
    }

    private String loginMobileAccessToken(String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/mobile/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode json = jsonMapper.readTree(res.getResponse().getContentAsString());
        return json.get("accessToken").asText();
    }
}
