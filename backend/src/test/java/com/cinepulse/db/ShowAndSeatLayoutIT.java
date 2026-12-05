package com.cinepulse.db;

import com.cinepulse.catalog.CatalogCacheService;
import com.cinepulse.common.RedisKeys;
import com.cinepulse.config.AppProperties;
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

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ShowAndSeatLayoutIT extends AbstractSpringFoundationIT {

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

    @Autowired
    private AppProperties appProperties;

    private String adminToken;
    private String customerAToken;
    private String customerBToken;
    private long customerAId;
    private long customerBId;

    @BeforeEach
    void setupUsersAndClearCaches() throws Exception {
        stringRedisTemplate.delete("ratelimit:login:127.0.0.1");
        cacheService.evictCatalogCachesNow();

        String tag = UUID.randomUUID().toString().substring(0, 8);
        String adminEmail = "show_adm_" + tag + "@cinepulse.local";
        String emailA = "show_ua_" + tag + "@cinepulse.local";
        String emailB = "show_ub_" + tag + "@cinepulse.local";

        long adminId = registerCustomer(adminEmail);
        Long adminRoleId = SUPERUSER_JDBC.queryForObject("SELECT id FROM public.roles WHERE name = 'ADMIN'", Long.class);
        SUPERUSER_JDBC.update("UPDATE public.users SET role_id = ?, authz_version = authz_version + 1 WHERE id = ?", adminRoleId, adminId);

        customerAId = registerCustomer(emailA);
        customerBId = registerCustomer(emailB);

        adminToken = loginMobileAccessToken(adminEmail);
        customerAToken = loginMobileAccessToken(emailA);
        customerBToken = loginMobileAccessToken(emailB);
    }

    @Test
    void adminCreateShowInitializesFrozenSeatsExcludesInactiveEnforcesValidationsAndEvictsCache() throws Exception {
        String tag = UUID.randomUUID().toString().substring(0, 6);
        long cityId = createCity("ShowCity-" + tag, "MH", true);
        long genreId = createGenre("Action-" + tag);
        long langHindi = createLanguage("HI" + tag, "Hindi-" + tag);
        long langTamil = createLanguage("TA" + tag, "Tamil-" + tag);
        long fmt2d = createFormat("2D" + tag, "2D-" + tag);
        long fmtImax = createFormat("IMX" + tag, "IMAX-" + tag);
        long fmt4dx = createFormat("4DX" + tag, "4DX-" + tag);

        long activeTheater = createTheater(cityId, "PVR Show-" + tag, "Andheri", "Andheri West", "Asia/Kolkata", true, true);
        long inactiveTheater = createTheater(cityId, "Closed Show-" + tag, "Sion", "Sion Rd", "Asia/Kolkata", true, false);
        long screen = createScreen(activeTheater, "Audi 1", "Dolby Atmos", List.of(fmt2d, fmtImax));
        long inactiveScreen = createScreen(inactiveTheater, "Closed Audi", "Mono", List.of(fmt2d));

        long catNormal = createSeatCategory("NOR-" + tag, "1.00", 1);
        long catExec = createSeatCategory("EXC-" + tag, "1.25", 2);

        List<Long> normalSeats = bulkCreateSeats(screen, "A", 1, 3, catNormal);
        List<Long> execSeats = bulkCreateSeats(screen, "B", 1, 2, catExec);
        // Deactivate seat A3 before show creation -> must NOT be materialized into show_seats
        mockMvc.perform(patch("/api/v1/admin/seats/" + normalSeats.get(2))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isActive\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isActive").value(false));

        long activeMovie = createMovie("Echoes-" + tag, LocalDate.now().minusDays(2), 120,
                List.of(genreId), List.of(langHindi), List.of(fmt2d, fmt4dx), true);
        long inactiveMovie = createMovie("Retired-" + tag, LocalDate.now().minusDays(10), 100,
                List.of(genreId), List.of(langHindi), List.of(fmt2d), false);

        // Warm catalog caches BEFORE creating show
        mockMvc.perform(get("/api/v1/cities")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/movies/filter?cityId=" + cityId + "&status=NOW_SHOWING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty());
        assertThat(stringRedisTemplate.opsForValue().get(RedisKeys.citiesAll())).isNotNull();
        assertThat(stringRedisTemplate.opsForValue().get(RedisKeys.moviesByCityPage(cityId, 0))).isNotNull();

        // Security checks: anonymous 401, USER 403
        String validLocalStart = LocalDate.now().plusDays(2).atTime(19, 30)
                .format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        String validPayload = createShowJson(activeMovie, screen, langHindi, fmt2d, validLocalStart, null, "199.99");
        mockMvc.perform(post("/api/v1/admin/shows").contentType(MediaType.APPLICATION_JSON).content(validPayload))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/admin/shows")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload))
                .andExpect(status().isForbidden());

        // Validation / compatibility rejections
        mockMvc.perform(post("/api/v1/admin/shows")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createShowJson(activeMovie, screen, langTamil, fmt2d, validLocalStart, 20, "200.00")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MOVIE_LANGUAGE"));

        mockMvc.perform(post("/api/v1/admin/shows")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createShowJson(activeMovie, screen, langHindi, fmtImax, validLocalStart, 20, "200.00")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MOVIE_FORMAT"));

        mockMvc.perform(post("/api/v1/admin/shows")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createShowJson(activeMovie, screen, langHindi, fmt4dx, validLocalStart, 20, "200.00")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_SCREEN_FORMAT"));

        mockMvc.perform(post("/api/v1/admin/shows")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createShowJson(inactiveMovie, screen, langHindi, fmt2d, validLocalStart, 20, "200.00")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INACTIVE_MOVIE"));

        mockMvc.perform(post("/api/v1/admin/shows")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createShowJson(activeMovie, inactiveScreen, langHindi, fmt2d, validLocalStart, 20, "200.00")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INACTIVE_THEATER"));

        // Past startAt rejected 400; invalid bufferMinutes (<0, >180) rejected 400; valid boundary 0 and 180 succeed later
        String pastStart = Instant.now().minus(1, ChronoUnit.HOURS).toString();
        mockMvc.perform(post("/api/v1/admin/shows")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createShowJson(activeMovie, screen, langHindi, fmt2d, pastStart, 20, "200.00")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PAST_SHOW_START_TIME"));

        mockMvc.perform(post("/api/v1/admin/shows")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createShowJson(activeMovie, screen, langHindi, fmt2d, validLocalStart, -1, "200.00")))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/admin/shows")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createShowJson(activeMovie, screen, langHindi, fmt2d, validLocalStart, 181, "200.00")))
                .andExpect(status().isBadRequest());

        // Nonexistent/ambiguous DST local time on an America/New_York theater rejected 400
        long nyTheater = createTheater(cityId, "NY Playhouse-" + tag, "Downtown", "Broadway", "America/New_York", true, true);
        long nyScreen = createScreen(nyTheater, "NY Audi", "Dolby", List.of(fmt2d));
        mockMvc.perform(post("/api/v1/admin/shows")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createShowJson(activeMovie, nyScreen, langHindi, fmt2d, "2027-03-14T02:30:00", 20, "200.00")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_LOCAL_TIME"));
        mockMvc.perform(post("/api/v1/admin/shows")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createShowJson(activeMovie, nyScreen, langHindi, fmt2d, "2027-11-07T01:30:00", 20, "200.00")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AMBIGUOUS_LOCAL_TIME"));

        // Create show with omitted bufferMinutes (defaults to 20), local time 19:30 IST -> 14:00 UTC, basePrice=199.99
        Instant expectedUtc = LocalDate.now().plusDays(2).atTime(19, 30)
                .atZone(ZoneId.of("Asia/Kolkata")).toInstant();
        MvcResult created = mockMvc.perform(post("/api/v1/admin/shows")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.bufferMinutes").value(20))
                .andExpect(jsonPath("$.startAtUtc").value(expectedUtc.toString()))
                .andExpect(jsonPath("$.totalSeats").value(4))
                .andExpect(jsonPath("$.availableSeats").value(4))
                .andExpect(jsonPath("$.tierPrices.length()").value(2))
                .andExpect(jsonPath("$.tierPrices[0].category").value("NOR-" + tag.toUpperCase(java.util.Locale.ROOT)))
                .andExpect(jsonPath("$.tierPrices[0].minimumPrice").value(199.99))
                .andExpect(jsonPath("$.tierPrices[1].category").value("EXC-" + tag.toUpperCase(java.util.Locale.ROOT)))
                .andExpect(jsonPath("$.tierPrices[1].minimumPrice").value(249.99)) // 199.99 * 1.25 HALF_UP
                .andReturn();

        long showId = jsonMapper.readTree(created.getResponse().getContentAsString()).get("id").asLong();

        // Cache eviction proven: cities/movies keys evicted & NOW_SHOWING returns the newly scheduled movie
        assertThat(stringRedisTemplate.opsForValue().get(RedisKeys.citiesAll())).isNull();
        assertThat(stringRedisTemplate.opsForValue().get(RedisKeys.moviesByCityPage(cityId, 0))).isNull();
        mockMvc.perform(get("/api/v1/movies/filter?cityId=" + cityId + "&status=NOW_SHOWING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(activeMovie));

        // Deactivated seat A3 excluded; only 4 active seats initialized
        Integer count = APP_JDBC.queryForObject("SELECT COUNT(*) FROM public.show_seats WHERE show_id = ?", Integer.class, showId);
        assertThat(count).isEqualTo(4);
        Integer inactiveSeatPresent = APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.show_seats WHERE show_id = ? AND seat_id = ?",
                Integer.class, showId, normalSeats.get(2));
        assertThat(inactiveSeatPresent).isZero();

        // Frozen price immutability: mutate category multiplier to 5.00 -> existing show_seats.price stays 249.99!
        mockMvc.perform(put("/api/v1/admin/seat-categories/" + catExec)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"EXC-" + tag + "\",\"defaultMultiplier\":5.00,\"displayOrder\":2}"))
                .andExpect(status().isOk());

        BigDecimal storedPrice = APP_JDBC.queryForObject(
                "SELECT price FROM public.show_seats WHERE show_id = ? AND seat_id = ?",
                BigDecimal.class, showId, execSeats.get(0));
        assertThat(storedPrice).isEqualByComparingTo("249.99");

        mockMvc.perform(get("/api/v1/shows/" + showId + "/seat-layout"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tiers[1].price").value(249.99))
                .andExpect(jsonPath("$.seats[2].price").value(249.99));

        // Boundary bufferMinutes = 0 and 180 succeed
        String zeroBufStart = LocalDate.now().plusDays(4).atTime(10, 0).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        String maxBufStart = LocalDate.now().plusDays(4).atTime(16, 0).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        mockMvc.perform(post("/api/v1/admin/shows")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createShowJson(activeMovie, screen, langHindi, fmt2d, zeroBufStart, 0, "150.00")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.bufferMinutes").value(0));
        mockMvc.perform(post("/api/v1/admin/shows")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createShowJson(activeMovie, screen, langHindi, fmt2d, maxBufStart, 180, "150.00")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.bufferMinutes").value(180));

        // Admin GET list/detail & pagination validation
        mockMvc.perform(get("/api/v1/admin/shows")
                        .param("movieId", String.valueOf(activeMovie))
                        .param("status", "SCHEDULED")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3));
        mockMvc.perform(get("/api/v1/admin/shows/" + showId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(showId))
                .andExpect(jsonPath("$.availableSeats").value(4));
    }

    @Test
    void eightConcurrentOverlappingShowCreationsYieldOneWinnerAndHonorBufferWindow() throws Exception {
        String tag = UUID.randomUUID().toString().substring(0, 6);
        long cityId = createCity("RaceCity-" + tag, "KA", false);
        long genreId = createGenre("SciFi-" + tag);
        long langEn = createLanguage("EN" + tag, "English-" + tag);
        long fmt2d = createFormat("2D" + tag, "2D-" + tag);
        long theater = createTheater(cityId, "Race Theater-" + tag, "Koramangala", "80ft Rd", "Asia/Kolkata", true, true);
        long screen = createScreen(theater, "Race Audi", "Dolby", List.of(fmt2d));
        long cat = createSeatCategory("STD-" + tag, "1.00", 1);
        bulkCreateSeats(screen, "A", 1, 4, cat);
        long movie = createMovie("Orbit-" + tag, LocalDate.now().minusDays(1), 100,
                List.of(genreId), List.of(langEn), List.of(fmt2d), true);

        Instant start1 = Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MINUTES);
        String payload = createShowJson(movie, screen, langEn, fmt2d, start1.toString(), 20, "250.00");

        CyclicBarrier barrier = new CyclicBarrier(8);
        List<Integer> statuses = new ArrayList<>();
        List<String> errorCodes = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
            List<Future<MvcResult>> futures = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                futures.add(pool.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    return mockMvc.perform(post("/api/v1/admin/shows")
                                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(payload))
                            .andReturn();
                }));
            }
            for (Future<MvcResult> f : futures) {
                MvcResult res = f.get(20, TimeUnit.SECONDS);
                statuses.add(res.getResponse().getStatus());
                if (res.getResponse().getStatus() == 409) {
                    errorCodes.add(jsonMapper.readTree(res.getResponse().getContentAsString()).get("code").asText());
                }
            }
        }

        assertThat(statuses.stream().filter(s -> s == 201).count()).isEqualTo(1);
        assertThat(statuses.stream().filter(s -> s == 409).count()).isEqualTo(7);
        assertThat(errorCodes).containsOnly("SHOW_OVERLAP");

        // Overlapping the 20-minute cleaning buffer [start1+100m, start1+120m) is rejected -> 409 SHOW_OVERLAP
        Instant insideBuffer = start1.plus(110, ChronoUnit.MINUTES);
        mockMvc.perform(post("/api/v1/admin/shows")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createShowJson(movie, screen, langEn, fmt2d, insideBuffer.toString(), 20, "250.00")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SHOW_OVERLAP"));

        // Exact end of buffer window [start1+120m, ...) succeeds cleanly (adjacent non-overlapping)
        Instant adjacentStart = start1.plus(120, ChronoUnit.MINUTES);
        mockMvc.perform(post("/api/v1/admin/shows")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createShowJson(movie, screen, langEn, fmt2d, adjacentStart.toString(), 20, "250.00")))
                .andExpect(status().isCreated());
    }

    @Test
    void publicGroupedEndpointsAndSeatLayoutHandleFiltersLocalMidnightSection93StatesAndNoNPlusOne() throws Exception {
        String tag = UUID.randomUUID().toString().substring(0, 6);
        long cityId = createCity("LayoutCity-" + tag, "DL", true);
        long genreId = createGenre("Thriller-" + tag);
        long langHi = createLanguage("HI" + tag, "Hindi-" + tag);
        long langEn = createLanguage("EN" + tag, "English-" + tag);
        long fmt2d = createFormat("2D" + tag, "2D-" + tag);
        long fmtImax = createFormat("IMX" + tag, "IMAX-" + tag);

        long thCancel = createTheater(cityId, "PVR Select-" + tag, "Saket", "District Centre", "Asia/Kolkata", true, true);
        long thNoCancel = createTheater(cityId, "Metro Classic-" + tag, "CP", "Connaught Place", "Asia/Kolkata", false, true);

        long sc1 = createScreen(thCancel, "Audi 1", "Dolby Atmos", List.of(fmt2d, fmtImax));
        long sc2 = createScreen(thNoCancel, "Main Screen", "DTS", List.of(fmt2d));

        long catNorm = createSeatCategory("NORM-" + tag, "1.00", 1);
        long catRec = createSeatCategory("REC-" + tag, "2.00", 2);

        // sc1 has 10 seats in Row A (A1..A10), plus 2 in Row B -> 12 seats
        List<Long> sc1RowA = bulkCreateSeats(sc1, "A", 1, 10, catNorm);
        List<Long> sc1RowB = bulkCreateSeats(sc1, "B", 1, 2, catRec);
        List<Long> sc2Seats = bulkCreateSeats(sc2, "A", 1, 4, catNorm);

        long movieId = createMovie("Midnight Code-" + tag, LocalDate.now().minusDays(3), 120,
                List.of(genreId), List.of(langHi, langEn), List.of(fmt2d, fmtImax), true);

        LocalDate targetLocalDate = LocalDate.now().plusDays(3);
        // 23:45 IST on targetLocalDate = 18:15 UTC on targetLocalDate; next local day 00:15 IST MUST NOT appear for targetLocalDate!
        ZonedDateTime lateNightIst = targetLocalDate.atTime(23, 45).atZone(ZoneId.of("Asia/Kolkata"));
        ZonedDateTime nextDayEarlyIst = targetLocalDate.plusDays(1).atTime(0, 15).atZone(ZoneId.of("Asia/Kolkata"));
        ZonedDateTime eveningIst = targetLocalDate.atTime(18, 0).atZone(ZoneId.of("Asia/Kolkata"));

        long showLateId = createShowApi(movieId, sc1, langEn, fmtImax, lateNightIst.toOffsetDateTime().toString(), 20, "150.00"); // prices: 150, 300
        long showNextDayId = createShowApi(movieId, sc1, langEn, fmt2d, nextDayEarlyIst.plusHours(4).toOffsetDateTime().toString(), 20, "150.00");
        long showNoCancelId = createShowApi(movieId, sc2, langHi, fmt2d, eveningIst.toOffsetDateTime().toString(), 20, "120.00"); // price: 120

        // Also seed a CANCELLED future show & a past scheduled show directly in DB to verify exclusion and 410 responses
        long showCancelledId = SUPERUSER_JDBC.queryForObject(
                """
                INSERT INTO public.shows (movie_id, screen_id, language_id, format_id, start_at, end_at, buffer_minutes, cleaning_end_at, base_price, status)
                VALUES (?, ?, ?, ?, ?, ?, 20, ?, 150.00, 'CANCELLED') RETURNING id
                """,
                Long.class, movieId, sc2, langHi, fmt2d,
                Timestamp.from(eveningIst.plusHours(3).toInstant()),
                Timestamp.from(eveningIst.plusHours(5).toInstant()),
                Timestamp.from(eveningIst.plusHours(5).plusMinutes(20).toInstant())
        );
        long showPastId = SUPERUSER_JDBC.queryForObject(
                """
                INSERT INTO public.shows (movie_id, screen_id, language_id, format_id, start_at, end_at, buffer_minutes, cleaning_end_at, base_price, status)
                VALUES (?, ?, ?, ?, ?, ?, 20, ?, 150.00, 'SCHEDULED') RETURNING id
                """,
                Long.class, movieId, sc2, langHi, fmt2d,
                Timestamp.from(Instant.now().minus(3, ChronoUnit.HOURS)),
                Timestamp.from(Instant.now().minus(1, ChronoUnit.HOURS)),
                Timestamp.from(Instant.now().minus(40, ChronoUnit.MINUTES))
        );

        // Legal state-machine seat fixtures on showLateId (12 seats total):
        // - sc1RowA[0]: AVAILABLE
        // - sc1RowA[1]: expired HOLD (customerB) -> auto-healed AVAILABLE
        // - sc1RowA[2]: unexpired HOLD (customerB) -> HOLD for callerA/anon
        // - sc1RowA[3]: unexpired HOLD (customerA) -> HELD_BY_ME for callerA, HOLD for callerB/anon
        // - sc1RowA[4]: BOOKED (CONFIRMED booking + SUCCESS payment) -> BOOKED
        // Remaining 7 seats left AVAILABLE -> total effectively AVAILABLE = 9 of 12 (75% -> GREEN).
        // Let's also book/hold enough seats on sc2Seats (showNoCancelId: 4 seats) so 0 available -> SOLD_OUT!
        createLegalHoldBooking(customerBId, showLateId, sc1, List.of(sc1RowA.get(1)), new BigDecimal("150.00"),
                Instant.now().minus(2, ChronoUnit.MINUTES));
        createLegalHoldBooking(customerBId, showLateId, sc1, List.of(sc1RowA.get(2)), new BigDecimal("150.00"),
                Instant.now().plus(10, ChronoUnit.MINUTES));
        createLegalHoldBooking(customerAId, showLateId, sc1, List.of(sc1RowA.get(3)), new BigDecimal("150.00"),
                Instant.now().plus(10, ChronoUnit.MINUTES));
        createLegalConfirmedBooking(customerBId, showLateId, sc1, List.of(sc1RowA.get(4)), new BigDecimal("150.00"));

        // Make showNoCancelId SOLD_OUT (4 seats held unexpired by customerB)
        createLegalHoldBooking(customerBId, showNoCancelId, sc2, sc2Seats, new BigDecimal("120.00"),
                Instant.now().plus(10, ChronoUnit.MINUTES));

        // 1. Grouped by movie: date = targetLocalDate finds showNoCancelId (SOLD_OUT) + showLateId (GREEN, 9/12) and excludes nextDay, cancelled, past
        String targetDateStr = targetLocalDate.toString();
        mockMvc.perform(get("/api/v1/shows/movie/" + movieId + "/grouped")
                        .param("cityId", String.valueOf(cityId))
                        .param("date", targetDateStr))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(thNoCancel))
                .andExpect(jsonPath("$[0].shows[0].showId").value(showNoCancelId))
                .andExpect(jsonPath("$[0].shows[0].availableSeats").value(0))
                .andExpect(jsonPath("$[0].shows[0].statusColor").value("SOLD_OUT"))
                .andExpect(jsonPath("$[1].id").value(thCancel))
                .andExpect(jsonPath("$[1].shows.length()").value(1))
                .andExpect(jsonPath("$[1].shows[0].showId").value(showLateId))
                .andExpect(jsonPath("$[1].shows[0].availableSeats").value(9))
                .andExpect(jsonPath("$[1].shows[0].totalSeats").value(12))
                .andExpect(jsonPath("$[1].shows[0].statusColor").value("GREEN"))
                .andExpect(jsonPath("$[1].shows[0].localDate").value(targetDateStr))
                .andExpect(jsonPath("$[1].shows[0].tierPriceSummary[0].minimumPrice").value(150.00))
                .andExpect(jsonPath("$[1].shows[0].tierPriceSummary[1].minimumPrice").value(300.00));

        // 2. Boundary < 25% -> AMBER: hold 7 more seats on showLateId so only 2/12 (= 16.67%) remain available
        createLegalHoldBooking(customerBId, showLateId, sc1, List.of(
                        sc1RowA.get(0), sc1RowA.get(5), sc1RowA.get(6), sc1RowA.get(7), sc1RowA.get(8), sc1RowA.get(9), sc1RowB.get(0)),
                new BigDecimal("150.00"), Instant.now().plus(10, ChronoUnit.MINUTES));
        // Now available = sc1RowA[1] (expired hold) + sc1RowB[1] = 2/12 (< 25%) -> AMBER
        mockMvc.perform(get("/api/v1/shows/movie/" + movieId + "/grouped")
                        .param("cityId", String.valueOf(cityId))
                        .param("date", targetDateStr)
                        .param("cancellableOnly", "true")
                        .param("formatId", String.valueOf(fmtImax))
                        .param("languageId", String.valueOf(langEn))
                        .param("minPrice", "200")
                        .param("maxPrice", "250")) // [150, 300] overlaps [200, 250]!
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].shows[0].availableSeats").value(2))
                .andExpect(jsonPath("$[0].shows[0].statusColor").value("AMBER"));

        // Non-overlapping price range excludes showLateId
        mockMvc.perform(get("/api/v1/shows/movie/" + movieId + "/grouped")
                        .param("cityId", String.valueOf(cityId))
                        .param("date", targetDateStr)
                        .param("minPrice", "350")
                        .param("maxPrice", "500"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());

        // Grouped by theater + 404/400 checks
        mockMvc.perform(get("/api/v1/shows/theater/" + thCancel + "/grouped")
                        .param("date", targetDateStr))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(movieId))
                .andExpect(jsonPath("$[0].shows[0].showId").value(showLateId))
                .andExpect(jsonPath("$[0].shows[0].statusColor").value("AMBER"));
        mockMvc.perform(get("/api/v1/shows/movie/9999999/grouped")
                        .param("cityId", String.valueOf(cityId)).param("date", targetDateStr))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/shows/movie/" + movieId + "/grouped")
                        .param("cityId", "9999999").param("date", targetDateStr))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/shows/theater/9999999/grouped")
                        .param("date", targetDateStr))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/shows/theater/" + thCancel + "/grouped")
                        .param("date", "2026-02-30"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_DATE"));

        // 3. Seat layout Section 9.3 effectiveStatus matrix
        // Caller A sees: A2 (expired hold) = AVAILABLE, A3 (B hold) = HOLD, A4 (A hold) = HELD_BY_ME, A5 = BOOKED, A10 ordered after A9 (numeric col order!)
        mockMvc.perform(get("/api/v1/shows/" + showLateId + "/seat-layout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availableSeats").value(2))
                .andExpect(jsonPath("$.statusColor").value("AMBER"))
                .andExpect(jsonPath("$.rows[0]").value("A"))
                .andExpect(jsonPath("$.rows[1]").value("B"))
                .andExpect(jsonPath("$.maxColumns").value(10))
                .andExpect(jsonPath("$.seats[1].label").value("A2"))
                .andExpect(jsonPath("$.seats[1].effectiveStatus").value("AVAILABLE"))
                .andExpect(jsonPath("$.seats[2].label").value("A3"))
                .andExpect(jsonPath("$.seats[2].effectiveStatus").value("HOLD"))
                .andExpect(jsonPath("$.seats[3].label").value("A4"))
                .andExpect(jsonPath("$.seats[3].effectiveStatus").value("HELD_BY_ME"))
                .andExpect(jsonPath("$.seats[4].label").value("A5"))
                .andExpect(jsonPath("$.seats[4].effectiveStatus").value("BOOKED"))
                .andExpect(jsonPath("$.seats[9].label").value("A10"))
                .andExpect(jsonPath("$.seats[10].label").value("B1"));

        // Caller B sees A4 as HOLD (never HELD_BY_ME!), and A3 as HELD_BY_ME
        mockMvc.perform(get("/api/v1/shows/" + showLateId + "/seat-layout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerBToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.seats[2].effectiveStatus").value("HELD_BY_ME"))
                .andExpect(jsonPath("$.seats[3].effectiveStatus").value("HOLD"));

        // Anonymous caller sees HELD_BY_ME nowhere (both A3 & A4 are HOLD)
        mockMvc.perform(get("/api/v1/shows/" + showLateId + "/seat-layout"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.seats[2].effectiveStatus").value("HOLD"))
                .andExpect(jsonPath("$.seats[3].effectiveStatus").value("HOLD"));

        // Invalid Bearer token rejected 401 on public seat-layout
        mockMvc.perform(get("/api/v1/shows/" + showLateId + "/seat-layout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer invalid.jwt.token"))
                .andExpect(status().isUnauthorized());

        // 410 Gone for CANCELLED & past shows; 404 for unknown
        mockMvc.perform(get("/api/v1/shows/" + showCancelledId + "/seat-layout"))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("SHOW_CANCELLED"));
        mockMvc.perform(get("/api/v1/shows/" + showPastId + "/seat-layout"))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("SHOW_ALREADY_STARTED"));
        mockMvc.perform(get("/api/v1/shows/9999999/seat-layout"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SHOW_NOT_FOUND"));

        assertThat(showNextDayId).isPositive();

        // Default cinepulse.show.filling-fast-percent property binds cleanly at 25
        assertThat(appProperties.show().fillingFastPercent()).isEqualTo(25);

        // N+1 guard via Hibernate Statistics
        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        try {
            stats.clear();
            mockMvc.perform(get("/api/v1/shows/movie/" + movieId + "/grouped")
                            .param("cityId", String.valueOf(cityId))
                            .param("date", targetDateStr))
                    .andExpect(status().isOk());
            assertThat(stats.getPrepareStatementCount())
                    .as("Movie grouped shows must execute <= 5 SQL queries regardless of seat/show count")
                    .isLessThanOrEqualTo(5L);

            stats.clear();
            mockMvc.perform(get("/api/v1/shows/theater/" + thCancel + "/grouped")
                            .param("date", targetDateStr))
                    .andExpect(status().isOk());
            assertThat(stats.getPrepareStatementCount())
                    .as("Theater grouped shows must execute <= 3 SQL queries regardless of seat/show count")
                    .isLessThanOrEqualTo(3L);

            stats.clear();
            mockMvc.perform(get("/api/v1/shows/" + showLateId + "/seat-layout")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken))
                    .andExpect(status().isOk());
            assertThat(stats.getPrepareStatementCount())
                    .as("Seat layout must execute <= 2 SQL queries regardless of seat count")
                    .isLessThanOrEqualTo(2L);
        } finally {
            stats.setStatisticsEnabled(false);
        }
    }

    private void createLegalHoldBooking(
            long userId,
            long showId,
            long screenId,
            List<Long> seatIds,
            BigDecimal seatPrice,
            Instant holdExpiresAt
    ) {
        FixtureBuilder fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        List<FixtureBuilder.ShowFixture> unused = List.of();
        assertThat(unused).isEmpty();
        var sorted = seatIds.stream().sorted().toList();
        BigDecimal subtotal = seatPrice.multiply(BigDecimal.valueOf(sorted.size())).setScale(2, java.math.RoundingMode.HALF_UP);
        BigDecimal fee = subtotal.multiply(new BigDecimal("0.10")).setScale(2, java.math.RoundingMode.HALF_UP)
                .min(new BigDecimal("150.00"));
        BigDecimal total = subtotal.add(fee);

        var tx = new org.springframework.transaction.support.TransactionTemplate(
                new org.springframework.jdbc.support.JdbcTransactionManager(APP_DS));
        tx.executeWithoutResult(status -> {
            for (Long seatId : sorted) {
                APP_JDBC.update(
                        "UPDATE public.show_seats SET status = 'HOLD', held_by_user_id = ?, hold_expires_at = ?, version = version + 1 WHERE show_id = ? AND seat_id = ?",
                        userId, Timestamp.from(holdExpiresAt), showId, seatId
                );
            }
            Long bkId = APP_JDBC.queryForObject(
                    """
                    INSERT INTO public.bookings (booking_reference, user_id, show_id, ticket_subtotal, convenience_fee, discount_amount, total_price, status, idempotency_key, hold_expires_at)
                    VALUES (?, ?, ?, ?, ?, 0.00, ?, 'HOLD', ?, ?)
                    RETURNING id
                    """,
                    Long.class,
                    "CP-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(),
                    userId, showId, subtotal, fee, total, UUID.randomUUID(), Timestamp.from(holdExpiresAt)
            );
            for (Long seatId : sorted) {
                Map<String, Object> seatMeta = APP_JDBC.queryForMap(
                        "SELECT s.seat_number, c.name AS cat FROM public.seats s JOIN public.seat_categories c ON c.id = s.seat_category_id WHERE s.id = ? AND s.screen_id = ?",
                        seatId, screenId
                );
                APP_JDBC.update(
                        "INSERT INTO public.booking_seats (booking_id, show_id, seat_id, seat_price, seat_number_snapshot, seat_category_snapshot) VALUES (?, ?, ?, ?, ?, ?)",
                        bkId, showId, seatId, seatPrice, seatMeta.get("seat_number"), seatMeta.get("cat")
                );
            }
            APP_JDBC.update("INSERT INTO public.booking_status_history (booking_id, old_status, new_status, reason) VALUES (?, NULL, 'HOLD', 'Test hold')", bkId);
        });
    }

    private void createLegalConfirmedBooking(
            long userId,
            long showId,
            long screenId,
            List<Long> seatIds,
            BigDecimal seatPrice
    ) {
        var sorted = seatIds.stream().sorted().toList();
        BigDecimal subtotal = seatPrice.multiply(BigDecimal.valueOf(sorted.size())).setScale(2, java.math.RoundingMode.HALF_UP);
        BigDecimal fee = subtotal.multiply(new BigDecimal("0.10")).setScale(2, java.math.RoundingMode.HALF_UP)
                .min(new BigDecimal("150.00"));
        BigDecimal total = subtotal.add(fee);
        Instant exp = Instant.now().plus(10, ChronoUnit.MINUTES);

        var tx = new org.springframework.transaction.support.TransactionTemplate(
                new org.springframework.jdbc.support.JdbcTransactionManager(APP_DS));
        Long bkId = tx.execute(status -> {
            for (Long seatId : sorted) {
                APP_JDBC.update(
                        "UPDATE public.show_seats SET status = 'HOLD', held_by_user_id = ?, hold_expires_at = ?, version = version + 1 WHERE show_id = ? AND seat_id = ?",
                        userId, Timestamp.from(exp), showId, seatId
                );
            }
            Long id = APP_JDBC.queryForObject(
                    """
                    INSERT INTO public.bookings (booking_reference, user_id, show_id, ticket_subtotal, convenience_fee, discount_amount, total_price, status, idempotency_key, hold_expires_at)
                    VALUES (?, ?, ?, ?, ?, 0.00, ?, 'HOLD', ?, ?)
                    RETURNING id
                    """,
                    Long.class,
                    "CP-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(),
                    userId, showId, subtotal, fee, total, UUID.randomUUID(), Timestamp.from(exp)
            );
            for (Long seatId : sorted) {
                Map<String, Object> seatMeta = APP_JDBC.queryForMap(
                        "SELECT s.seat_number, c.name AS cat FROM public.seats s JOIN public.seat_categories c ON c.id = s.seat_category_id WHERE s.id = ? AND s.screen_id = ?",
                        seatId, screenId
                );
                APP_JDBC.update(
                        "INSERT INTO public.booking_seats (booking_id, show_id, seat_id, seat_price, seat_number_snapshot, seat_category_snapshot) VALUES (?, ?, ?, ?, ?, ?)",
                        id, showId, seatId, seatPrice, seatMeta.get("seat_number"), seatMeta.get("cat")
                );
            }
            APP_JDBC.update("INSERT INTO public.booking_status_history (booking_id, old_status, new_status, reason) VALUES (?, NULL, 'HOLD', 'Test hold')", id);
            return id;
        });

        tx.executeWithoutResult(status -> {
            // Global lock order: bookings -> show_seats -> payments
            APP_JDBC.queryForObject("SELECT status FROM public.bookings WHERE id = ? FOR UPDATE", String.class, bkId);
            for (Long seatId : sorted) {
                APP_JDBC.queryForObject("SELECT id FROM public.show_seats WHERE show_id = ? AND seat_id = ? FOR UPDATE",
                        Long.class, showId, seatId);
            }
            Long payId = APP_JDBC.queryForObject(
                    """
                    INSERT INTO public.payments (booking_id, idempotency_key, payment_mode, provider_code, amount, payment_method, payment_status, transaction_ref, paid_at)
                    VALUES (?, ?, 'MOCK', 'MOCK_GATEWAY', ?, 'UPI', 'PENDING', ?, NULL)
                    RETURNING id
                    """,
                    Long.class, bkId, UUID.randomUUID(), total, "TXN-" + UUID.randomUUID().toString().substring(0, 8)
            );
            APP_JDBC.update("UPDATE public.payments SET payment_status = 'SUCCESS', paid_at = NOW() WHERE id = ?", payId);
            APP_JDBC.update("UPDATE public.bookings SET status = 'CONFIRMED', confirmed_at = NOW(), version = version + 1 WHERE id = ?", bkId);
            for (Long seatId : sorted) {
                APP_JDBC.update(
                        "UPDATE public.show_seats SET status = 'BOOKED', held_by_user_id = NULL, hold_expires_at = NULL, version = version + 1 WHERE show_id = ? AND seat_id = ?",
                        showId, seatId
                );
            }
            APP_JDBC.update(
                    "INSERT INTO public.tickets (booking_id, ticket_code, qr_nonce, key_version, qr_token_hash, delivery_mode, status) VALUES (?, ?, ?, 1, ?, 'M_TICKET', 'ACTIVE')",
                    bkId,
                    "TKT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(),
                    "nonce" + UUID.randomUUID().toString().substring(0, 8),
                    UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", "")
            );
            APP_JDBC.update("INSERT INTO public.booking_status_history (booking_id, old_status, new_status, reason) VALUES (?, 'HOLD', 'CONFIRMED', 'Test confirm')", bkId);
        });
    }

    private long createShowApi(long movieId, long screenId, long languageId, long formatId,
                               String startAt, Integer bufferMinutes, String basePrice) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/v1/admin/shows")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createShowJson(movieId, screenId, languageId, formatId, startAt, bufferMinutes, basePrice)))
                .andExpect(status().isCreated())
                .andReturn();
        return jsonMapper.readTree(r.getResponse().getContentAsString()).get("id").asLong();
    }

    private static String createShowJson(long movieId, long screenId, long languageId, long formatId,
                                         String startAt, Integer bufferMinutes, String basePrice) {
        String bufPart = bufferMinutes == null ? "" : "\"bufferMinutes\": " + bufferMinutes + ",";
        return """
                {
                  "movieId": %d,
                  "screenId": %d,
                  "languageId": %d,
                  "formatId": %d,
                  "startAt": "%s",
                  %s
                  "basePrice": %s
                }
                """.formatted(movieId, screenId, languageId, formatId, startAt, bufPart, basePrice);
    }

    private long registerCustomer(String email) {
        String hash = new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, 12).encode("Password123");
        return APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, NULL)",
                Long.class,
                "Show Test User",
                email,
                hash
        );
    }

    private String loginMobileAccessToken(String email) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/v1/mobile/auth/login")
                        .with(req -> { req.setRemoteAddr("10.0.12." + (Math.abs(email.hashCode()) % 200 + 1)); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return jsonMapper.readTree(r.getResponse().getContentAsString()).get("accessToken").asText();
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

    private long createTheater(long cityId, String name, String area, String address, String tz,
                               boolean allowCancel, boolean active) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/v1/admin/theaters")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "cityId": %d,
                                  "name": "%s",
                                  "area": "%s",
                                  "address": "%s",
                                  "timezone": "%s",
                                  "allowsCancellation": %s,
                                  "isActive": %s
                                }
                                """.formatted(cityId, name, area, address, tz, allowCancel, active)))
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

    private long createSeatCategory(String name, String multiplier, int displayOrder) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/v1/admin/seat-categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\",\"defaultMultiplier\":" + multiplier + ",\"displayOrder\":" + displayOrder + "}"))
                .andExpect(status().isCreated()).andReturn();
        return jsonMapper.readTree(r.getResponse().getContentAsString()).get("id").asLong();
    }

    private List<Long> bulkCreateSeats(long screenId, String rowLabel, int colFrom, int colTo, long catId) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/v1/admin/screens/" + screenId + "/seats/bulk")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "rowLabel": "%s",
                                  "colFrom": %d,
                                  "colTo": %d,
                                  "seatCategoryId": %d
                                }
                                """.formatted(rowLabel, colFrom, colTo, catId)))
                .andExpect(status().isCreated()).andReturn();
        JsonNode createdSeats = jsonMapper.readTree(r.getResponse().getContentAsString()).get("createdSeats");
        List<Long> ids = new ArrayList<>();
        for (JsonNode s : createdSeats) {
            ids.add(s.get("id").asLong());
        }
        return ids;
    }

    private long createMovie(String title, LocalDate releaseDate, int durationMinutes,
                             List<Long> genres, List<Long> langs, List<Long> fmts, boolean active) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/v1/admin/movies")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "%s",
                                  "description": "Show test description",
                                  "genreIds": %s,
                                  "languageIds": %s,
                                  "formatIds": %s,
                                  "cast": [{"personName":"Actor One","roleType":"ACTOR","characterName":"Hero"}],
                                  "durationMinutes": %d,
                                  "certification": "UA",
                                  "releaseDate": "%s",
                                  "isActive": %s
                                }
                                """.formatted(
                                title,
                                jsonMapper.writeValueAsString(genres),
                                jsonMapper.writeValueAsString(langs),
                                jsonMapper.writeValueAsString(fmts),
                                durationMinutes,
                                releaseDate,
                                active
                        )))
                .andExpect(status().isCreated()).andReturn();
        return jsonMapper.readTree(r.getResponse().getContentAsString()).get("id").asLong();
    }
}
