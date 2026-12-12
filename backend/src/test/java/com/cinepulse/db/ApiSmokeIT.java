package com.cinepulse.db;

import com.cinepulse.auth.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ApiSmokeIT extends AbstractDevSeedIT {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private JwtService jwtService;

    @Test
    void seededDatabaseServesFullCustomerAndAdminApiSmokeFlows() throws Exception {
        long aaravId = DEV_APP_JDBC.queryForObject(
                "SELECT id FROM public.users WHERE email = 'aarav@cinepulse.local'",
                Long.class
        );
        long adminId = DEV_APP_JDBC.queryForObject(
                "SELECT id FROM public.users WHERE email = 'admin@cinepulse.local'",
                Long.class
        );
        String aaravToken = jwtService.issueAccessToken(aaravId, "USER", 1L);
        String adminToken = jwtService.issueAccessToken(adminId, "ADMIN", 1L);

        // 1. Public cities, movies, Mumbai theatres
        mockMvc.perform(get("/api/v1/cities"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(14));

        Long mumbaiId = DEV_APP_JDBC.queryForObject(
                "SELECT id FROM public.cities WHERE name = 'Mumbai' AND state = 'Maharashtra'",
                Long.class
        );

        mockMvc.perform(get("/api/v1/movies/filter")
                        .param("cityId", String.valueOf(mumbaiId))
                        .param("status", "NOW_SHOWING")
                        .param("size", "12"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(30));

        mockMvc.perform(get("/api/v1/theaters/city/{cityId}", mumbaiId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(10));

        // 2. Grouped showtimes for a seeded movie scheduled today (with midnight-wrap safety fallback)
        LocalDate todayIst = LocalDate.now(IST);
        var scheduledShow = DEV_APP_JDBC.queryForMap(
                """
                SELECT sh.id AS show_id, sh.movie_id AS movie_id,
                       (sh.start_at AT TIME ZONE t.timezone)::date AS show_date
                FROM public.shows sh
                INNER JOIN public.screens sc ON sc.id = sh.screen_id
                INNER JOIN public.theaters t ON t.id = sc.theater_id
                WHERE t.city_id = ?
                  AND sh.start_at > NOW()
                  AND (sh.start_at AT TIME ZONE t.timezone)::date IN (?, ?)
                ORDER BY sh.start_at ASC
                LIMIT 1
                """,
                mumbaiId, todayIst, todayIst.plusDays(1)
        );
        long movieId = ((Number) scheduledShow.get("movie_id")).longValue();
        long showId = ((Number) scheduledShow.get("show_id")).longValue();
        String showDate = scheduledShow.get("show_date").toString();

        mockMvc.perform(get("/api/v1/shows/movie/{movieId}/grouped", movieId)
                        .param("cityId", String.valueOf(mumbaiId))
                        .param("date", showDate))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].shows[0].showId").exists());

        // 3. Seat layout returns 96 seats and 4 tiers
        mockMvc.perform(get("/api/v1/shows/{showId}/seat-layout", showId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.seats.length()").value(96))
                .andExpect(jsonPath("$.tiers.length()").value(4));

        // 4. Customer booking history tabs for Aarav (UPCOMING vs CANCELLED_AND_FAILED)
        MvcResult upcomingRes = mockMvc.perform(get("/api/v1/bookings/user/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aaravToken)
                        .param("tab", "UPCOMING")
                        .param("page", "0")
                        .param("size", "20"))
                .andExpect(status().isOk())
                .andReturn();
        List<String> upcomingRefs = extractRefs(jsonMapper.readTree(upcomingRes.getResponse().getContentAsString()));
        assertThat(upcomingRefs).contains("CP-DEMO-CONF-A01", "CP-DEMO-CONF-B02", "CP-DEMO-ZERO-E01");

        MvcResult histRes = mockMvc.perform(get("/api/v1/bookings/user/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aaravToken)
                        .param("tab", "CANCELLED_AND_FAILED")
                        .param("page", "0")
                        .param("size", "20"))
                .andExpect(status().isOk())
                .andReturn();
        List<String> histRefs = extractRefs(jsonMapper.readTree(histRes.getResponse().getContentAsString()));
        assertThat(histRefs).contains(
                "CP-DEMO-FAIL-C01",
                "CP-DEMO-CANC-C02",
                "CP-DEMO-TOUT-C03",
                "CP-DEMO-VOID-D01",
                "CP-DEMO-EXPD-F01"
        );

        // 5. Notifications for booking A include IN_APP + WHATSAPP MOCK preview
        long bookingAId = DEV_APP_JDBC.queryForObject(
                "SELECT id FROM public.bookings WHERE booking_reference = 'CP-DEMO-CONF-A01'",
                Long.class
        );
        MvcResult notifRes = mockMvc.perform(get("/api/v1/notifications/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aaravToken)
                        .param("bookingId", String.valueOf(bookingAId)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode notifItems = jsonMapper.readTree(notifRes.getResponse().getContentAsString()).get("content");
        List<String> channelsAndModes = new ArrayList<>();
        for (JsonNode n : notifItems) {
            channelsAndModes.add(n.get("channel").asString() + ":" + n.get("deliveryMode").asString() + ":" + n.get("status").asString());
        }
        assertThat(channelsAndModes).contains(
                "IN_APP:MOCK:DELIVERED",
                "WHATSAPP:MOCK:MOCK_GENERATED"
        );

        // 6. Admin dashboard stats return non-zero metrics & admin notifications monitor shows sample rows
        MvcResult dashRes = mockMvc.perform(get("/api/v1/admin/dashboard/stats")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("from", todayIst.minusDays(1).toString())
                        .param("to", todayIst.plusDays(6).toString()))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode dash = jsonMapper.readTree(dashRes.getResponse().getContentAsString());
        assertThat(dash.get("grossRevenue").decimalValue()).isGreaterThan(BigDecimal.ZERO);
        assertThat(dash.get("refundedAmount").decimalValue()).isGreaterThan(BigDecimal.ZERO);
        assertThat(dash.get("bookingsCount").asLong()).isGreaterThanOrEqualTo(3);

        MvcResult adminNotifRes = mockMvc.perform(get("/api/v1/admin/notifications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("deliveryMode", "TEST"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode monitorItems = jsonMapper.readTree(adminNotifRes.getResponse().getContentAsString())
                .get("notifications").get("content");
        List<String> monitorStatuses = new ArrayList<>();
        for (JsonNode item : monitorItems) {
            monitorStatuses.add(item.get("status").asString());
        }
        assertThat(monitorStatuses).contains("SENT", "FAILED", "DELIVERY_UNKNOWN", "SKIPPED_NO_CONSENT");
    }

    private static List<String> extractRefs(JsonNode pageNode) {
        List<String> refs = new ArrayList<>();
        for (JsonNode item : pageNode.get("content")) {
            refs.add(item.get("bookingReference").asString());
        }
        return refs;
    }
}
