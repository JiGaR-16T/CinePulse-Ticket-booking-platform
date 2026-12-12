package com.cinepulse.db;

import com.cinepulse.catalog.CatalogCacheService;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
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

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class CatalogPublicDiscoveryIT extends AbstractSpringFoundationIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private CatalogCacheService cacheService;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private String adminToken;

    @BeforeEach
    void setupAdmin() throws Exception {
        stringRedisTemplate.delete("ratelimit:login:127.0.0.1");
        cacheService.evictCatalogCachesNow();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String email = "pub_admin_" + suffix + "@cinepulse.local";
        String hash = new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, 12).encode("Password123");
        long uid = APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, NULL)",
                Long.class,
                "Pub Admin",
                email,
                hash
        );
        Long adminRoleId = SUPERUSER_JDBC.queryForObject("SELECT id FROM public.roles WHERE name = 'ADMIN'", Long.class);
        SUPERUSER_JDBC.update("UPDATE public.users SET role_id = ?, authz_version = authz_version + 1 WHERE id = ?", adminRoleId, uid);

        MvcResult login = mockMvc.perform(post("/api/v1/mobile/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        adminToken = jsonMapper.readTree(login.getResponse().getContentAsString()).get("accessToken").asText();
    }

    @Test
    void derivedStatusMatrixFiltersSortDetailAndTheatersWorkWithoutNPlusOne() throws Exception {
        String tag = UUID.randomUUID().toString().substring(0, 6);

        long cityA = createCity("CityA-" + tag, "MH", true);
        long cityB = createCity("CityB-" + tag, "KA", false);

        long gAction = createGenre("Action-" + tag);
        long gDrama = createGenre("Drama-" + tag);
        long lHindi = createLanguage("H" + tag, "Hindi-" + tag);
        long lEnglish = createLanguage("E" + tag, "English-" + tag);
        long f2d = createFormat("2D" + tag, "2D-" + tag);
        long fImax = createFormat("IMX" + tag, "IMAX-" + tag);

        long activeTheaterA = createTheater(cityA, "PVR Active-" + tag, "Juhu", "Juhu Road", true, true);
        long inactiveTheaterA = createTheater(cityA, "Dead Theater-" + tag, "Dadar", "Dadar St", false, false);
        long activeTheaterB = createTheater(cityB, "Cinepolis B-" + tag, "Indiranagar", "100ft Rd", true, true);

        long screenA1 = createScreen(activeTheaterA, "Audi 1", "Dolby Atmos", List.of(f2d, fImax));
        long screenA2 = createScreen(activeTheaterA, "Audi 2", "DTS:X", List.of(f2d));
        long screenDead = createScreen(inactiveTheaterA, "Dead Audi", "Mono", List.of(f2d));
        long screenB = createScreen(activeTheaterB, "Screen B", "Dolby 7.1", List.of(f2d));

        LocalDate today = LocalDate.now();
        LocalDate pastDate = today.minusDays(20);
        LocalDate futureDate = today.plusDays(30);

        // 1. Released movie with future SCHEDULED show in CityA -> NOW_SHOWING in CityA, NO_UPCOMING_SHOWS in CityB
        long mBookableA = createMovie("Echoes Bookable " + tag, pastDate, List.of(gAction), List.of(lHindi, lEnglish), List.of(f2d, fImax), true);
        SUPERUSER_JDBC.update("UPDATE public.movies SET rating = 9.0, votes_count = 500 WHERE id = ?", mBookableA);
        insertShow(mBookableA, screenA1, lHindi, fImax, Instant.now().plus(1, ChronoUnit.DAYS), "SCHEDULED");

        // 2. Future release_date WITH bookable show in CityA -> NOW_SHOWING (must NOT appear in COMING_SOON for CityA!)
        long mFutureWithShow = createMovie("Future Preview " + tag, futureDate, List.of(gDrama), List.of(lEnglish), List.of(f2d), true);
        SUPERUSER_JDBC.update("UPDATE public.movies SET rating = 8.2, votes_count = 200 WHERE id = ?", mFutureWithShow);
        insertShow(mFutureWithShow, screenA2, lEnglish, f2d, Instant.now().plus(2, ChronoUnit.DAYS), "SCHEDULED");

        // 3. Future release_date WITHOUT bookable show anywhere -> COMING_SOON
        long mComingSoon = createMovie("Horizon Coming " + tag, futureDate.plusDays(10), List.of(gAction), List.of(lEnglish), List.of(fImax), true);
        SUPERUSER_JDBC.update("UPDATE public.movies SET rating = 7.5, votes_count = 100 WHERE id = ?", mComingSoon);

        // 4. Released movie with ONLY past show -> NO_UPCOMING_SHOWS
        long mPastOnly = createMovie("Past Run " + tag, pastDate.minusDays(10), List.of(gDrama), List.of(lHindi), List.of(f2d), true);
        SUPERUSER_JDBC.update("UPDATE public.movies SET rating = 9.5, votes_count = 900 WHERE id = ?", mPastOnly);
        insertShow(mPastOnly, screenA1, lHindi, f2d, Instant.now().minus(2, ChronoUnit.DAYS), "SCHEDULED");

        // 5. Released movie with ONLY CANCELLED future show -> NO_UPCOMING_SHOWS
        long mCancelledOnly = createMovie("Cancelled Run " + tag, pastDate, List.of(gDrama), List.of(lHindi), List.of(f2d), true);
        insertShow(mCancelledOnly, screenA1, lHindi, f2d, Instant.now().plus(3, ChronoUnit.DAYS), "CANCELLED");

        // 6. Released movie with future SCHEDULED show ONLY at INACTIVE theater -> NO_UPCOMING_SHOWS
        long mInactiveTheaterOnly = createMovie("Inactive Theater Run " + tag, pastDate, List.of(gAction), List.of(lHindi), List.of(f2d), true);
        insertShow(mInactiveTheaterOnly, screenDead, lHindi, f2d, Instant.now().plus(3, ChronoUnit.DAYS), "SCHEDULED");

        // 7. Inactive movie with future SCHEDULED show -> NEVER visible anywhere on public APIs (404 detail)
        long mInactive = createMovie("Hidden Inactive " + tag, pastDate, List.of(gAction), List.of(lHindi), List.of(f2d), false);
        insertShow(mInactive, screenA1, lHindi, f2d, Instant.now().plus(4, ChronoUnit.DAYS), "SCHEDULED");

        // Public city & metadata endpoints
        mockMvc.perform(get("/api/v1/cities?search=" + tag))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        mockMvc.perform(get("/api/v1/genres")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/languages")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/formats")).andExpect(status().isOk());

        // Derived status in City A: NOW_SHOWING = [mBookableA, mFutureWithShow]
        List<Long> nowShowingA = extractMovieIds(mockMvc.perform(
                get("/api/v1/movies/filter?cityId=" + cityA + "&status=NOW_SHOWING"))
                .andExpect(status().isOk()).andReturn());
        assertThat(nowShowingA).containsExactly(mBookableA, mFutureWithShow);

        // Derived status in City A: COMING_SOON = [mComingSoon] (mFutureWithShow excluded because it has a bookable show!)
        List<Long> comingSoonA = extractMovieIds(mockMvc.perform(
                get("/api/v1/movies/filter?cityId=" + cityA + "&status=COMING_SOON&title=" + tag))
                .andExpect(status().isOk()).andReturn());
        assertThat(comingSoonA).containsExactly(mComingSoon);

        // City B scoping: mBookableA and mFutureWithShow have NO shows in City B -> appear as NO_UPCOMING_SHOWS / COMING_SOON
        mockMvc.perform(get("/api/v1/movies/filter?cityId=" + cityB + "&status=NOW_SHOWING&title=" + tag))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty());
        mockMvc.perform(get("/api/v1/movies/" + mBookableA + "?cityId=" + cityB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.derivedStatus").value("NO_UPCOMING_SHOWS"));
        mockMvc.perform(get("/api/v1/movies/" + mFutureWithShow + "?cityId=" + cityB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.derivedStatus").value("COMING_SOON"));

        // status=ALL + keyword search returns active movies with derivedStatus, never inactive
        MvcResult allTagged = mockMvc.perform(get("/api/v1/movies/filter?cityId=" + cityA + "&status=ALL&title=" + tag + "&sort=RATING_DESC"))
                .andExpect(status().isOk())
                .andReturn();
        List<Long> allIds = extractMovieIds(allTagged);
        assertThat(allIds).containsExactly(mPastOnly, mBookableA, mFutureWithShow, mComingSoon, mCancelledOnly, mInactiveTheaterOnly);
        assertThat(allIds).doesNotContain(mInactive);

        // Keyword search without explicit status includes NO_UPCOMING_SHOWS
        List<Long> keywordDefault = extractMovieIds(mockMvc.perform(
                get("/api/v1/movies/filter?cityId=" + cityA + "&title=Past Run " + tag))
                .andExpect(status().isOk()).andReturn());
        assertThat(keywordDefault).containsExactly(mPastOnly);

        // Sort RELEASE_DESC check
        List<Long> byRelease = extractMovieIds(mockMvc.perform(
                get("/api/v1/movies/filter?cityId=" + cityA + "&status=ALL&title=" + tag + "&sort=RELEASE_DESC"))
                .andExpect(status().isOk()).andReturn());
        assertThat(byRelease.getFirst()).isEqualTo(mComingSoon);

        // Single & combined filters: genreId + formatId + minRating + partial title
        List<Long> combined = extractMovieIds(mockMvc.perform(
                get("/api/v1/movies/filter?cityId=" + cityA + "&status=ALL&genreId=" + gAction
                        + "&languageId=" + lHindi + "&formatId=" + fImax + "&minRating=8.5&title=echo"))
                .andExpect(status().isOk()).andReturn());
        assertThat(combined).containsExactly(mBookableA);

        // Detail endpoint: cast + lookups + 404 on inactive or unknown
        mockMvc.perform(get("/api/v1/movies/" + mBookableA + "?cityId=" + cityA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.derivedStatus").value("NOW_SHOWING"))
                .andExpect(jsonPath("$.cast[0].personName").value("Lead Star"))
                .andExpect(jsonPath("$.trailerUrl").value("https://www.youtube.com/watch?v=test1234567"));
        mockMvc.perform(get("/api/v1/movies/" + mInactive))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MOVIE_NOT_FOUND"));
        mockMvc.perform(get("/api/v1/movies/99999999"))
                .andExpect(status().isNotFound());

        // Pagination bounds (raised to 50 to show all catalog titles) + invalid filter/sort/size -> 400 ProblemDetail
        mockMvc.perform(get("/api/v1/movies/filter?size=50"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/movies/filter?size=51"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        mockMvc.perform(get("/api/v1/movies/filter?status=INVALID"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/movies/filter?sort=INVALID"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/movies/filter?minRating=11"))
                .andExpect(status().isBadRequest());

        // Theatres by city aggregates + 404 missing city
        mockMvc.perform(get("/api/v1/theaters/city/" + cityA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(activeTheaterA))
                .andExpect(jsonPath("$[0].screenCount").value(2))
                .andExpect(jsonPath("$[0].soundTypes.length()").value(2))
                .andExpect(jsonPath("$[0].supportedFormats.length()").value(2));
        mockMvc.perform(get("/api/v1/theaters/city/99999999"))
                .andExpect(status().isNotFound());

        // N+1 guard via Hibernate statistics (independent of result size)
        // Seed 6 more NOW_SHOWING movies in CityA and 4 more theaters in CityB
        for (int i = 0; i < 6; i++) {
            long extraM = createMovie("Extra Film " + i + " " + tag, pastDate, List.of(gAction), List.of(lHindi, lEnglish), List.of(f2d, fImax), true);
            insertShow(extraM, screenA1, lHindi, fImax, Instant.now().plus(5 + i, ChronoUnit.DAYS), "SCHEDULED");
        }
        for (int i = 0; i < 4; i++) {
            long extraT = createTheater(cityB, "Extra Theater " + i + " " + tag, "Area " + i, "Addr", true, true);
            createScreen(extraT, "Screen 1", "Dolby", List.of(f2d));
        }

        // Global cityB show on screenB just to touch screenB cleanly
        assertThat(screenB).isPositive();
        cacheService.evictCatalogCachesNow();

        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        try {
            stats.clear();
            mockMvc.perform(get("/api/v1/movies/filter?cityId=" + cityA + "&status=NOW_SHOWING&size=10"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content.length()").value(8));
            assertThat(stats.getPrepareStatementCount())
                    .as("Movie filter with 8 items & lookups must use fixed <= 5 SQL statements (no N+1)")
                    .isLessThanOrEqualTo(5L);

            stats.clear();
            mockMvc.perform(get("/api/v1/theaters/city/" + cityB))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(5));
            assertThat(stats.getPrepareStatementCount())
                    .as("Theater city list with 5 theaters must use fixed <= 2 SQL statements (no N+1)")
                    .isLessThanOrEqualTo(2L);
        } finally {
            stats.setStatisticsEnabled(false);
        }
    }

    private List<Long> extractMovieIds(MvcResult res) throws Exception {
        JsonNode content = jsonMapper.readTree(res.getResponse().getContentAsString()).get("content");
        List<Long> ids = new ArrayList<>();
        for (JsonNode item : content) {
            ids.add(item.get("id").asLong());
        }
        return ids;
    }

    private long createCity(String name, String state, boolean popular) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/v1/admin/cities")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\",\"state\":\"" + state + "\",\"isPopular\":" + popular + "}"))
                .andExpect(status().isCreated()).andReturn();
        return jsonMapper.readTree(r.getResponse().getContentAsString()).get("id").asLong();
    }

    private long createGenre(String name) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/v1/admin/genres")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().isCreated()).andReturn();
        return jsonMapper.readTree(r.getResponse().getContentAsString()).get("id").asLong();
    }

    private long createLanguage(String code, String name) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/v1/admin/languages")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\",\"name\":\"" + name + "\"}"))
                .andExpect(status().isCreated()).andReturn();
        return jsonMapper.readTree(r.getResponse().getContentAsString()).get("id").asLong();
    }

    private long createFormat(String code, String name) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/v1/admin/formats")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\",\"name\":\"" + name + "\"}"))
                .andExpect(status().isCreated()).andReturn();
        return jsonMapper.readTree(r.getResponse().getContentAsString()).get("id").asLong();
    }

    private long createTheater(long cityId, String name, String area, String address, boolean cancel, boolean active) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/v1/admin/theaters")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "cityId": %d,
                                  "name": "%s",
                                  "area": "%s",
                                  "address": "%s",
                                  "timezone": "Asia/Kolkata",
                                  "allowsCancellation": %s,
                                  "isActive": %s
                                }
                                """.formatted(cityId, name, area, address, cancel, active)))
                .andExpect(status().isCreated()).andReturn();
        return jsonMapper.readTree(r.getResponse().getContentAsString()).get("id").asLong();
    }

    private long createScreen(long theaterId, String name, String soundType, List<Long> formatIds) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/v1/admin/screens")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "theaterId": %d,
                                  "name": "%s",
                                  "soundType": "%s",
                                  "formatIds": %s
                                }
                                """.formatted(theaterId, name, soundType, jsonMapper.writeValueAsString(formatIds))))
                .andExpect(status().isCreated()).andReturn();
        return jsonMapper.readTree(r.getResponse().getContentAsString()).get("id").asLong();
    }

    private long createMovie(
            String title,
            LocalDate releaseDate,
            List<Long> genreIds,
            List<Long> languageIds,
            List<Long> formatIds,
            boolean isActive
    ) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/v1/admin/movies")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "%s",
                                  "description": "Synopsis for %s",
                                  "genreIds": %s,
                                  "languageIds": %s,
                                  "formatIds": %s,
                                  "cast": [{"personName":"Lead Star","roleType":"ACTOR","characterName":"Protagonist","displayOrder":1}],
                                  "durationMinutes": 130,
                                  "certification": "UA13+",
                                  "releaseDate": "%s",
                                  "posterUrl": "https://cdn.cinepulse.local/poster.jpg",
                                  "trailerUrl": "https://www.youtube.com/watch?v=test1234567",
                                  "isActive": %s
                                }
                                """.formatted(
                                title,
                                title,
                                jsonMapper.writeValueAsString(genreIds),
                                jsonMapper.writeValueAsString(languageIds),
                                jsonMapper.writeValueAsString(formatIds),
                                releaseDate.toString(),
                                isActive
                        )))
                .andExpect(status().isCreated()).andReturn();
        return jsonMapper.readTree(r.getResponse().getContentAsString()).get("id").asLong();
    }

    private void insertShow(long movieId, long screenId, long langId, long fmtId, Instant startAt, String status) {
        SUPERUSER_JDBC.update(
                """
                INSERT INTO public.shows (movie_id, screen_id, language_id, format_id, start_at, end_at, buffer_minutes, cleaning_end_at, base_price, status)
                VALUES (?, ?, ?, ?, ?, ?, 20, ?, 250.00, ?)
                """,
                movieId,
                screenId,
                langId,
                fmtId,
                Timestamp.from(startAt),
                Timestamp.from(startAt.plus(130, ChronoUnit.MINUTES)),
                Timestamp.from(startAt.plus(150, ChronoUnit.MINUTES)),
                status
        );
    }
}
