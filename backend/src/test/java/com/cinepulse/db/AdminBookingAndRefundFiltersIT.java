package com.cinepulse.db;

import com.cinepulse.auth.JwtService;
import com.cinepulse.common.RedisKeys;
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
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AdminBookingAndRefundFiltersIT extends AbstractSpringFoundationIT {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private FixtureBuilder fx;
    private String tag;
    private String userToken;
    private String adminToken;

    @BeforeEach
    void setupActors() throws Exception {
        fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        tag = UUID.randomUUID().toString().replace("-", "").substring(0, 8);

        long userId = registerUser("Filter User " + tag, "flt_u_" + tag + "@cinepulse.local");
        long adminId = registerUser("Filter Admin " + tag, "flt_a_" + tag + "@cinepulse.local");

        Long adminRoleId = SUPERUSER_JDBC.queryForObject("SELECT id FROM public.roles WHERE name = 'ADMIN'", Long.class);
        SUPERUSER_JDBC.update(
                "UPDATE public.users SET role_id = ?, authz_version = authz_version + 1 WHERE id = ?",
                adminRoleId, adminId
        );

        userToken = jwtService.issueAccessToken(userId, "USER", 1L);
        adminToken = jwtService.issueAccessToken(adminId, "ADMIN", 2L);
        stringRedisTemplate.delete(RedisKeys.rateLimitHold(userId));
    }

    @Test
    void adminBookingsDateFiltersAndAdminRefundsRefAndModeFiltersWorkWithBoundedQueries() throws Exception {
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("flt_" + tag, new BigDecimal("200.00"), 2);

        long bkTodayId = createAndPay(show.showId(), show.seatIds().get(0));

        // Insert historical confirmed booking strictly 5 days back through legal transitions (immutable created_at)
        LocalDate todayIst = LocalDate.now(IST);
        Instant fiveDaysAgo = todayIst.minusDays(5).atTime(12, 0).atZone(IST).toInstant();
        long oldUserId = APP_JDBC.queryForObject(
                "SELECT id FROM public.users WHERE email = ?", Long.class, "flt_u_" + tag + "@cinepulse.local");
        TransactionTemplate tx = new TransactionTemplate(
                new DataSourceTransactionManager(Objects.requireNonNull(SUPERUSER_JDBC.getDataSource())));
        long bkOldId = Objects.requireNonNull(tx.execute(status -> {
            long id = Objects.requireNonNull(SUPERUSER_JDBC.queryForObject(
                    """
                    INSERT INTO public.bookings (
                        booking_reference, user_id, show_id, ticket_subtotal, convenience_fee,
                        discount_amount, total_price, status, idempotency_key, hold_expires_at, created_at
                    ) VALUES (?, ?, ?, 200.00, 20.00, 0.00, 220.00, 'HOLD', ?, ?, ?)
                    RETURNING id
                    """,
                    Long.class,
                    "CP-OLD-" + tag.toUpperCase(), oldUserId, show.showId(), UUID.randomUUID(),
                    Timestamp.from(Instant.now().plusSeconds(600)), Timestamp.from(fiveDaysAgo)
            ));
            SUPERUSER_JDBC.update(
                    "INSERT INTO public.booking_seats (booking_id, show_id, seat_id, seat_price, seat_number_snapshot, seat_category_snapshot) VALUES (?, ?, ?, 200.00, 'A2', 'NORMAL')",
                    id, show.showId(), show.seatIds().get(1)
            );
            SUPERUSER_JDBC.update(
                    "UPDATE public.show_seats SET status = 'HOLD', held_by_user_id = ?, hold_expires_at = ? WHERE show_id = ? AND seat_id = ?",
                    oldUserId, Timestamp.from(Instant.now().plusSeconds(600)), show.showId(), show.seatIds().get(1)
            );
            return id;
        }));
        tx.executeWithoutResult(status -> {
            Long oldPayId = SUPERUSER_JDBC.queryForObject(
                    """
                    INSERT INTO public.payments (booking_id, idempotency_key, payment_mode, provider_code, amount, payment_method, payment_status, transaction_ref, created_at, paid_at)
                    VALUES (?, ?, 'MOCK', 'MOCK_GATEWAY', 220.00, 'UPI', 'PENDING', ?, ?, NULL)
                    RETURNING id
                    """,
                    Long.class, bkOldId, UUID.randomUUID(), "SIM-TXN-OLD-" + tag.toUpperCase(), Timestamp.from(fiveDaysAgo)
            );
            SUPERUSER_JDBC.update("UPDATE public.payments SET payment_status = 'SUCCESS', paid_at = ? WHERE id = ?", Timestamp.from(fiveDaysAgo), oldPayId);
            SUPERUSER_JDBC.update("UPDATE public.bookings SET status = 'CONFIRMED', confirmed_at = ? WHERE id = ?", Timestamp.from(fiveDaysAgo), bkOldId);
            SUPERUSER_JDBC.update("UPDATE public.show_seats SET status = 'BOOKED', held_by_user_id = NULL, hold_expires_at = NULL WHERE show_id = ? AND seat_id = ?", show.showId(), show.seatIds().get(1));
        });

        String todayRef = APP_JDBC.queryForObject(
                "SELECT booking_reference FROM public.bookings WHERE id = ?", String.class, bkTodayId);

        // Cancel bkTodayId so it produces a SIM-REF-... PROCESSED MOCK refund
        MvcResult cancelTodayRes = mockMvc.perform(put("/api/v1/bookings/{id}/cancel", bkTodayId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andReturn();
        String refundRef = jsonMapper.readTree(cancelTodayRes.getResponse().getContentAsString()).get("refundRef").asString();
        String refundPrefix = refundRef.substring(0, 12);

        // 1. /admin/bookings date filters (today only matches bkTodayId; 5 days ago matches bkOldId)
        SessionFactory sf = entityManagerFactory.unwrap(SessionFactory.class);
        Statistics stats = sf.getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();

        mockMvc.perform(get("/api/v1/admin/bookings")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("showId", String.valueOf(show.showId()))
                        .param("from", todayIst.toString())
                        .param("to", todayIst.toString())
                        .param("status", "CANCELLED")
                        .param("ref", todayRef))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].bookingId").value(bkTodayId));
        assertThat(stats.getPrepareStatementCount()).isLessThanOrEqualTo(4L);

        // Spec Section 5.11 alias param bookingReference works identically to ref
        mockMvc.perform(get("/api/v1/admin/bookings")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("bookingReference", todayRef))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].bookingId").value(bkTodayId));

        mockMvc.perform(get("/api/v1/admin/bookings")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("showId", String.valueOf(show.showId()))
                        .param("from", todayIst.minusDays(6).toString())
                        .param("to", todayIst.minusDays(4).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].bookingId").value(bkOldId));

        // No match date range
        mockMvc.perform(get("/api/v1/admin/bookings")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("showId", String.valueOf(show.showId()))
                        .param("from", todayIst.plusDays(10).toString())
                        .param("to", todayIst.plusDays(12).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        // Inverted range from > to -> 400
        mockMvc.perform(get("/api/v1/admin/bookings")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("from", todayIst.toString())
                        .param("to", todayIst.minusDays(1).toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_DATE_RANGE"));

        // 2. /admin/refunds filters: exact refundRef, prefix refundRef, refundMode=MOCK, no-match, invalid refundMode -> 400
        stats.clear();
        mockMvc.perform(get("/api/v1/admin/refunds")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("refundRef", refundRef)
                        .param("refundMode", "MOCK")
                        .param("refundStatus", "PROCESSED")
                        .param("bookingId", String.valueOf(bkTodayId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].refundRef").value(refundRef))
                .andExpect(jsonPath("$.content[0].refundMode").value("MOCK"));
        assertThat(stats.getPrepareStatementCount()).isLessThanOrEqualTo(3L);

        mockMvc.perform(get("/api/v1/admin/refunds")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("refundRef", refundPrefix))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));

        mockMvc.perform(get("/api/v1/admin/refunds")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("refundRef", "SIM-REF-NOMATCH-9999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        mockMvc.perform(get("/api/v1/admin/refunds")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("refundMode", "LIVE"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REFUND_MODE"));
    }

    private long createAndPay(long showId, long seatId) throws Exception {
        MvcResult holdRes = mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of("showId", showId, "seatIds", List.of(seatId)))))
                .andExpect(status().isCreated())
                .andReturn();
        long bkId = jsonMapper.readTree(holdRes.getResponse().getContentAsString()).get("bookingId").asLong();

        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of(
                                "bookingId", bkId,
                                "paymentMethod", "UPI",
                                "simulateOutcome", "SUCCESS"
                        ))))
                .andExpect(status().isOk());
        return bkId;
    }

    private long registerUser(String name, String email) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/users/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of(
                                "name", name,
                                "email", email,
                                "whatsappNumber", "+919876543210",
                                "whatsappOptIn", true,
                                "password", "Password@123"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return jsonMapper.readTree(res.getResponse().getContentAsString()).get("userId").asLong();
    }
}
