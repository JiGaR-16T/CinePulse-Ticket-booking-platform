package com.cinepulse.db;

import org.junit.jupiter.api.BeforeEach;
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

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class CatalogAdminCrudIT extends AbstractSpringFoundationIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    private String adminToken;
    private String customerToken;

    @BeforeEach
    void setupUsers() throws Exception {
        stringRedisTemplate.delete("ratelimit:login:127.0.0.1");
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String adminEmail = "cat_admin_" + suffix + "@cinepulse.local";
        String userEmail = "cat_user_" + suffix + "@cinepulse.local";

        long adminId = registerCustomer(adminEmail);
        Long adminRoleId = SUPERUSER_JDBC.queryForObject("SELECT id FROM public.roles WHERE name = 'ADMIN'", Long.class);
        SUPERUSER_JDBC.update("UPDATE public.users SET role_id = ?, authz_version = authz_version + 1 WHERE id = ?", adminRoleId, adminId);

        registerCustomer(userEmail);
        adminToken = loginMobileAccessToken(adminEmail);
        customerToken = loginMobileAccessToken(userEmail);
    }

    @Test
    void adminEndpointsRejectAnonymousAndCustomerUsers() throws Exception {
        mockMvc.perform(get("/api/v1/admin/cities")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/cities").header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/admin/movies")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/admin/screens/1/seats/bulk")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void citiesGenresLanguagesFormatsCrudConflictsAndAudits() throws Exception {
        String tag = UUID.randomUUID().toString().substring(0, 6);

        // City Create + Duplicate 409 + Update + Clean Delete
        MvcResult c1 = mockMvc.perform(post("/api/v1/admin/cities")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Pune-" + tag + "\",\"state\":\"Maharashtra\",\"isPopular\":true}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.isPopular").value(true))
                .andReturn();
        long cityId = idOf(c1);

        mockMvc.perform(post("/api/v1/admin/cities")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"pune-" + tag + "\",\"state\":\"maharashtra\",\"isPopular\":false}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_CITY"));

        mockMvc.perform(put("/api/v1/admin/cities/" + cityId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"PuneUpdated-" + tag + "\",\"state\":\"Maharashtra\",\"isPopular\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isPopular").value(false));

        // Add theater referencing city -> delete blocked 409 CITY_HAS_THEATERS
        MvcResult thRes = mockMvc.perform(post("/api/v1/admin/theaters")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cityId\":" + cityId + ",\"name\":\"Test Plex\",\"address\":\"MG Road\",\"timezone\":\"Asia/Kolkata\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        long theaterId = idOf(thRes);

        mockMvc.perform(delete("/api/v1/admin/cities/" + cityId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CITY_HAS_THEATERS"));

        // Genre, Language, Format CRUD + duplicate 409
        long genreId = idOf(mockMvc.perform(post("/api/v1/admin/genres")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"SciFi-" + tag + "\"}"))
                .andExpect(status().isCreated()).andReturn());
        mockMvc.perform(put("/api/v1/admin/genres/" + genreId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"SciFi2-" + tag + "\"}"))
                .andExpect(status().isOk());

        long langId = idOf(mockMvc.perform(post("/api/v1/admin/languages")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"L" + tag + "\",\"name\":\"Lang-" + tag + "\"}"))
                .andExpect(status().isCreated()).andReturn());

        long fmtId = idOf(mockMvc.perform(post("/api/v1/admin/formats")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"F" + tag + "\",\"name\":\"Fmt-" + tag + "\"}"))
                .andExpect(status().isCreated()).andReturn());

        // Delete theater cleanly, then city cleanly
        mockMvc.perform(delete("/api/v1/admin/theaters/" + theaterId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/v1/admin/cities/" + cityId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/v1/admin/genres/" + genreId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/v1/admin/languages/" + langId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/v1/admin/formats/" + fmtId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNoContent());

        assertAuditExists("ADMIN_CITY_CREATE", "cities", cityId);
        assertAuditExists("ADMIN_CITY_UPDATE", "cities", cityId);
        assertAuditExists("ADMIN_CITY_DELETE", "cities", cityId);
        assertAuditExists("ADMIN_GENRE_CREATE", "genres", genreId);
        assertAuditExists("ADMIN_GENRE_UPDATE", "genres", genreId);
        assertAuditExists("ADMIN_GENRE_DELETE", "genres", genreId);
        assertAuditExists("ADMIN_LANGUAGE_CREATE", "languages", langId);
        assertAuditExists("ADMIN_FORMAT_CREATE", "formats", fmtId);
        assertAuditExists("ADMIN_THEATER_CREATE", "theaters", theaterId);
        assertAuditExists("ADMIN_THEATER_DELETE", "theaters", theaterId);
    }

    @Test
    void moviesTheatersScreensSeatCategoriesAndBulkSeatsLifecycle() throws Exception {
        String tag = UUID.randomUUID().toString().substring(0, 6);

        long cityId = idOf(mockMvc.perform(post("/api/v1/admin/cities")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Mumbai-" + tag + "\",\"state\":\"MH\",\"isPopular\":true}"))
                .andExpect(status().isCreated()).andReturn());

        long genreId = idOf(mockMvc.perform(post("/api/v1/admin/genres")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Action-" + tag + "\"}"))
                .andExpect(status().isCreated()).andReturn());
        long langId = idOf(mockMvc.perform(post("/api/v1/admin/languages")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"HI" + tag + "\",\"name\":\"Hindi-" + tag + "\"}"))
                .andExpect(status().isCreated()).andReturn());
        long fmt2dId = idOf(mockMvc.perform(post("/api/v1/admin/formats")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"2D" + tag + "\",\"name\":\"Standard2D-" + tag + "\"}"))
                .andExpect(status().isCreated()).andReturn());
        long fmtImaxId = idOf(mockMvc.perform(post("/api/v1/admin/formats")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"IMX" + tag + "\",\"name\":\"IMAX-" + tag + "\"}"))
                .andExpect(status().isCreated()).andReturn());

        // Validation: invalid timezone & invalid movie URL & unknown lookup IDs -> 400
        mockMvc.perform(post("/api/v1/admin/theaters")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cityId\":" + cityId + ",\"name\":\"Bad TZ\",\"address\":\"Addr\",\"timezone\":\"+05:30\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_TIMEZONE"));

        mockMvc.perform(post("/api/v1/admin/movies")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Bad Lookup",
                                  "genreIds": [999999],
                                  "languageIds": [%d],
                                  "formatIds": [%d],
                                  "durationMinutes": 120,
                                  "releaseDate": "2026-05-01"
                                }
                                """.formatted(langId, fmt2dId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("999999")));

        mockMvc.perform(post("/api/v1/admin/movies")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Bad URL",
                                  "genreIds": [%d],
                                  "languageIds": [%d],
                                  "formatIds": [%d],
                                  "durationMinutes": 120,
                                  "releaseDate": "2026-05-01",
                                  "posterUrl": "javascript:alert(1)"
                                }
                                """.formatted(genreId, langId, fmt2dId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_URL"));

        // Create movie with cast and links -> atomic PUT replacement preserves rating
        long movieId = idOf(mockMvc.perform(post("/api/v1/admin/movies")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Horizon %s",
                                  "description": "Epic sci-fi",
                                  "genreIds": [%d],
                                  "languageIds": [%d],
                                  "formatIds": [%d],
                                  "cast": [
                                    {"personName":"Actor One","roleType":"ACTOR","characterName":"Hero","displayOrder":1}
                                  ],
                                  "durationMinutes": 140,
                                  "certification": "UA13+",
                                  "releaseDate": "2026-01-01",
                                  "posterUrl": "https://cdn.cinepulse.local/p.jpg",
                                  "trailerUrl": "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
                                  "isActive": true
                                }
                                """.formatted(tag, genreId, langId, fmt2dId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.cast[0].personName").value("Actor One"))
                .andReturn());

        // Set rating/votes as review trigger would, then update movie metadata -> rating preserved
        SUPERUSER_JDBC.update("UPDATE public.movies SET rating = 8.7, votes_count = 42 WHERE id = ?", movieId);
        mockMvc.perform(put("/api/v1/admin/movies/" + movieId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Horizon %s Updated",
                                  "description": "Updated",
                                  "genreIds": [%d],
                                  "languageIds": [%d],
                                  "formatIds": [%d, %d],
                                  "cast": [
                                    {"personName":"Director X","roleType":"DIRECTOR","displayOrder":1}
                                  ],
                                  "durationMinutes": 145,
                                  "certification": "UA",
                                  "releaseDate": "2026-01-01",
                                  "isActive": true
                                }
                                """.formatted(tag, genreId, langId, fmt2dId, fmtImaxId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rating").value(8.7))
                .andExpect(jsonPath("$.votesCount").value(42))
                .andExpect(jsonPath("$.cast.length()").value(1))
                .andExpect(jsonPath("$.cast[0].personName").value("Director X"));

        // Admin movie listing allows size=50 and rejects size=51 (per spec / decisions.md)
        mockMvc.perform(get("/api/v1/admin/movies?page=0&size=50")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/admin/movies?page=0&size=51")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PAGINATION"));

        // Theater + Screen + Screen duplicate 409 + Format in use by show 409
        long theaterId = idOf(mockMvc.perform(post("/api/v1/admin/theaters")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cityId\":" + cityId + ",\"name\":\"INOX-" + tag + "\",\"area\":\"Lower Parel\",\"address\":\"Phoenix Mall\",\"timezone\":\"Asia/Kolkata\",\"allowsCancellation\":true,\"isActive\":true}"))
                .andExpect(status().isCreated()).andReturn());

        long screenId = idOf(mockMvc.perform(post("/api/v1/admin/screens")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"theaterId\":" + theaterId + ",\"name\":\"Audi 1\",\"soundType\":\"Dolby Atmos\",\"formatIds\":[" + fmt2dId + "," + fmtImaxId + "]}"))
                .andExpect(status().isCreated()).andReturn());

        mockMvc.perform(post("/api/v1/admin/screens")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"theaterId\":" + theaterId + ",\"name\":\"audi 1\",\"soundType\":\"Dolby\",\"formatIds\":[" + fmt2dId + "]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_SCREEN"));

        // Schedule a show using fmtImaxId directly as superuser to enforce composite FK semantics
        Instant startAt = Instant.now().plus(2, ChronoUnit.DAYS);
        long showId = insertShowSql(movieId, screenId, langId, fmtImaxId, startAt, "SCHEDULED");

        // Removing fmtImaxId via PUT /screens/{id} must fail 409 SCREEN_FORMAT_IN_USE
        mockMvc.perform(put("/api/v1/admin/screens/" + screenId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"theaterId\":" + theaterId + ",\"name\":\"Audi 1\",\"soundType\":\"Dolby Atmos\",\"formatIds\":[" + fmt2dId + "]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCREEN_FORMAT_IN_USE"));

        // Deleting movie or genre in use -> 409
        mockMvc.perform(delete("/api/v1/admin/movies/" + movieId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MOVIE_IN_USE"));
        mockMvc.perform(delete("/api/v1/admin/genres/" + genreId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("GENRE_IN_USE"));

        // Seat categories: GET/POST/PUT + no DELETE (405)
        long catId = idOf(mockMvc.perform(post("/api/v1/admin/seat-categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"GOLD_" + tag + "\",\"defaultMultiplier\":1.50,\"displayOrder\":2}"))
                .andExpect(status().isCreated()).andReturn());

        mockMvc.perform(put("/api/v1/admin/seat-categories/" + catId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"GOLD_" + tag + "\",\"defaultMultiplier\":1.75,\"displayOrder\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.defaultMultiplier").value(1.75));

        mockMvc.perform(delete("/api/v1/admin/seat-categories/" + catId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isMethodNotAllowed());

        // Bulk seats creation + overlap 409 + toggle updates screens.total_seats + preserves show_seats
        MvcResult bulkRes = mockMvc.perform(post("/api/v1/admin/screens/" + screenId + "/seats/bulk")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rowLabel\":\"A\",\"colFrom\":1,\"colTo\":5,\"seatCategoryId\":" + catId + "}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.createdCount").value(5))
                .andExpect(jsonPath("$.totalActiveSeats").value(5))
                .andReturn();
        long seat3Id = jsonMapper.readTree(bulkRes.getResponse().getContentAsString())
                .get("createdSeats").get(2).get("id").asLong();

        // Overlapping range -> 409 DUPLICATE_SEAT
        mockMvc.perform(post("/api/v1/admin/screens/" + screenId + "/seats/bulk")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rowLabel\":\"a\",\"colFrom\":4,\"colTo\":6,\"seatCategoryId\":" + catId + "}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_SEAT"));

        // Attach a show_seats row to seat3Id, then deactivate seat3 -> show_seats row untouched & screen total_seats becomes 4
        SUPERUSER_JDBC.update(
                "INSERT INTO public.show_seats (show_id, seat_id, screen_id, price, status) VALUES (?, ?, ?, 250.00, 'AVAILABLE')",
                showId, seat3Id, screenId
        );

        mockMvc.perform(patch("/api/v1/admin/seats/" + seat3Id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isActive\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isActive").value(false));

        Integer totalSeatsAfterDisable = SUPERUSER_JDBC.queryForObject(
                "SELECT total_seats FROM public.screens WHERE id = ?", Integer.class, screenId
        );
        assertThat(totalSeatsAfterDisable).isEqualTo(4);

        Integer showSeatCount = SUPERUSER_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.show_seats WHERE show_id = ? AND seat_id = ?", Integer.class, showId, seat3Id
        );
        assertThat(showSeatCount).isEqualTo(1);

        // Admin seat grid still shows all 5 seats including deactivated seat3
        mockMvc.perform(get("/api/v1/admin/screens/" + screenId + "/seats")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(5));

        assertAuditExists("ADMIN_MOVIE_CREATE", "movies", movieId);
        assertAuditExists("ADMIN_MOVIE_UPDATE", "movies", movieId);
        assertAuditExists("ADMIN_SCREEN_CREATE", "screens", screenId);
        assertAuditExists("ADMIN_SEAT_CATEGORY_CREATE", "seat_categories", catId);
        assertAuditExists("ADMIN_SEAT_CATEGORY_UPDATE", "seat_categories", catId);
        assertAuditExists("ADMIN_SEAT_BULK_CREATE", "screens", screenId);
        assertAuditExists("ADMIN_SEAT_TOGGLE", "seats", seat3Id);
    }

    private long insertShowSql(long movieId, long screenId, long langId, long fmtId, Instant startAt, String status) {
        return SUPERUSER_JDBC.queryForObject(
                """
                INSERT INTO public.shows (movie_id, screen_id, language_id, format_id, start_at, end_at, buffer_minutes, cleaning_end_at, base_price, status)
                VALUES (?, ?, ?, ?, ?, ?, 20, ?, 200.00, ?)
                RETURNING id
                """,
                Long.class,
                movieId,
                screenId,
                langId,
                fmtId,
                java.sql.Timestamp.from(startAt),
                java.sql.Timestamp.from(startAt.plus(140, ChronoUnit.MINUTES)),
                java.sql.Timestamp.from(startAt.plus(160, ChronoUnit.MINUTES)),
                status
        );
    }

    private void assertAuditExists(String action, String entityType, long entityId) {
        Integer count = SUPERUSER_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.audit_logs WHERE action = ? AND entity_type = ? AND entity_id = ?",
                Integer.class,
                action,
                entityType,
                entityId
        );
        assertThat(count).as("Audit row for %s %s#%d", action, entityType, entityId).isGreaterThanOrEqualTo(1);
    }

    private long idOf(MvcResult res) throws Exception {
        JsonNode node = jsonMapper.readTree(res.getResponse().getContentAsString());
        return node.get("id").asLong();
    }

    private long registerCustomer(String email) {
        String hash = new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, 12).encode("Password123");
        return APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, NULL)",
                Long.class,
                "Test User",
                email,
                hash
        );
    }

    private String loginMobileAccessToken(String email) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/mobile/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return jsonMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asString();
    }
}
