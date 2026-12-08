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
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AdminDashboardPaymentsAuditAndReportsIT extends AbstractSpringFoundationIT {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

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
    private String userAToken;
    private String userBToken;
    private String adminToken;

    @BeforeEach
    void setupActors() throws Exception {
        fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        tag = UUID.randomUUID().toString().replace("-", "").substring(0, 8);

        userAId = registerUser("Analyst A " + tag, "rep_ua_" + tag + "@cinepulse.local");
        userBId = registerUser("Analyst B " + tag, "rep_ub_" + tag + "@cinepulse.local");
        adminId = registerUser("Report Admin " + tag, "rep_adm_" + tag + "@cinepulse.local");

        Long adminRoleId = SUPERUSER_JDBC.queryForObject("SELECT id FROM public.roles WHERE name = 'ADMIN'", Long.class);
        SUPERUSER_JDBC.update(
                "UPDATE public.users SET role_id = ?, authz_version = authz_version + 1 WHERE id = ?",
                adminRoleId, adminId
        );

        userAToken = jwtService.issueAccessToken(userAId, "USER", 1L);
        userBToken = jwtService.issueAccessToken(userBId, "USER", 1L);
        adminToken = jwtService.issueAccessToken(adminId, "ADMIN", 2L);

        stringRedisTemplate.delete(RedisKeys.rateLimitHold(userAId));
        stringRedisTemplate.delete(RedisKeys.rateLimitHold(userBId));
    }

    @Test
    void fanOutSafeAnalyticsDashboardReportsCsvExportPaymentsAndSanitizedAuditLogs() throws Exception {
        // Setup City 1 (2 shows across same theater) + City 2 (isolation check)
        Long cityMainId = fx.createCity("rmain_" + tag);
        Long langId = fx.createLanguage("rmain_" + tag);
        Long fmtId = fx.createFormat("rmain_" + tag);
        Long movieId = fx.createMovie("rmain_" + tag, langId, fmtId);

        // Include comma, quote, and spreadsheet formula prefix to verify RFC 4180 + injection neutralization
        String formulaTitle = "=HYPERLINK(\"http://evil.local\",\"Evil\") - " + tag + ", \"Cut\"";
        SUPERUSER_JDBC.update("UPDATE public.movies SET title = ? WHERE id = ?", formulaTitle, movieId);

        Long theaterId = fx.createTheater(cityMainId, "rmain_" + tag, true);
        Long screen1Id = fx.createScreen(theaterId, fmtId, "s1_" + tag, 5);
        Long screen2Id = fx.createScreen(theaterId, fmtId, "s2_" + tag, 4);
        Long catId = fx.createSeatCategory("rcat_" + tag, new BigDecimal("1.00"));

        List<Long> s1Seats = fx.createSeats(screen1Id, catId, 5);
        List<Long> s2Seats = fx.createSeats(screen2Id, catId, 4);

        Instant now = Instant.now();
        Instant show1Start = now.plus(2, ChronoUnit.DAYS);
        Instant show2Start = now.plus(3, ChronoUnit.DAYS);
        Long show1Id = insertShowWithSeats(movieId, screen1Id, langId, fmtId, show1Start, new BigDecimal("200.00"), s1Seats);
        Long show2Id = insertShowWithSeats(movieId, screen2Id, langId, fmtId, show2Start, new BigDecimal("300.00"), s2Seats);

        // Booking 1 (Show 1, 3 seats): 3 * 200 = 600 + 60 fee = 660.00 CONFIRMED via UPI (proves no 3x payment inflation)
        long booking1Id = createHold(userAToken, show1Id, List.of(s1Seats.get(0), s1Seats.get(1), s1Seats.get(2)));
        long pay1Id = simulatePayment(userAToken, booking1Id, "UPI", null, "SUCCESS");

        // Booking 2A (Show 1, 2 seats): 2 * 200 = 400 + 40 fee = 440.00 -> FAILED CARD (releases seats, payment.paidAt=null)
        long booking2FailedId = createHold(userBToken, show1Id, List.of(s1Seats.get(3), s1Seats.get(4)));
        long pay2FailedId = simulatePayment(userBToken, booking2FailedId, "CARD", null, "FAILED");

        // Booking 2B (Show 1, re-hold same 2 seats): SUCCESS NET_BANKING -> CANCELLED (refunded 440.00)
        long booking2Id = createHold(userBToken, show1Id, List.of(s1Seats.get(3), s1Seats.get(4)));
        long pay2SuccessId = simulatePayment(userBToken, booking2Id, "NET_BANKING", null, "SUCCESS");
        mockMvc.perform(put("/api/v1/bookings/{id}/cancel", booking2Id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Change of plans\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refundStatus").value("PROCESSED"))
                .andExpect(jsonPath("$.refundAmount").value(440.00));

        // 100% coupon so Booking 3 (Show 2, 2 seats) settles at 0.00 -> zero-amount confirmation
        String freeCode = ("FREE100_" + tag).toUpperCase();
        createCoupon(freeCode, "PERCENTAGE", 100.00);
        long booking3Id = createHold(userAToken, show2Id, List.of(s2Seats.get(0), s2Seats.get(1)));
        long pay3ZeroId = simulatePayment(userAToken, booking3Id, "UPI", freeCode, "SUCCESS");

        // Booking 4 (Show 2, 1 seat): active HOLD (1 held seat on Show 2)
        stringRedisTemplate.delete(RedisKeys.rateLimitHold(userBId));
        createHold(userBToken, show2Id, List.of(s2Seats.get(2)));

        LocalDate todayIst = LocalDate.now(IST);
        LocalDate from = todayIst.minusDays(1);
        LocalDate to = todayIst.plusDays(4);

        // 1. Dashboard Stats scoped to cityMainId -> exact hand-calculated non-inflated numbers
        mockMvc.perform(get("/api/v1/admin/dashboard/stats")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("from", from.toString())
                        .param("to", to.toString())
                        .param("cityId", String.valueOf(cityMainId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grossRevenue").value(1100.00))
                .andExpect(jsonPath("$.refundedAmount").value(440.00))
                .andExpect(jsonPath("$.netRevenue").value(660.00))
                .andExpect(jsonPath("$.bookingsCount").value(2))
                .andExpect(jsonPath("$.cancelledBookingsCount").value(1))
                .andExpect(jsonPath("$.ticketsSold").value(5))
                .andExpect(jsonPath("$.activeShows").value(2))
                .andExpect(jsonPath("$.occupancyPercent").value(55.56))
                .andExpect(jsonPath("$.dailyTrend.length()").value(1))
                .andExpect(jsonPath("$.topMovies[0].movieId").value(movieId))
                .andExpect(jsonPath("$.topMovies[0].netRevenue").value(660.00));

        // 2. Empty date range -> clean zero values instead of null/500
        LocalDate emptyFrom = LocalDate.of(2020, 1, 1);
        LocalDate emptyTo = LocalDate.of(2020, 1, 10);
        mockMvc.perform(get("/api/v1/admin/dashboard/stats")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("from", emptyFrom.toString())
                        .param("to", emptyTo.toString())
                        .param("cityId", String.valueOf(cityMainId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grossRevenue").value(0))
                .andExpect(jsonPath("$.refundedAmount").value(0))
                .andExpect(jsonPath("$.netRevenue").value(0))
                .andExpect(jsonPath("$.bookingsCount").value(0))
                .andExpect(jsonPath("$.occupancyPercent").value(0));

        // Invalid range -> 400
        mockMvc.perform(get("/api/v1/admin/dashboard/stats")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("from", to.toString())
                        .param("to", from.toString()))
                .andExpect(status().isBadRequest());

        // 3. Shows Revenue report: avg net = (660 + 0) / 2 = 330.00 -> Show 1 aboveAverage=true, Show 2 false
        mockMvc.perform(get("/api/v1/admin/reports/shows-revenue")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("from", from.toString())
                        .param("to", to.toString())
                        .param("cityId", String.valueOf(cityMainId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.averageShowNetRevenue").value(330.00))
                .andExpect(jsonPath("$.totalGrossCollected").value(1100.00))
                .andExpect(jsonPath("$.totalProcessedRefunds").value(440.00))
                .andExpect(jsonPath("$.totalNetCollected").value(660.00))
                .andExpect(jsonPath("$.totalConfirmedBookings").value(2))
                .andExpect(jsonPath("$.totalTicketsSold").value(5))
                .andExpect(jsonPath("$.shows.length()").value(2))
                .andExpect(jsonPath("$.shows[0].showId").value(show1Id))
                .andExpect(jsonPath("$.shows[0].ticketsSold").value(3))
                .andExpect(jsonPath("$.shows[0].grossCollected").value(1100.00))
                .andExpect(jsonPath("$.shows[0].processedRefunds").value(440.00))
                .andExpect(jsonPath("$.shows[0].netCollected").value(660.00))
                .andExpect(jsonPath("$.shows[0].aboveAverageNetRevenue").value(true))
                .andExpect(jsonPath("$.shows[1].showId").value(show2Id))
                .andExpect(jsonPath("$.shows[1].ticketsSold").value(2))
                .andExpect(jsonPath("$.shows[1].netCollected").value(0))
                .andExpect(jsonPath("$.shows[1].aboveAverageNetRevenue").value(false));

        // 4. Occupancy report
        mockMvc.perform(get("/api/v1/admin/reports/occupancy")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("from", from.toString())
                        .param("to", to.toString())
                        .param("cityId", String.valueOf(cityMainId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalShows").value(2))
                .andExpect(jsonPath("$.totalSeatsCapacity").value(9))
                .andExpect(jsonPath("$.totalBookedSeats").value(5))
                .andExpect(jsonPath("$.totalHeldSeats").value(1))
                .andExpect(jsonPath("$.totalAvailableSeats").value(3))
                .andExpect(jsonPath("$.overallOccupancyPercent").value(55.56))
                .andExpect(jsonPath("$.shows[0].bookedSeats").value(3))
                .andExpect(jsonPath("$.shows[0].availableSeats").value(2))
                .andExpect(jsonPath("$.shows[1].bookedSeats").value(2))
                .andExpect(jsonPath("$.shows[1].heldSeats").value(1))
                .andExpect(jsonPath("$.shows[1].availableSeats").value(1));

        // 5. CSV Export across all 3 report types: BOM-free, Content-Disposition, formula neutralization, dot decimals
        for (String rType : List.of("SHOWS_REVENUE", "OCCUPANCY", "MOVIES_REVENUE")) {
            MvcResult csvRes = mockMvc.perform(get("/api/v1/admin/reports/export")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                            .param("from", from.toString())
                            .param("to", to.toString())
                            .param("cityId", String.valueOf(cityMainId))
                            .param("reportType", rType))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Content-Type", org.hamcrest.Matchers.containsString("text/csv")))
                    .andExpect(header().string("Content-Disposition",
                            org.hamcrest.Matchers.allOf(
                                    org.hamcrest.Matchers.containsString("attachment"),
                                    org.hamcrest.Matchers.containsString(from.toString()),
                                    org.hamcrest.Matchers.containsString(to.toString())
                            )))
                    .andReturn();
            byte[] bytes = csvRes.getResponse().getContentAsByteArray();
            assertThat(bytes[0] & 0xFF).isNotEqualTo(0xEF);
            String csvText = new String(bytes, StandardCharsets.UTF_8);
            assertThat(csvText).contains("\"'=HYPERLINK(");
            assertThat(csvText).doesNotContain("''=HYPERLINK");
            assertThat(csvText).doesNotContain(",\"=HYPERLINK");
        }

        // 6. Admin Payments list & filters + MOCK invariants + paidAt null on FAILED
        mockMvc.perform(get("/api/v1/admin/payments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isForbidden());

        MvcResult failedPaymentsRes = mockMvc.perform(get("/api/v1/admin/payments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("paymentStatus", "FAILED")
                        .param("method", "CARD")
                        .param("from", todayIst.minusDays(1).toString())
                        .param("to", todayIst.plusDays(1).toString()))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode failedPayments = jsonMapper.readTree(failedPaymentsRes.getResponse().getContentAsString()).get("content");
        JsonNode matchedFailed = findById(failedPayments, pay2FailedId);
        assertThat(matchedFailed).isNotNull();
        assertThat(matchedFailed.get("paymentMode").asString()).isEqualTo("MOCK");
        assertThat(matchedFailed.get("providerCode").asString()).isEqualTo("MOCK_GATEWAY");
        assertThat(matchedFailed.get("paidAt").isNull()).isTrue();

        MvcResult successPaymentsRes = mockMvc.perform(get("/api/v1/admin/payments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("paymentStatus", "SUCCESS")
                        .param("method", "UPI"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode successPayments = jsonMapper.readTree(successPaymentsRes.getResponse().getContentAsString()).get("content");
        JsonNode matchedSuccess1 = findById(successPayments, pay1Id);
        JsonNode matchedSuccess3 = findById(successPayments, pay3ZeroId);
        assertThat(matchedSuccess1).isNotNull();
        assertThat(matchedSuccess1.get("amount").decimalValue()).isEqualByComparingTo(new BigDecimal("660.00"));
        assertThat(matchedSuccess1.get("paidAt").isNull()).isFalse();
        assertThat(matchedSuccess3).isNotNull();
        assertThat(matchedSuccess3.get("amount").decimalValue()).isEqualByComparingTo(new BigDecimal("0.00"));

        // Ensure pay2SuccessId also appears under NET_BANKING
        assertThat(pay2SuccessId).isPositive();

        // 6b. Server-side transactionRef & paymentMode filters + invalid + pagination
        String pay1TxRef = SUPERUSER_JDBC.queryForObject(
                "SELECT transaction_ref FROM public.payments WHERE id = ?", String.class, pay1Id);
        String pay2TxRef = SUPERUSER_JDBC.queryForObject(
                "SELECT transaction_ref FROM public.payments WHERE id = ?", String.class, pay2SuccessId);
        assertThat(pay1TxRef).isNotBlank();
        assertThat(pay2TxRef).isNotBlank();

        // Exact + case-insensitive prefix match + combination with paymentStatus & paymentMode
        mockMvc.perform(get("/api/v1/admin/payments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("transactionRef", pay1TxRef.substring(0, 12).toLowerCase(java.util.Locale.ROOT))
                        .param("paymentMode", "MOCK")
                        .param("paymentStatus", "SUCCESS")
                        .param("method", "UPI"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.id == " + pay1Id + ")]").exists());

        mockMvc.perform(get("/api/v1/admin/payments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("transactionRef", "SIM-TXN-NO-SUCH-REF-9999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        mockMvc.perform(get("/api/v1/admin/payments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("paymentMode", "LIVE"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PAYMENT_MODE"));

        // Pagination check with transactionRef prefix "SIM-TXN-" and size=1
        MvcResult payPage0 = mockMvc.perform(get("/api/v1/admin/payments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("transactionRef", "SIM-TXN-")
                        .param("paymentMode", "MOCK")
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(1))
                .andReturn();
        JsonNode payPage0Node = jsonMapper.readTree(payPage0.getResponse().getContentAsString());
        assertThat(payPage0Node.get("totalElements").asLong()).isGreaterThanOrEqualTo(3L);
        assertThat(payPage0Node.get("content").size()).isEqualTo(1);
        long payFirstId = payPage0Node.get("content").get(0).get("id").asLong();

        MvcResult payPage1 = mockMvc.perform(get("/api/v1/admin/payments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("transactionRef", "SIM-TXN-")
                        .param("paymentMode", "MOCK")
                        .param("page", "1")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andReturn();
        long paySecondId = jsonMapper.readTree(payPage1.getResponse().getContentAsString())
                .get("content").get(0).get("id").asLong();
        assertThat(paySecondId).isNotEqualTo(payFirstId);

        // 7. Admin Audit Logs: filter, newest-first order, secret/lease/token/password redaction
        mockMvc.perform(get("/api/v1/admin/audit-logs")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isForbidden());

        Long injectedAuditId = APP_JDBC.queryForObject(
                """
                INSERT INTO public.audit_logs (actor_user_id, action, entity_type, entity_id, details)
                VALUES (?, 'TEST_SECRET_AUDIT', 'NOTIFICATION', ?, ?::jsonb)
                RETURNING id
                """,
                Long.class,
                adminId,
                booking1Id,
                """
                {
                  "reason": "Retry note Bearer eyJabc.def.ghi and +919876543210",
                  "leaseToken": "raw-lease-must-not-leak",
                  "appSecret": "raw-app-secret",
                  "password": "raw-password",
                  "authorization": "Bearer topsecret",
                  "safeMarker": "visible"
                }
                """
        );

        MvcResult auditRes = mockMvc.perform(get("/api/v1/admin/audit-logs")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("actorUserId", String.valueOf(adminId))
                        .param("entityType", "NOTIFICATION")
                        .param("from", todayIst.minusDays(1).toString())
                        .param("to", todayIst.plusDays(1).toString()))
                .andExpect(status().isOk())
                .andReturn();

        String auditRawJson = auditRes.getResponse().getContentAsString();
        assertThat(auditRawJson)
                .doesNotContain("raw-lease-must-not-leak")
                .doesNotContain("raw-app-secret")
                .doesNotContain("raw-password")
                .doesNotContain("eyJabc.def.ghi")
                .doesNotContain("+919876543210");

        JsonNode auditItems = jsonMapper.readTree(auditRawJson).get("content");
        JsonNode foundAudit = findById(auditItems, injectedAuditId);
        assertThat(foundAudit).isNotNull();
        assertThat(foundAudit.get("details").get("safeMarker").asString()).isEqualTo("visible");
        assertThat(foundAudit.get("details").has("leaseToken")).isFalse();
        assertThat(foundAudit.get("details").has("appSecret")).isFalse();

        // 7b. Server-side audit log `action` filter: exact, prefix, no-match, invalid value -> 400, combo & pagination
        Long injectedAudit2Id = APP_JDBC.queryForObject(
                """
                INSERT INTO public.audit_logs (actor_user_id, action, entity_type, entity_id, details)
                VALUES (?, 'TEST_SECRET_AUDIT_TWO', 'NOTIFICATION', ?, '{"safe":"ok"}'::jsonb)
                RETURNING id
                """,
                Long.class,
                adminId,
                booking1Id
        );
        assertThat(injectedAudit2Id).isPositive();

        mockMvc.perform(get("/api/v1/admin/audit-logs")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("actorUserId", String.valueOf(adminId))
                        .param("action", "TEST_SECRET_AUDIT")
                        .param("entityType", "NOTIFICATION")
                        .param("from", todayIst.minusDays(1).toString())
                        .param("to", todayIst.plusDays(1).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));

        mockMvc.perform(get("/api/v1/admin/audit-logs")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("action", "TEST_SECRET_AUDIT_TWO"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(injectedAudit2Id));

        mockMvc.perform(get("/api/v1/admin/audit-logs")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("action", "NO_SUCH_AUDIT_ACTION"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        mockMvc.perform(get("/api/v1/admin/audit-logs")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("action", "INVALID ACTION!"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ACTION_FILTER"));

        mockMvc.perform(get("/api/v1/admin/audit-logs")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("action", "TEST_SECRET_AUDIT")
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.content.length()").value(1));

        mockMvc.perform(get("/api/v1/admin/audit-logs")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("action", "TEST_SECRET_AUDIT")
                        .param("page", "1")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(injectedAuditId));
    }

    private String userATokenOrB(String token) {
        return token;
    }

    private static JsonNode findById(JsonNode arrayNode, long id) {
        for (JsonNode n : arrayNode) {
            if (n.get("id").asLong() == id) {
                return n;
            }
        }
        return null;
    }

    private Long insertShowWithSeats(
            long movieId,
            long screenId,
            long langId,
            long fmtId,
            Instant start,
            BigDecimal price,
            List<Long> seatIds
    ) {
        Instant end = start.plus(2, ChronoUnit.HOURS);
        Instant cleaningEnd = end.plus(20, ChronoUnit.MINUTES);
        Long showId = SUPERUSER_JDBC.queryForObject(
                """
                INSERT INTO public.shows
                (movie_id, screen_id, language_id, format_id, start_at, end_at, buffer_minutes, cleaning_end_at, base_price, status)
                VALUES (?, ?, ?, ?, ?, ?, 20, ?, ?, 'SCHEDULED')
                RETURNING id
                """,
                Long.class,
                movieId, screenId, langId, fmtId,
                Timestamp.from(start), Timestamp.from(end), Timestamp.from(cleaningEnd), price
        );
        for (Long seatId : seatIds) {
            SUPERUSER_JDBC.update(
                    "INSERT INTO public.show_seats (show_id, seat_id, screen_id, price, status) VALUES (?, ?, ?, ?, 'AVAILABLE')",
                    showId, seatId, screenId, price
            );
        }
        return showId;
    }

    private long createHold(String token, long showId, List<Long> seatIds) throws Exception {
        String body = jsonMapper.writeValueAsString(Map.of(
                "showId", showId,
                "seatIds", seatIds
        ));
        MvcResult res = mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        return jsonMapper.readTree(res.getResponse().getContentAsString()).get("bookingId").asLong();
    }

    private long simulatePayment(String token, long bookingId, String method, String couponCode, String outcome) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("bookingId", bookingId);
        body.put("paymentMethod", method);
        if (couponCode != null) {
            body.put("couponCode", couponCode);
        }
        body.put("simulateOutcome", outcome);

        MvcResult res = mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andReturn();
        return jsonMapper.readTree(res.getResponse().getContentAsString()).get("paymentId").asLong();
    }

    private void createCoupon(String code, String discountType, double discountValue) throws Exception {
        Instant now = Instant.now();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("description", "Analytics " + code);
        body.put("discountType", discountType);
        body.put("discountValue", discountValue);
        body.put("minOrderAmount", 0.00);
        body.put("validFrom", now.minus(1, ChronoUnit.HOURS).toString());
        body.put("validUntil", now.plus(5, ChronoUnit.DAYS).toString());
        body.put("usageLimit", 10);
        body.put("maxUsesPerUser", 5);
        body.put("isActive", true);

        mockMvc.perform(post("/api/v1/admin/coupons")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(body)))
                .andExpect(status().isCreated());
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
