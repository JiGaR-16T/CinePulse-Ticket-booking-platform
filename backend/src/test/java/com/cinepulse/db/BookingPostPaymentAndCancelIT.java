package com.cinepulse.db;

import com.cinepulse.common.RedisKeys;
import com.cinepulse.ticket.QrTokenService;
import com.cinepulse.ticket.TicketService;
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
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class BookingPostPaymentAndCancelIT extends AbstractSpringFoundationIT {

    private static final AtomicInteger IP_SEQ = new AtomicInteger(10);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private QrTokenService qrTokenService;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private FixtureBuilder fx;
    private String tag;
    private long adminId;
    private long userAId;
    private long userBId;
    private String adminToken;
    private String userAToken;
    private String userBToken;
    private String userAEmail;
    private String userAPhone;

    @BeforeEach
    void setupActors() throws Exception {
        fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        tag = UUID.randomUUID().toString().replace("-", "").substring(0, 8);

        String adminEmail = "p12_adm_" + tag + "@cinepulse.local";
        userAEmail = "p12_ua_" + tag + "@cinepulse.local";
        String emailB = "p12_ub_" + tag + "@cinepulse.local";
        userAPhone = "+9198" + String.format("%08d", Math.abs(tag.hashCode()) % 100_000_000);

        adminId = registerCustomer(adminEmail, null);
        Long adminRoleId = SUPERUSER_JDBC.queryForObject("SELECT id FROM public.roles WHERE name = 'ADMIN'", Long.class);
        SUPERUSER_JDBC.update(
                "UPDATE public.users SET role_id = ?, authz_version = authz_version + 1 WHERE id = ?",
                adminRoleId, adminId
        );
        userAId = registerCustomer(userAEmail, userAPhone);
        userBId = registerCustomer(emailB, null);

        adminToken = loginMobile(adminEmail);
        userAToken = loginMobile(userAEmail);
        userBToken = loginMobile(emailB);

        stringRedisTemplate.delete(RedisKeys.rateLimitHold(userAId));
        stringRedisTemplate.delete(RedisKeys.rateLimitHold(userBId));
    }

    @Test
    void bookingDetailAndHistoryTabsWithBoundariesHasIssuedTicketCanCancelParityAndQueryCountGuard() throws Exception {
        FixtureBuilder.ShowFixture upcomingShow = fx.createShowWithSeats("up_" + tag, new BigDecimal("250.00"), 4);
        FixtureBuilder.ShowFixture pastShow = fx.createShowWithSeats("pa_" + tag, new BigDecimal("220.00"), 2);
        FixtureBuilder.ShowFixture noCancelVenueShow = fx.createShowWithSeats("nc_" + tag, new BigDecimal("200.00"), 2);

        Long noCancelTheaterId = APP_JDBC.queryForObject(
                "SELECT sc.theater_id FROM public.shows sh INNER JOIN public.screens sc ON sc.id = sh.screen_id WHERE sh.id = ?",
                Long.class, noCancelVenueShow.showId()
        );
        SUPERUSER_JDBC.update("UPDATE public.theaters SET allows_cancellation = FALSE WHERE id = ?", noCancelTheaterId);

        // 1. UPCOMING confirmed booking
        long upcomingId = createHoldAndPay(userAToken, upcomingShow.showId(), List.of(upcomingShow.seatIds().get(0)),
                "UPI", null, "M_TICKET", "SUCCESS");
        // 2. PAST confirmed booking (settle while upcoming, then shift show timestamps strictly into the past)
        long pastId = createHoldAndPay(userAToken, pastShow.showId(), List.of(pastShow.seatIds().get(0)),
                "CARD", null, "M_TICKET", "SUCCESS");
        Instant now = Instant.now();
        SUPERUSER_JDBC.update(
                "UPDATE public.shows SET start_at = ?, end_at = ?, cleaning_end_at = ? WHERE id = ?",
                Timestamp.from(now.minus(3, ChronoUnit.HOURS)),
                Timestamp.from(now.minus(5, ChronoUnit.SECONDS)),
                Timestamp.from(now.minus(5, ChronoUnit.SECONDS).plus(20, ChronoUnit.MINUTES)),
                pastShow.showId()
        );

        // 3. CANCELLED from CONFIRMED (hasIssuedTicket=true)
        long cancelledConfirmedId = createHoldAndPay(userAToken, upcomingShow.showId(),
                List.of(upcomingShow.seatIds().get(1)), "UPI", null, "M_TICKET", "SUCCESS");
        mockMvc.perform(put("/api/v1/bookings/" + cancelledConfirmedId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Plan changed\"}"))
                .andExpect(status().isOk());

        // 4. CANCELLED from HOLD (hasIssuedTicket=false)
        long cancelledHoldId = createHoldViaHttp(userAToken, upcomingShow.showId(), List.of(upcomingShow.seatIds().get(2)));
        mockMvc.perform(put("/api/v1/bookings/" + cancelledHoldId + "/cancel-hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isOk());

        // 5. FAILED payment (hasIssuedTicket=false)
        long failedId = createHoldAndPay(userAToken, upcomingShow.showId(),
                List.of(upcomingShow.seatIds().get(3)), "UPI", null, "M_TICKET", "FAILED");

        // 6. EXPIRED via TIMED_OUT (hasIssuedTicket=false)
        long expiredId = createHoldAndPay(userAToken, noCancelVenueShow.showId(),
                List.of(noCancelVenueShow.seatIds().get(0)), "UPI", null, "M_TICKET", "TIMED_OUT");

        // 7. Non-cancellable venue confirmed booking (canCancel=false)
        long noCancelVenueBookingId = createHoldAndPay(userAToken, noCancelVenueShow.showId(),
                List.of(noCancelVenueShow.seatIds().get(1)), "UPI", null, "M_TICKET", "SUCCESS");

        // Verify UPCOMING tab includes upcomingId + noCancelVenueBookingId newest first
        MvcResult upRes = mockMvc.perform(get("/api/v1/bookings/user/me")
                        .param("tab", "UPCOMING")
                        .param("page", "0")
                        .param("size", "10")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode upJson = jsonMapper.readTree(upRes.getResponse().getContentAsString());
        assertThat(upJson.get("totalElements").asLong()).isEqualTo(2L);
        assertThat(upJson.get("content").get(0).get("bookingId").asLong()).isEqualTo(noCancelVenueBookingId);
        assertThat(upJson.get("content").get(0).get("hasIssuedTicket").asBoolean()).isTrue();
        assertThat(upJson.get("content").get(1).get("bookingId").asLong()).isEqualTo(upcomingId);

        // Verify PAST tab strictly matches end_at < NOW()
        mockMvc.perform(get("/api/v1/bookings/user/me")
                        .param("tab", "PAST")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].bookingId").value(pastId))
                .andExpect(jsonPath("$.content[0].hasIssuedTicket").value(true));

        // Verify CANCELLED_AND_FAILED tab + hasIssuedTicket per row + newest-first order
        MvcResult cfRes = mockMvc.perform(get("/api/v1/bookings/user/me")
                        .param("tab", "CANCELLED_AND_FAILED")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode cfJson = jsonMapper.readTree(cfRes.getResponse().getContentAsString());
        assertThat(cfJson.get("totalElements").asLong()).isEqualTo(4L);
        List<Long> cfIds = new ArrayList<>();
        for (JsonNode item : cfJson.get("content")) {
            long bkId = item.get("bookingId").asLong();
            cfIds.add(bkId);
            boolean expectedHasTicket = bkId == cancelledConfirmedId;
            assertThat(item.get("hasIssuedTicket").asBoolean()).isEqualTo(expectedHasTicket);
        }
        assertThat(cfIds).containsExactly(expiredId, failedId, cancelledHoldId, cancelledConfirmedId);

        // Query-count guard via Hibernate Statistics on getDetails & history batch seat load
        SessionFactory sf = entityManagerFactory.unwrap(SessionFactory.class);
        Statistics stats = sf.getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();
        mockMvc.perform(get("/api/v1/bookings/user/me")
                        .param("tab", "CANCELLED_AND_FAILED")
                        .param("size", "10")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isOk());
        assertThat(stats.getPrepareStatementCount()).isLessThanOrEqualTo(3L);

        stats.clear();
        mockMvc.perform(get("/api/v1/bookings/" + cancelledConfirmedId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cancelDisabledReason").isNotEmpty());
        assertThat(stats.getPrepareStatementCount()).isLessThanOrEqualTo(8L);

        // Detailed booking view: full pricing, payment, refunds, history, canCancel parity, owner vs other vs admin
        mockMvc.perform(get("/api/v1/bookings/" + cancelledConfirmedId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.serverTime").isNotEmpty())
                .andExpect(jsonPath("$.seats.length()").value(1))
                .andExpect(jsonPath("$.pricing.ticketSubtotal").value(250.00))
                .andExpect(jsonPath("$.pricing.convenienceFee").value(25.00))
                .andExpect(jsonPath("$.pricing.totalPrice").value(275.00))
                .andExpect(jsonPath("$.payment.paymentMode").value("MOCK"))
                .andExpect(jsonPath("$.payment.paymentStatus").value("SUCCESS"))
                .andExpect(jsonPath("$.refunds.length()").value(1))
                .andExpect(jsonPath("$.refunds[0].refundStatus").value("PROCESSED"))
                .andExpect(jsonPath("$.statusHistory.length()").value(3))
                .andExpect(jsonPath("$.canCancel").value(false))
                .andExpect(jsonPath("$.ticketSummary.status").value("VOIDED"));

        mockMvc.perform(get("/api/v1/bookings/" + upcomingId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canCancel").value(true));

        mockMvc.perform(get("/api/v1/bookings/" + noCancelVenueBookingId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canCancel").value(false))
                .andExpect(jsonPath("$.cancelDisabledReason").isNotEmpty())
                .andExpect(jsonPath("$.show.allowsCancellation").value(false));
        mockMvc.perform(put("/api/v1/bookings/" + noCancelVenueBookingId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CANCELLATION_NOT_ALLOWED"));

        mockMvc.perform(get("/api/v1/bookings/" + upcomingId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userBToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/bookings/" + upcomingId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/bookings/9999999")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void ticketRetrievalMatrixVoidedPickupAndDemoNotice() throws Exception {
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("tkt_" + tag, new BigDecimal("200.00"), 6);

        long mTicketBooking = createHoldAndPay(userAToken, show.showId(), List.of(show.seatIds().get(0)),
                "UPI", null, "M_TICKET", "SUCCESS");
        long pickupBooking = createHoldAndPay(userAToken, show.showId(), List.of(show.seatIds().get(1)),
                "CARD", null, "BOX_OFFICE_PICKUP", "SUCCESS");
        long cancelBooking = createHoldAndPay(userAToken, show.showId(), List.of(show.seatIds().get(2)),
                "UPI", null, "M_TICKET", "SUCCESS");
        long holdBooking = createHoldViaHttp(userAToken, show.showId(), List.of(show.seatIds().get(3)));
        long failedBooking = createHoldAndPay(userAToken, show.showId(), List.of(show.seatIds().get(4)),
                "UPI", null, "M_TICKET", "FAILED");
        long expiredBooking = createHoldAndPay(userAToken, show.showId(), List.of(show.seatIds().get(5)),
                "UPI", null, "M_TICKET", "TIMED_OUT");

        // 1. ACTIVE M_TICKET -> verifiable QR payload + demoNotice
        MvcResult mRes = mockMvc.perform(get("/api/v1/bookings/" + mTicketBooking + "/ticket")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticketStatus").value("ACTIVE"))
                .andExpect(jsonPath("$.deliveryMode").value("M_TICKET"))
                .andExpect(jsonPath("$.demoNotice").value(TicketService.DEMO_NOTICE))
                .andReturn();
        String qrPayload = jsonMapper.readTree(mRes.getResponse().getContentAsString()).get("qrPayload").asString();
        assertThat(qrTokenService.verifySignature(qrPayload)).isTrue();

        // Admin may retrieve, other customer -> 403
        mockMvc.perform(get("/api/v1/bookings/" + mTicketBooking + "/ticket")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/bookings/" + mTicketBooking + "/ticket")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userBToken))
                .andExpect(status().isForbidden());

        // Scan M_TICKET -> retrieval now returns USED + non-null scannedAt
        mockMvc.perform(post("/api/v1/admin/tickets/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"qrPayload\":\"" + qrPayload + "\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/bookings/" + mTicketBooking + "/ticket")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticketStatus").value("USED"))
                .andExpect(jsonPath("$.scannedAt").isNotEmpty());

        // 2. BOX_OFFICE_PICKUP -> qrPayload strictly null
        mockMvc.perform(get("/api/v1/bookings/" + pickupBooking + "/ticket")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deliveryMode").value("BOX_OFFICE_PICKUP"))
                .andExpect(jsonPath("$.qrPayload").isEmpty())
                .andExpect(jsonPath("$.ticketCode").isNotEmpty())
                .andExpect(jsonPath("$.demoNotice").value(TicketService.DEMO_NOTICE));

        // 3. CANCELLED booking with VOIDED ticket -> 200 OK with ticketStatus=VOIDED & qrPayload=null
        mockMvc.perform(put("/api/v1/bookings/" + cancelBooking + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/bookings/" + cancelBooking + "/ticket")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticketStatus").value("VOIDED"))
                .andExpect(jsonPath("$.qrPayload").isEmpty())
                .andExpect(jsonPath("$.voidedAt").isNotEmpty())
                .andExpect(jsonPath("$.seats.length()").value(1))
                .andExpect(jsonPath("$.demoNotice").value(TicketService.DEMO_NOTICE));

        // 4. HOLD, FAILED and EXPIRED bookings -> 409 Conflict
        mockMvc.perform(get("/api/v1/bookings/" + holdBooking + "/ticket")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isConflict());
        mockMvc.perform(get("/api/v1/bookings/" + failedBooking + "/ticket")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isConflict());
        mockMvc.perform(get("/api/v1/bookings/" + expiredBooking + "/ticket")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isConflict());
    }

    @Test
    void customerCancellationMatrixZeroAmountCutoffConcurrenciesAndLockOrderStress() throws Exception {
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("cnc_" + tag, new BigDecimal("250.00"), 8);
        String couponCode = ("KEEP_" + tag).toUpperCase();
        String freeCode = ("FREE_" + tag).toUpperCase();
        createCouponAdmin(couponCode, "FLAT", 50.00, null, 0.00, 10, 5);
        createCouponAdmin(freeCode, "PERCENTAGE", 100.00, null, 0.00, 10, 5);

        // 1. Paid booking with coupon -> full net paid refund PROCESSED, coupon stays consumed, IN_APP notif
        long paidId = createHoldAndPay(userAToken, show.showId(), List.of(show.seatIds().get(0)),
                "UPI", couponCode, "M_TICKET", "SUCCESS");
        Long couponId = APP_JDBC.queryForObject("SELECT id FROM public.coupons WHERE code = ?", Long.class, couponCode);

        mockMvc.perform(put("/api/v1/bookings/" + paidId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Schedule conflict\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.refundMode").value("MOCK"))
                .andExpect(jsonPath("$.refundStatus").value("PROCESSED"))
                .andExpect(jsonPath("$.refundAmount").value(225.00))
                .andExpect(jsonPath("$.refundRef").isNotEmpty());

        assertThat(APP_JDBC.queryForObject(
                "SELECT refund_status FROM public.refunds WHERE booking_id = ?", String.class, paidId))
                .isEqualTo("PROCESSED");
        assertThat(APP_JDBC.queryForObject(
                "SELECT amount FROM public.refunds WHERE booking_id = ?", BigDecimal.class, paidId))
                .isEqualByComparingTo("225.00");
        assertThat(APP_JDBC.queryForObject(
                "SELECT payment_status FROM public.payments WHERE booking_id = ?", String.class, paidId))
                .isEqualTo("SUCCESS");
        assertThat(APP_JDBC.queryForObject(
                "SELECT status FROM public.tickets WHERE booking_id = ?", String.class, paidId))
                .isEqualTo("VOIDED");
        assertThat(APP_JDBC.queryForObject(
                "SELECT status FROM public.show_seats WHERE show_id = ? AND seat_id = ?",
                String.class, show.showId(), show.seatIds().get(0)))
                .isEqualTo("AVAILABLE");
        // Coupon remains consumed
        assertThat(APP_JDBC.queryForObject(
                "SELECT used_count FROM public.coupons WHERE id = ?", Integer.class, couponId)).isEqualTo(1);
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.coupon_usage WHERE booking_id = ?", Integer.class, paidId)).isEqualTo(1);
        // Cancellation IN_APP notification persisted
        assertThat(APP_JDBC.queryForObject(
                "SELECT status FROM public.notifications WHERE idempotency_key = ?",
                String.class, "BOOKING_CANCELLED:" + paidId + ":IN_APP"))
                .isEqualTo("DELIVERED");

        // Repeated cancel -> 409 with zero duplicate refund
        mockMvc.perform(put("/api/v1/bookings/" + paidId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isConflict());
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.refunds WHERE booking_id = ?", Integer.class, paidId)).isEqualTo(1);

        // Non-owner -> 403
        long otherUserBooking = createHoldAndPay(userBToken, show.showId(), List.of(show.seatIds().get(1)),
                "UPI", null, "M_TICKET", "SUCCESS");
        mockMvc.perform(put("/api/v1/bookings/" + otherUserBooking + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isForbidden());

        // 2. Zero-amount booking -> NOT_APPLICABLE_ZERO_AMOUNT and 0 refund rows (#71)
        long zeroId = createHoldAndPay(userAToken, show.showId(), List.of(show.seatIds().get(2)),
                "UPI", freeCode, "M_TICKET", "SUCCESS");
        mockMvc.perform(put("/api/v1/bookings/" + zeroId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.refundStatus").value("NOT_APPLICABLE_ZERO_AMOUNT"))
                .andExpect(jsonPath("$.refundAmount").value(0.00))
                .andExpect(jsonPath("$.refundId").isEmpty());
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.refunds WHERE booking_id = ?", Integer.class, zeroId)).isZero();

        // 3. Cutoff boundary (just inside vs just outside 2h)
        FixtureBuilder.ShowFixture boundaryShow = fx.createShowWithSeats("bnd_" + tag, new BigDecimal("200.00"), 2);
        long justOutside = createHoldAndPay(userAToken, boundaryShow.showId(), List.of(boundaryShow.seatIds().get(0)),
                "UPI", null, "M_TICKET", "SUCCESS");
        long justInside = createHoldAndPay(userAToken, boundaryShow.showId(), List.of(boundaryShow.seatIds().get(1)),
                "UPI", null, "M_TICKET", "SUCCESS");
        Instant now = Instant.now();
        SUPERUSER_JDBC.update(
                "UPDATE public.shows SET start_at = ?, end_at = ?, cleaning_end_at = ? WHERE id = ?",
                Timestamp.from(now.plus(2, ChronoUnit.HOURS).plusSeconds(20)),
                Timestamp.from(now.plus(4, ChronoUnit.HOURS)),
                Timestamp.from(now.plus(4, ChronoUnit.HOURS).plus(20, ChronoUnit.MINUTES)),
                boundaryShow.showId()
        );
        mockMvc.perform(put("/api/v1/bookings/" + justOutside + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isOk());

        SUPERUSER_JDBC.update(
                "UPDATE public.shows SET start_at = ?, end_at = ?, cleaning_end_at = ? WHERE id = ?",
                Timestamp.from(now.plus(119, ChronoUnit.MINUTES)),
                Timestamp.from(now.plus(4, ChronoUnit.HOURS)),
                Timestamp.from(now.plus(4, ChronoUnit.HOURS).plus(20, ChronoUnit.MINUTES)),
                boundaryShow.showId()
        );
        mockMvc.perform(put("/api/v1/bookings/" + justInside + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CANCELLATION_WINDOW_CLOSED"));

        // 4. USED ticket rejected with 400
        long usedBooking = createHoldAndPay(userAToken, show.showId(), List.of(show.seatIds().get(3)),
                "UPI", null, "M_TICKET", "SUCCESS");
        String usedQr = fetchTicketField(userAToken, usedBooking, "qrPayload");
        mockMvc.perform(post("/api/v1/admin/tickets/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"qrPayload\":\"" + usedQr + "\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/v1/bookings/" + usedBooking + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("TICKET_ALREADY_USED"));

        // 5. Concurrent double cancel race (10 threads -> 1 x 200, 9 x 409)
        long doubleCancelTarget = createHoldAndPay(userAToken, show.showId(), List.of(show.seatIds().get(4)),
                "UPI", null, "M_TICKET", "SUCCESS");
        int threads = 10;
        CyclicBarrier barrier = new CyclicBarrier(threads);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<Integer>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                barrier.await(15, TimeUnit.SECONDS);
                return mockMvc.perform(put("/api/v1/bookings/" + doubleCancelTarget + "/cancel")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                        .andReturn().getResponse().getStatus();
            }));
        }
        pool.shutdown();
        assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        List<Integer> cancelStatuses = new ArrayList<>();
        for (Future<Integer> f : futures) {
            cancelStatuses.add(f.get());
        }
        assertThat(cancelStatuses.stream().filter(s -> s == 200).count()).isEqualTo(1);
        assertThat(cancelStatuses.stream().filter(s -> s == 409).count()).isEqualTo(9);
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.refunds WHERE booking_id = ?", Integer.class, doubleCancelTarget)).isEqualTo(1);

        // 6. Customer cancel racing with admin QR scan -> consistent deadlock-free outcome
        stringRedisTemplate.delete(RedisKeys.rateLimitHold(userAId));
        long scanRaceBooking = createHoldAndPay(userAToken, show.showId(), List.of(show.seatIds().get(5)),
                "UPI", null, "M_TICKET", "SUCCESS");
        String raceQr = fetchTicketField(userAToken, scanRaceBooking, "qrPayload");
        CyclicBarrier raceBarrier = new CyclicBarrier(2);
        ExecutorService racePool = Executors.newFixedThreadPool(2);
        Future<Integer> cancelFuture = racePool.submit(() -> {
            raceBarrier.await(15, TimeUnit.SECONDS);
            return mockMvc.perform(put("/api/v1/bookings/" + scanRaceBooking + "/cancel")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                    .andReturn().getResponse().getStatus();
        });
        Future<Integer> scanFuture = racePool.submit(() -> {
            raceBarrier.await(15, TimeUnit.SECONDS);
            return mockMvc.perform(post("/api/v1/admin/tickets/validate")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"qrPayload\":\"" + raceQr + "\"}"))
                    .andReturn().getResponse().getStatus();
        });
        racePool.shutdown();
        assertThat(racePool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        int cStatus = cancelFuture.get();
        int sStatus = scanFuture.get();
        assertThat((cStatus == 200 && sStatus == 409) || (sStatus == 200 && cStatus == 400)).isTrue();
    }

    @Test
    void gateQrValidationAndManualVerifyMatrixAnd100ThreadScanRace() throws Exception {
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("gt_" + tag, new BigDecimal("200.00"), 6);

        long mTicketId = createHoldAndPay(userAToken, show.showId(), List.of(show.seatIds().get(0)),
                "UPI", null, "M_TICKET", "SUCCESS");
        long pickupId = createHoldAndPay(userAToken, show.showId(), List.of(show.seatIds().get(1)),
                "UPI", null, "BOX_OFFICE_PICKUP", "SUCCESS");
        long voidedId = createHoldAndPay(userAToken, show.showId(), List.of(show.seatIds().get(2)),
                "UPI", null, "M_TICKET", "SUCCESS");
        long manualMTicketId = createHoldAndPay(userAToken, show.showId(), List.of(show.seatIds().get(3)),
                "UPI", null, "M_TICKET", "SUCCESS");
        long raceScanId = createHoldAndPay(userAToken, show.showId(), List.of(show.seatIds().get(4)),
                "UPI", null, "M_TICKET", "SUCCESS");

        String mQr = fetchTicketField(userAToken, mTicketId, "qrPayload");
        String mCode = fetchTicketField(userAToken, mTicketId, "ticketCode");
        String voidedQr = fetchTicketField(userAToken, voidedId, "qrPayload");
        String pickupCode = fetchTicketField(userAToken, pickupId, "ticketCode");
        String pickupRef = fetchTicketField(userAToken, pickupId, "bookingReference");
        String manualCode = fetchTicketField(userAToken, manualMTicketId, "ticketCode");
        String manualRef = fetchTicketField(userAToken, manualMTicketId, "bookingReference");
        String raceQr = fetchTicketField(userAToken, raceScanId, "qrPayload");

        // Cancel voidedId so its QR becomes voided
        mockMvc.perform(put("/api/v1/bookings/" + voidedId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isOk());

        // Non-admin -> 403
        mockMvc.perform(post("/api/v1/admin/tickets/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"qrPayload\":\"" + mQr + "\"}"))
                .andExpect(status().isForbidden());

        // Forged / malformed / unknown version QR -> 400
        String tamperedMacQr = mQr.substring(0, mQr.length() - 2) + (mQr.endsWith("AA") ? "BB" : "AA");
        String unknownVersionQr = "v99" + mQr.substring(mQr.indexOf('.'));
        for (String badQr : List.of(tamperedMacQr, "malformed-qr", unknownVersionQr)) {
            mockMvc.perform(post("/api/v1/admin/tickets/validate")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"qrPayload\":\"" + badQr + "\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_QR_PAYLOAD"));
        }

        // Regenerate valid PICKUP QR (test only) to confirm /validate explicitly rejects BOX_OFFICE_PICKUP with 400
        Map<String, Object> pickupTkt = APP_JDBC.queryForMap(
                "SELECT ticket_code, qr_nonce, key_version FROM public.tickets WHERE booking_id = ?", pickupId);
        String pickupQr = qrTokenService.regenerate(
                (String) pickupTkt.get("ticket_code"),
                pickupId,
                (String) pickupTkt.get("qr_nonce"),
                ((Number) pickupTkt.get("key_version")).intValue()
        );
        mockMvc.perform(post("/api/v1/admin/tickets/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"qrPayload\":\"" + pickupQr + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PICKUP_TICKET_NOT_SCANNABLE"));

        // Voided ticket -> 409 "Ticket voided"
        mockMvc.perform(post("/api/v1/admin/tickets/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"qrPayload\":\"" + voidedQr + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Ticket voided"));

        // Valid M_TICKET scan -> 200 USED, repeat scan -> 409 "Duplicate scan"
        mockMvc.perform(post("/api/v1/admin/tickets/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"qrPayload\":\"" + mQr + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.ticketCode").value(mCode))
                .andExpect(jsonPath("$.status").value("USED"));

        mockMvc.perform(post("/api/v1/admin/tickets/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"qrPayload\":\"" + mQr + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Duplicate scan"));

        // Manual verify: short reason -> 400
        mockMvc.perform(post("/api/v1/admin/tickets/manual-verify")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(manualVerifyJson(pickupRef, pickupCode, userAEmail, show.showId(), "too short")))
                .andExpect(status().isBadRequest());

        // Each single wrong factor -> identical 404 without revealing which factor failed
        String wrongRef = mockMvc.perform(post("/api/v1/admin/tickets/manual-verify")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(manualVerifyJson("CP-20261206-WRONG1", pickupCode, userAEmail, show.showId(),
                                "Desk counter pickup verification")))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        String wrongCode = mockMvc.perform(post("/api/v1/admin/tickets/manual-verify")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(manualVerifyJson(pickupRef, "TKT-WRONG0000000000", userAEmail, show.showId(),
                                "Desk counter pickup verification")))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        String wrongAttendee = mockMvc.perform(post("/api/v1/admin/tickets/manual-verify")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(manualVerifyJson(pickupRef, pickupCode, "wrong@cinepulse.local", show.showId(),
                                "Desk counter pickup verification")))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        String wrongShow = mockMvc.perform(post("/api/v1/admin/tickets/manual-verify")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(manualVerifyJson(pickupRef, pickupCode, userAEmail, show.showId() + 999L,
                                "Desk counter pickup verification")))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();

        String d1 = jsonMapper.readTree(wrongRef).get("detail").asString();
        assertThat(jsonMapper.readTree(wrongCode).get("detail").asString()).isEqualTo(d1);
        assertThat(jsonMapper.readTree(wrongAttendee).get("detail").asString()).isEqualTo(d1);
        assertThat(jsonMapper.readTree(wrongShow).get("detail").asString()).isEqualTo(d1);

        // BOX_OFFICE_PICKUP succeeds by phone -> USED + audit log; duplicate -> 409
        mockMvc.perform(post("/api/v1/admin/tickets/manual-verify")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(manualVerifyJson(pickupRef, pickupCode, userAPhone, show.showId(),
                                "Box office pickup verified with govt photo ID")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.deliveryMode").value("BOX_OFFICE_PICKUP"))
                .andExpect(jsonPath("$.status").value("USED"))
                .andExpect(jsonPath("$.verifiedByAdminId").value(adminId));

        mockMvc.perform(post("/api/v1/admin/tickets/manual-verify")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(manualVerifyJson(pickupRef, pickupCode, userAPhone, show.showId(),
                                "Duplicate pickup attempt should fail")))
                .andExpect(status().isConflict());

        // M_TICKET supervisor manual fallback succeeds by email
        mockMvc.perform(post("/api/v1/admin/tickets/manual-verify")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(manualVerifyJson(manualRef, manualCode, userAEmail, show.showId(),
                                "Customer phone display cracked at gate")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deliveryMode").value("M_TICKET"))
                .andExpect(jsonPath("$.status").value("USED"));

        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.audit_logs WHERE actor_user_id = ? AND action = 'TICKET_MANUAL_VERIFY'",
                Integer.class, adminId)).isGreaterThanOrEqualTo(2);

        // 100 concurrent QR validate calls on same ticket -> exactly 1 200 and 99 409s
        int threads = 100;
        CyclicBarrier barrier = new CyclicBarrier(threads);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<Integer>> scanFutures = new ArrayList<>(threads);
        for (int i = 0; i < threads; i++) {
            scanFutures.add(pool.submit((Callable<Integer>) () -> {
                barrier.await(30, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/v1/admin/tickets/validate")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"qrPayload\":\"" + raceQr + "\"}"))
                        .andReturn().getResponse().getStatus();
            }));
        }
        pool.shutdown();
        assertThat(pool.awaitTermination(60, TimeUnit.SECONDS)).isTrue();
        List<Integer> results = new ArrayList<>(threads);
        for (Future<Integer> f : scanFutures) {
            results.add(f.get());
        }
        assertThat(results.stream().filter(s -> s == 200).count()).isEqualTo(1);
        assertThat(results.stream().filter(s -> s == 409).count()).isEqualTo(99);
    }

    @Test
    void adminBookingListOverrideCancelTest71AndShowCancelMixedNonFailure() throws Exception {
        FixtureBuilder.ShowFixture overrideShow = fx.createShowWithSeats("ovr_" + tag, new BigDecimal("200.00"), 4);
        Long theaterId = APP_JDBC.queryForObject(
                "SELECT sc.theater_id FROM public.shows sh INNER JOIN public.screens sc ON sc.id = sh.screen_id WHERE sh.id = ?",
                Long.class, overrideShow.showId()
        );
        // Disable cancellation at venue + move showtime to 15 min from now (override skips both!)
        SUPERUSER_JDBC.update("UPDATE public.theaters SET allows_cancellation = FALSE WHERE id = ?", theaterId);

        String zeroCoupon = ("FREEA_" + tag).toUpperCase();
        createCouponAdmin(zeroCoupon, "PERCENTAGE", 100.00, null, 0.00, 10, 5);

        long paidOverrideId = createHoldAndPay(userAToken, overrideShow.showId(), List.of(overrideShow.seatIds().get(0)),
                "UPI", null, "M_TICKET", "SUCCESS");
        long zeroOverrideId = createHoldAndPay(userAToken, overrideShow.showId(), List.of(overrideShow.seatIds().get(1)),
                "UPI", zeroCoupon, "M_TICKET", "SUCCESS");
        long usedOverrideId = createHoldAndPay(userAToken, overrideShow.showId(), List.of(overrideShow.seatIds().get(2)),
                "UPI", null, "M_TICKET", "SUCCESS");

        String usedQr = fetchTicketField(userAToken, usedOverrideId, "qrPayload");
        mockMvc.perform(post("/api/v1/admin/tickets/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"qrPayload\":\"" + usedQr + "\"}"))
                .andExpect(status().isOk());

        Instant now = Instant.now();
        SUPERUSER_JDBC.update(
                "UPDATE public.shows SET start_at = ?, end_at = ?, cleaning_end_at = ? WHERE id = ?",
                Timestamp.from(now.plus(15, ChronoUnit.MINUTES)),
                Timestamp.from(now.plus(135, ChronoUnit.MINUTES)),
                Timestamp.from(now.plus(155, ChronoUnit.MINUTES)),
                overrideShow.showId()
        );

        String ref = APP_JDBC.queryForObject(
                "SELECT booking_reference FROM public.bookings WHERE id = ?", String.class, paidOverrideId);
        mockMvc.perform(get("/api/v1/admin/bookings")
                        .param("showId", String.valueOf(overrideShow.showId()))
                        .param("ref", ref)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].bookingReference").value(ref))
                .andExpect(jsonPath("$.content[0].customerEmail").value(userAEmail));

        // Admin override cancel on paid booking succeeds despite allows_cancellation=false and <2h
        mockMvc.perform(put("/api/v1/admin/bookings/" + paidOverrideId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"VIP override cancellation\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.refundStatus").value("PROCESSED"))
                .andExpect(jsonPath("$.refundAmount").value(220.00));

        // Test #71: Admin override cancel on ₹0.00 booking skips refunds row
        mockMvc.perform(put("/api/v1/admin/bookings/" + zeroOverrideId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.refundStatus").value("NOT_APPLICABLE_ZERO_AMOUNT"))
                .andExpect(jsonPath("$.refundAmount").value(0.00));
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.refunds WHERE booking_id = ?", Integer.class, zeroOverrideId)).isZero();

        // Admin override cancel rejects USED ticket -> 400
        mockMvc.perform(put("/api/v1/admin/bookings/" + usedOverrideId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("TICKET_ALREADY_USED"));

        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.audit_logs WHERE actor_user_id = ? AND action = 'ADMIN_BOOKING_CANCEL'",
                Integer.class, adminId)).isEqualTo(2);

        // Admin show cancel on mixed show + cache eviction + 409 hold rejection + idempotent rerun
        FixtureBuilder.ShowFixture mixShow = fx.createShowWithSeats("mix_" + tag, new BigDecimal("250.00"), 6);
        stringRedisTemplate.delete(RedisKeys.rateLimitHold(userAId));
        long mixHoldId = createHoldViaHttp(userAToken, mixShow.showId(), List.of(mixShow.seatIds().get(0)));
        long mixPaidId = createHoldAndPay(userAToken, mixShow.showId(), List.of(mixShow.seatIds().get(1)),
                "UPI", null, "M_TICKET", "SUCCESS");
        long mixZeroId = createHoldAndPay(userAToken, mixShow.showId(), List.of(mixShow.seatIds().get(2)),
                "UPI", zeroCoupon, "M_TICKET", "SUCCESS");
        long mixUsedId = createHoldAndPay(userAToken, mixShow.showId(), List.of(mixShow.seatIds().get(3)),
                "UPI", null, "M_TICKET", "SUCCESS");
        long mixPreCancelledId = createHoldAndPay(userAToken, mixShow.showId(), List.of(mixShow.seatIds().get(4)),
                "UPI", null, "M_TICKET", "SUCCESS");
        String mixUsedQr = fetchTicketField(userAToken, mixUsedId, "qrPayload");
        mockMvc.perform(post("/api/v1/admin/tickets/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"qrPayload\":\"" + mixUsedQr + "\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/v1/bookings/" + mixPreCancelledId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isOk());

        // Warm catalog cache first to verify eviction after show cancel
        Long cityId = APP_JDBC.queryForObject(
                "SELECT t.city_id FROM public.shows sh INNER JOIN public.screens sc ON sc.id = sh.screen_id INNER JOIN public.theaters t ON t.id = sc.theater_id WHERE sh.id = ?",
                Long.class, mixShow.showId());
        mockMvc.perform(get("/api/v1/cities")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/movies/filter").param("cityId", String.valueOf(cityId))).andExpect(status().isOk());
        assertThat(stringRedisTemplate.hasKey(RedisKeys.citiesAll())).isTrue();

        mockMvc.perform(put("/api/v1/admin/shows/" + mixShow.showId() + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.showStatus").value("CANCELLED"))
                .andExpect(jsonPath("$.cancelledBookings").value(3))
                .andExpect(jsonPath("$.refundedBookings").value(1))
                .andExpect(jsonPath("$.zeroAmountBookings").value(1))
                .andExpect(jsonPath("$.skippedUsedTickets").value(1))
                .andExpect(jsonPath("$.failures.length()").value(0));

        assertThat(stringRedisTemplate.hasKey(RedisKeys.citiesAll())).isFalse();
        assertThat(stringRedisTemplate.keys("cache:movies:city:*")).isEmpty();

        assertThat(APP_JDBC.queryForObject("SELECT status FROM public.bookings WHERE id = ?", String.class, mixHoldId))
                .isEqualTo("CANCELLED");
        assertThat(APP_JDBC.queryForObject("SELECT status FROM public.bookings WHERE id = ?", String.class, mixPaidId))
                .isEqualTo("CANCELLED");
        assertThat(APP_JDBC.queryForObject("SELECT status FROM public.bookings WHERE id = ?", String.class, mixZeroId))
                .isEqualTo("CANCELLED");
        assertThat(APP_JDBC.queryForObject("SELECT COUNT(*) FROM public.refunds WHERE booking_id = ?", Integer.class, mixZeroId))
                .isZero();
        assertThat(APP_JDBC.queryForObject("SELECT status FROM public.bookings WHERE id = ?", String.class, mixUsedId))
                .isEqualTo("CONFIRMED");

        // New hold on cancelled show -> 409 SHOW_CANCELLED
        mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showId\":" + mixShow.showId() + ",\"seatIds\":[" + mixShow.seatIds().get(5) + "]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SHOW_CANCELLED"));

        // Idempotent re-run processes 0 bookings
        mockMvc.perform(put("/api/v1/admin/shows/" + mixShow.showId() + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cancelledBookings").value(0))
                .andExpect(jsonPath("$.refundedBookings").value(0))
                .andExpect(jsonPath("$.failures.length()").value(0));

        // Race customer cancel vs admin show cancel -> deadlock-free, exactly 1 refund
        FixtureBuilder.ShowFixture raceShow = fx.createShowWithSeats("rsh_" + tag, new BigDecimal("200.00"), 2);
        long raceBkId = createHoldAndPay(userAToken, raceShow.showId(), List.of(raceShow.seatIds().get(0)),
                "UPI", null, "M_TICKET", "SUCCESS");
        CyclicBarrier rBarrier = new CyclicBarrier(2);
        ExecutorService rPool = Executors.newFixedThreadPool(2);
        Future<Integer> custF = rPool.submit(() -> {
            rBarrier.await(15, TimeUnit.SECONDS);
            return mockMvc.perform(put("/api/v1/bookings/" + raceBkId + "/cancel")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                    .andReturn().getResponse().getStatus();
        });
        Future<Integer> showF = rPool.submit(() -> {
            rBarrier.await(15, TimeUnit.SECONDS);
            return mockMvc.perform(put("/api/v1/admin/shows/" + raceShow.showId() + "/cancel")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                    .andReturn().getResponse().getStatus();
        });
        rPool.shutdown();
        assertThat(rPool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        assertThat(custF.get()).isIn(200, 409);
        assertThat(showF.get()).isEqualTo(200);
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.refunds WHERE booking_id = ?", Integer.class, raceBkId)).isEqualTo(1);
    }

    private long createHoldViaHttp(String token, long showId, List<Long> seatIds) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/bookings/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showId\":" + showId + ",\"seatIds\":" + jsonMapper.writeValueAsString(seatIds) + "}"))
                .andExpect(status().isCreated())
                .andReturn();
        return jsonMapper.readTree(res.getResponse().getContentAsString()).get("bookingId").asLong();
    }

    private long createHoldAndPay(
            String token,
            long showId,
            List<Long> seatIds,
            String method,
            String couponCode,
            String deliveryMode,
            String outcome
    ) throws Exception {
        long bookingId = createHoldViaHttp(token, showId, seatIds);
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("bookingId", bookingId);
        body.put("paymentMethod", method);
        if (couponCode != null) {
            body.put("couponCode", couponCode);
        }
        if (deliveryMode != null) {
            body.put("deliveryMode", deliveryMode);
        }
        body.put("simulateOutcome", outcome);

        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(body)))
                .andExpect(status().isOk());
        return bookingId;
    }

    private String fetchTicketField(String token, long bookingId, String field) throws Exception {
        MvcResult res = mockMvc.perform(get("/api/v1/bookings/" + bookingId + "/ticket")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        return jsonMapper.readTree(res.getResponse().getContentAsString()).get(field).asString();
    }

    private void createCouponAdmin(
            String code,
            String discountType,
            double discountValue,
            Double maxDiscount,
            double minOrderAmount,
            int usageLimit,
            int maxUsesPerUser
    ) throws Exception {
        Instant now = Instant.now();
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("code", code);
        body.put("description", "Promo " + code);
        body.put("discountType", discountType);
        body.put("discountValue", discountValue);
        if (maxDiscount != null) {
            body.put("maxDiscount", maxDiscount);
        }
        body.put("minOrderAmount", minOrderAmount);
        body.put("validFrom", now.minus(1, ChronoUnit.HOURS).toString());
        body.put("validUntil", now.plus(3, ChronoUnit.DAYS).toString());
        body.put("usageLimit", usageLimit);
        body.put("maxUsesPerUser", maxUsesPerUser);
        body.put("isActive", true);

        mockMvc.perform(post("/api/v1/admin/coupons")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(body)))
                .andExpect(status().isCreated());
    }

    private static String manualVerifyJson(
            String bookingRef,
            String ticketCode,
            String attendee,
            long showId,
            String reason
    ) {
        return "{\"bookingReference\":\"" + bookingRef + "\","
                + "\"ticketCode\":\"" + ticketCode + "\","
                + "\"attendeeEmailOrPhone\":\"" + attendee + "\","
                + "\"showId\":" + showId + ","
                + "\"reason\":\"" + reason + "\"}";
    }

    private long registerCustomer(String email, String phone) {
        String hash = new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, 12).encode("Password123");
        Long userId = APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, ?)",
                Long.class, "P12 User", email, hash, phone
        );
        APP_JDBC.update(
                "UPDATE public.users SET whatsapp_number = '+919876543210', whatsapp_opt_in = TRUE, whatsapp_opted_in_at = NOW(), whatsapp_consent_source = 'REGISTRATION' WHERE id = ?",
                userId
        );
        return userId;
    }

    private String loginMobile(String email) throws Exception {
        int octet = IP_SEQ.incrementAndGet();
        String ip = "10.32." + (octet / 250) + "." + (octet % 250 + 1);
        MvcResult res = mockMvc.perform(post("/api/v1/mobile/auth/login")
                        .with(req -> {
                            req.setRemoteAddr(ip);
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return jsonMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asString();
    }
}
