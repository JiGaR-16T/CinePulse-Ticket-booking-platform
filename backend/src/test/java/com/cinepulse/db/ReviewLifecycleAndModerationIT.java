package com.cinepulse.db;

import com.cinepulse.auth.JwtService;
import com.cinepulse.common.RedisKeys;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ReviewLifecycleAndModerationIT extends AbstractSpringFoundationIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    private FixtureBuilder fx;
    private String tag;
    private long userAId;
    private long userBId;
    private long adminId;
    private String userAEmail;
    private String userBEmail;
    private String userAToken;
    private String userBToken;
    private String adminToken;

    @BeforeEach
    void setupActors() throws Exception {
        fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        tag = UUID.randomUUID().toString().replace("-", "").substring(0, 8);

        userAEmail = "rev_ua_" + tag + "@cinepulse.local";
        userBEmail = "rev_ub_" + tag + "@cinepulse.local";
        String adminEmail = "rev_adm_" + tag + "@cinepulse.local";

        userAId = registerUser("Reviewer A " + tag, userAEmail);
        userBId = registerUser("Reviewer B " + tag, userBEmail);
        adminId = registerUser("Reviewer Admin " + tag, adminEmail);

        Long adminRoleId = SUPERUSER_JDBC.queryForObject("SELECT id FROM public.roles WHERE name = 'ADMIN'", Long.class);
        SUPERUSER_JDBC.update(
                "UPDATE public.users SET role_id = ?, authz_version = authz_version + 1 WHERE id = ?",
                adminRoleId, adminId
        );

        userAToken = jwtService.issueAccessToken(userAId, "USER", 1L);
        userBToken = jwtService.issueAccessToken(userBId, "USER", 1L);
        adminToken = jwtService.issueAccessToken(adminId, "ADMIN", 2L);
    }

    @Test
    void customerReviewLifecycleTriggerSyncPrivacyAndAdminModeration() throws Exception {
        Long langId = fx.createLanguage("rv_" + tag);
        Long fmtId = fx.createFormat("rv_" + tag);
        Long activeMovieId = fx.createMovie("rv_act_" + tag, langId, fmtId);
        Long otherMovieId = fx.createMovie("rv_oth_" + tag, langId, fmtId);
        Long inactiveMovieId = SUPERUSER_JDBC.queryForObject(
                "INSERT INTO public.movies (title, duration_minutes, release_date, is_active) VALUES (?, 110, ?, FALSE) RETURNING id",
                Long.class,
                "Inactive-" + tag,
                LocalDate.now()
        );

        // Pre-warm catalog caches to verify post-commit eviction
        String fakeCatalogKey = RedisKeys.moviesByCityPage(999L, 0);
        stringRedisTemplate.opsForValue().set(fakeCatalogKey, "cached-page");

        // 1. User A with zero bookings can POST a review -> 201 Created, trigger sets movies.rating=9.0, votes_count=1
        MvcResult createARes = mockMvc.perform(post("/api/v1/movies/{id}/reviews", activeMovieId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":9,\"comment\":\"Gripping sound design\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.movieId").value(activeMovieId))
                .andExpect(jsonPath("$.reviewerName").value("Reviewer A " + tag))
                .andExpect(jsonPath("$.rating").value(9))
                .andExpect(jsonPath("$.mine").value(true))
                .andReturn();
        long reviewAId = jsonMapper.readTree(createARes.getResponse().getContentAsString()).get("id").asLong();

        assertThat(stringRedisTemplate.hasKey(fakeCatalogKey)).isFalse();
        assertMovieRatingAndVotes(activeMovieId, "9.0", 1);

        // 2. Duplicate review by same user -> 409 Conflict
        mockMvc.perform(post("/api/v1/movies/{id}/reviews", activeMovieId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":7,\"comment\":\"Duplicate attempt\"}"))
                .andExpect(status().isConflict());

        // 3. Invalid rating bounds, oversized comment, inactive/missing movie -> 400 / 404
        mockMvc.perform(post("/api/v1/movies/{id}/reviews", activeMovieId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":0,\"comment\":\"Too low\"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/movies/{id}/reviews", activeMovieId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":11,\"comment\":\"Too high\"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/movies/{id}/reviews", inactiveMovieId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":8,\"comment\":\"Inactive movie\"}"))
                .andExpect(status().isNotFound());

        // 4. User B creates review (rating 6) -> movies.rating = ROUND(15/2, 1) = 7.5, votes_count = 2
        MvcResult createBRes = mockMvc.perform(post("/api/v1/movies/{id}/reviews", activeMovieId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":6,\"comment\":\"Good second half\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.mine").value(true))
                .andReturn();
        long reviewBId = jsonMapper.readTree(createBRes.getResponse().getContentAsString()).get("id").asLong();

        assertMovieRatingAndVotes(activeMovieId, "7.5", 2);

        // 5. Public GET anonymous: mine=false for all rows and ZERO reviewer email leakage
        MvcResult anonGet = mockMvc.perform(get("/api/v1/movies/{id}/reviews", activeMovieId)
                        .param("page", "0")
                        .param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].mine").value(false))
                .andExpect(jsonPath("$.content[1].mine").value(false))
                .andReturn();
        String anonJson = anonGet.getResponse().getContentAsString();
        assertThat(anonJson)
                .doesNotContain(userAEmail)
                .doesNotContain(userBEmail)
                .doesNotContain("reviewerEmail");

        // 6. Authenticated GET sets mine=true strictly for User A's own review
        MvcResult userAGet = mockMvc.perform(get("/api/v1/movies/{id}/reviews", activeMovieId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode items = jsonMapper.readTree(userAGet.getResponse().getContentAsString()).get("content");
        for (JsonNode item : items) {
            if (item.get("id").asLong() == reviewAId) {
                assertThat(item.get("mine").asBoolean()).isTrue();
            } else {
                assertThat(item.get("mine").asBoolean()).isFalse();
            }
        }

        // Page size > 50 rejected -> 400
        mockMvc.perform(get("/api/v1/movies/{id}/reviews", activeMovieId)
                        .param("size", "51"))
                .andExpect(status().isBadRequest());

        // 7. PUT rejecting movieId in payload (FAIL_ON_UNKNOWN_PROPERTIES -> 400),
        //    PUT by non-author -> 403, PUT across wrong movie -> 404
        mockMvc.perform(put("/api/v1/movies/{id}/reviews/{reviewId}", activeMovieId, reviewAId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":8,\"comment\":\"Cannot move\",\"movieId\":" + otherMovieId + "}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(put("/api/v1/movies/{id}/reviews/{reviewId}", activeMovieId, reviewBId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":2,\"comment\":\"Unauthorized edit\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/v1/movies/{id}/reviews/{reviewId}", otherMovieId, reviewAId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":8,\"comment\":\"Wrong movie path\"}"))
                .andExpect(status().isNotFound());

        // Valid PUT updates rating -> movies.rating = (8 + 6) / 2 = 7.0
        mockMvc.perform(put("/api/v1/movies/{id}/reviews/{reviewId}", activeMovieId, reviewAId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":8,\"comment\":\"Edited review text\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rating").value(8))
                .andExpect(jsonPath("$.comment").value("Edited review text"))
                .andExpect(jsonPath("$.mine").value(true));
        assertMovieRatingAndVotes(activeMovieId, "7.0", 2);

        // 8. Non-author DELETE -> 403; author DELETE -> 204 & trigger sets movies.rating = 6.0, votes_count = 1
        mockMvc.perform(delete("/api/v1/movies/{id}/reviews/{reviewId}", activeMovieId, reviewAId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userBToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/v1/movies/{id}/reviews/{reviewId}", activeMovieId, reviewAId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isNoContent());
        assertMovieRatingAndVotes(activeMovieId, "6.0", 1);

        // 9. Admin reviews list (filtered) & moderation DELETE -> recalculates 0.0 / 0 + writes ADMIN_REVIEW_DELETE audit log
        mockMvc.perform(get("/api/v1/admin/reviews")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/admin/reviews")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("movieId", String.valueOf(activeMovieId))
                        .param("userId", String.valueOf(userBId))
                        .param("minRating", "5")
                        .param("maxRating", "7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(reviewBId))
                .andExpect(jsonPath("$.content[0].reviewerEmail").value(userBEmail));

        stringRedisTemplate.opsForValue().set(fakeCatalogKey, "cached-page-2");
        mockMvc.perform(delete("/api/v1/admin/reviews/{id}", reviewBId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNoContent());

        assertThat(stringRedisTemplate.hasKey(fakeCatalogKey)).isFalse();
        assertMovieRatingAndVotes(activeMovieId, "0.0", 0);

        Integer auditCount = APP_JDBC.queryForObject(
                """
                SELECT COUNT(*)
                FROM public.audit_logs
                WHERE actor_user_id = ?
                  AND action = 'ADMIN_REVIEW_DELETE'
                  AND entity_type = 'REVIEW'
                  AND entity_id = ?
                """,
                Integer.class,
                adminId, reviewBId
        );
        assertThat(auditCount).isEqualTo(1);
    }

    private void assertMovieRatingAndVotes(long movieId, String expectedRating, int expectedVotes) {
        Map<String, Object> row = APP_JDBC.queryForMap(
                "SELECT rating, votes_count FROM public.movies WHERE id = ?",
                movieId
        );
        assertThat(((BigDecimal) row.get("rating"))).isEqualByComparingTo(new BigDecimal(expectedRating));
        assertThat(((Number) row.get("votes_count")).intValue()).isEqualTo(expectedVotes);
    }

    private long registerUser(String name, String email) throws Exception {
        String body = jsonMapper.writeValueAsString(Map.of(
                "name", name,
                "email", email,
                "whatsappNumber", "+919876543210",
                "whatsappOptIn", true,
                "password", "Password@123"
        ));
        MvcResult res = mockMvc.perform(post("/api/v1/users/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        return jsonMapper.readTree(res.getResponse().getContentAsString()).get("userId").asLong();
    }
}
