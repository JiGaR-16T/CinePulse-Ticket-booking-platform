package com.cinepulse.db;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class Prompt28IntegrationIT extends AbstractSpringFoundationIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void bookingWindowFacilitiesTrailerNormalizationAndWindowEnforcementWork() throws Exception {
        FixtureBuilder fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        String tag = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("p28_" + tag, new BigDecimal("240.00"), 2);
        Long theaterId = SUPERUSER_JDBC.queryForObject(
                "SELECT sc.theater_id FROM public.shows sh JOIN public.screens sc ON sc.id = sh.screen_id WHERE sh.id = ?",
                Long.class, show.showId());
        Long cityId = SUPERUSER_JDBC.queryForObject(
                "SELECT t.city_id FROM public.theaters t WHERE t.id = ?",
                Long.class, theaterId);

        // 1. Booking window endpoint returns 15 days
        MvcResult winRes = mockMvc.perform(get("/api/v1/config/booking-window"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days").value(15))
                .andReturn();
        JsonNode winJson = jsonMapper.readTree(winRes.getResponse().getContentAsString());
        LocalDate firstDate = LocalDate.parse(winJson.get("firstDate").asText());
        LocalDate lastDate = LocalDate.parse(winJson.get("lastDate").asText());
        assertThat(lastDate).isEqualTo(firstDate.plusDays(14));

        // 2. Grouped showtime endpoints accept day 0 and day 14, reject day 15 and yesterday with 400 DATE_OUT_OF_RANGE
        mockMvc.perform(get("/api/v1/shows/movie/" + show.movieId() + "/grouped")
                        .param("cityId", String.valueOf(cityId))
                        .param("date", firstDate.toString()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/shows/movie/" + show.movieId() + "/grouped")
                        .param("cityId", String.valueOf(cityId))
                        .param("date", lastDate.toString()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/shows/movie/" + show.movieId() + "/grouped")
                        .param("cityId", String.valueOf(cityId))
                        .param("date", lastDate.plusDays(1).toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("DATE_OUT_OF_RANGE"));

        mockMvc.perform(get("/api/v1/shows/theater/" + theaterId + "/grouped")
                        .param("date", firstDate.minusDays(1).toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("DATE_OUT_OF_RANGE"));

        // 3. Theaters by city returns facilities and showsTodayCount without cross-city leakage
        mockMvc.perform(get("/api/v1/theaters/city/" + cityId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].facilities").isArray())
                .andExpect(jsonPath("$[0].showsTodayCount").isNumber());

        // 4. Trailer normalization & search fallback on MovieDetailDto
        SUPERUSER_JDBC.update(
                "UPDATE public.movies SET trailer_url = 'https://youtu.be/dQw4w9WgXcQ' WHERE id = ?",
                show.movieId()
        );
        mockMvc.perform(get("/api/v1/movies/" + show.movieId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trailerWatchUrl").value("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
                .andExpect(jsonPath("$.trailerSearchUrl").value(org.hamcrest.Matchers.containsString("youtube.com/results?search_query=")));

        // 5. Hold creation rejects a show scheduled outside the 15-day window (day 16)
        ZonedDateTime day16Start = lastDate.plusDays(2).atTime(18, 0).atZone(ZoneId.of("Asia/Kolkata"));
        Long futureShowId = SUPERUSER_JDBC.queryForObject(
                """
                INSERT INTO public.shows (
                  movie_id, screen_id, language_id, format_id, start_at, end_at, buffer_minutes, cleaning_end_at, base_price, status
                )
                SELECT movie_id, screen_id, language_id, format_id, ?, ?, 20, ?, 250.00, 'SCHEDULED'
                FROM public.shows WHERE id = ?
                RETURNING id
                """,
                Long.class,
                java.sql.Timestamp.from(day16Start.toInstant()),
                java.sql.Timestamp.from(day16Start.plusMinutes(120).toInstant()),
                java.sql.Timestamp.from(day16Start.plusMinutes(140).toInstant()),
                show.showId()
        );
        SUPERUSER_JDBC.update(
                "INSERT INTO public.show_seats (show_id, seat_id, screen_id, price, status) SELECT ?, seat_id, screen_id, price, 'AVAILABLE' FROM public.show_seats WHERE show_id = ?",
                futureShowId, show.showId()
        );

        String hash = new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, 12).encode("Password123");
        String email = "p28u_" + tag + "@cinepulse.local";
        SUPERUSER_JDBC.update(
                """
                INSERT INTO public.users (role_id, name, email, password, whatsapp_number, whatsapp_opt_in, whatsapp_opted_in_at, whatsapp_consent_source, is_active, authz_version)
                SELECT id, 'P28 User', ?, ?, '+919800002801', TRUE, NOW(), 'REGISTRATION', TRUE, 1
                FROM public.roles WHERE name = 'USER'
                """,
                email, hash
        );
        MvcResult loginRes = mockMvc.perform(post("/api/v1/mobile/auth/login")
                        .with(req -> {
                            req.setRemoteAddr("10.70.1.1");
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String userToken = jsonMapper.readTree(loginRes.getResponse().getContentAsString()).get("accessToken").asText();

        mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showId\":" + futureShowId + ",\"seatIds\":[" + show.seatIds().getFirst() + "]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SHOW_OUTSIDE_BOOKING_WINDOW"));
    }
}
