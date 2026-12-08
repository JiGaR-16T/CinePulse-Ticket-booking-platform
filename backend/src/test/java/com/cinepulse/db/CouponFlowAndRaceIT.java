package com.cinepulse.db;

import com.cinepulse.common.RedisKeys;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class CouponFlowAndRaceIT extends AbstractSpringFoundationIT {

    private static final AtomicInteger IP_SEQ = new AtomicInteger(10);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    private FixtureBuilder fx;
    private String tag;
    private Long adminId;
    private String adminToken;
    private Long userAId;
    private String userAToken;
    private Long userBId;
    private String userBToken;

    @BeforeEach
    void setupActors() throws Exception {
        fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        tag = UUID.randomUUID().toString().replace("-", "").substring(0, 8);

        String adminEmail = "cp_adm_" + tag + "@cinepulse.local";
        String emailA = "cp_ua_" + tag + "@cinepulse.local";
        String emailB = "cp_ub_" + tag + "@cinepulse.local";

        adminId = registerCustomer(adminEmail);
        Long adminRoleId = SUPERUSER_JDBC.queryForObject("SELECT id FROM public.roles WHERE name = 'ADMIN'", Long.class);
        SUPERUSER_JDBC.update(
                "UPDATE public.users SET role_id = ?, authz_version = authz_version + 1 WHERE id = ?",
                adminRoleId, adminId
        );
        userAId = registerCustomer(emailA);
        userBId = registerCustomer(emailB);

        adminToken = loginMobile(adminEmail);
        userAToken = loginMobile(emailA);
        userBToken = loginMobile(emailB);

        stringRedisTemplate.delete(RedisKeys.rateLimitHold(userAId));
        stringRedisTemplate.delete(RedisKeys.rateLimitHold(userBId));
    }

    @Test
    void adminCouponCrudValidationAuditAndDeleteProtection() throws Exception {
        Instant now = Instant.now();
        String code = ("SAVE20_" + tag).toUpperCase();

        // USER cannot call admin coupon endpoints -> 403
        mockMvc.perform(get("/api/v1/admin/coupons")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isForbidden());

        // Validation failures: percentage > 100, window inverted, flat <= 0
        mockMvc.perform(post("/api/v1/admin/coupons")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(couponJson(code, "PERCENTAGE", 101.00, 100.00, 0.00,
                                now.minus(1, ChronoUnit.HOURS), now.plus(5, ChronoUnit.DAYS), 10, 1, true)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_DISCOUNT_VALUE"));

        mockMvc.perform(post("/api/v1/admin/coupons")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(couponJson(code, "FLAT", 50.00, 0.00, 0.00,
                                now.plus(5, ChronoUnit.DAYS), now.plus(1, ChronoUnit.DAYS), 10, 1, true)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_COUPON_WINDOW"));

        // Percentage < 1, flat = 0.00, negative maxDiscount, negative minOrderAmount -> 400
        mockMvc.perform(post("/api/v1/admin/coupons")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(couponJson(code, "PERCENTAGE", 0.50, 100.00, 0.00,
                                now.minus(1, ChronoUnit.HOURS), now.plus(5, ChronoUnit.DAYS), 10, 1, true)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_DISCOUNT_VALUE"));

        mockMvc.perform(post("/api/v1/admin/coupons")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(couponJson(code, "FLAT", 0.00, null, 0.00,
                                now.minus(1, ChronoUnit.HOURS), now.plus(5, ChronoUnit.DAYS), 10, 1, true)))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/admin/coupons")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(couponJson(code, "PERCENTAGE", 10.00, -5.00, 0.00,
                                now.minus(1, ChronoUnit.HOURS), now.plus(5, ChronoUnit.DAYS), 10, 1, true)))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/admin/coupons")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(couponJson(code, "FLAT", 25.00, null, -1.00,
                                now.minus(1, ChronoUnit.HOURS), now.plus(5, ChronoUnit.DAYS), 10, 1, true)))
                .andExpect(status().isBadRequest());

        // Create valid coupon (trimmed + uppercased)
        MvcResult createRes = mockMvc.perform(post("/api/v1/admin/coupons")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(couponJson("  " + code.toLowerCase() + "  ", "PERCENTAGE", 20.00, 100.00, 200.00,
                                now.minus(1, ChronoUnit.HOURS), now.plus(5, ChronoUnit.DAYS), 5, 2, true)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.usedCount").value(0))
                .andExpect(jsonPath("$.isActive").value(true))
                .andReturn();
        long couponId = jsonMapper.readTree(createRes.getResponse().getContentAsString()).get("id").asLong();

        // Case-insensitive duplicate rejected -> 409
        mockMvc.perform(post("/api/v1/admin/coupons")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(couponJson(code.toLowerCase(), "FLAT", 50.00, null, 0.00,
                                now.minus(1, ChronoUnit.HOURS), now.plus(5, ChronoUnit.DAYS), 5, 1, true)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_COUPON"));

        // Update + GET list + GET by id
        mockMvc.perform(put("/api/v1/admin/coupons/" + couponId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(couponJson(code, "PERCENTAGE", 25.00, 120.00, 200.00,
                                now.minus(1, ChronoUnit.HOURS), now.plus(6, ChronoUnit.DAYS), 5, 2, true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.discountValue").value(25.00));

        mockMvc.perform(get("/api/v1/admin/coupons/" + couponId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(code));

        mockMvc.perform(get("/api/v1/admin/coupons")
                        .param("search", code.toLowerCase())
                        .param("isActive", "true")
                        .param("page", "0")
                        .param("size", "10")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].code").value(code));

        // Create & delete an unused coupon -> 204 + audit log
        String tempCode = "TMP_" + tag.toUpperCase();
        MvcResult tempRes = mockMvc.perform(post("/api/v1/admin/coupons")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(couponJson(tempCode, "FLAT", 50.00, null, 0.00,
                                now.minus(1, ChronoUnit.HOURS), now.plus(2, ChronoUnit.DAYS), 5, 1, true)))
                .andExpect(status().isCreated())
                .andReturn();
        long tempId = jsonMapper.readTree(tempRes.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(delete("/api/v1/admin/coupons/" + tempId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNoContent());

        // Redeem primary coupon on a real payment -> blocks DELETE with 409 & blocks lowering usageLimit below usedCount with 400
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("cadm_" + tag, new BigDecimal("250.00"), 4);
        long bookingId = createHoldViaHttp(userAToken, show.showId(), List.of(show.seatIds().get(0)));
        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(simulateJson(bookingId, "UPI", code, "SUCCESS")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("SUCCESS"));

        mockMvc.perform(put("/api/v1/admin/coupons/" + couponId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(couponJson(code, "PERCENTAGE", 25.00, 120.00, 200.00,
                                now.minus(1, ChronoUnit.HOURS), now.plus(6, ChronoUnit.DAYS), 0, 2, true)))
                .andExpect(status().isBadRequest());

        // Set used_count=2 via another booking so usageLimit=1 hits USAGE_LIMIT_BELOW_USED_COUNT (400)
        long booking2 = createHoldViaHttp(userAToken, show.showId(), List.of(show.seatIds().get(1)));
        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(simulateJson(booking2, "CARD", code, "SUCCESS")))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/v1/admin/coupons/" + couponId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(couponJson(code, "PERCENTAGE", 25.00, 120.00, 200.00,
                                now.minus(1, ChronoUnit.HOURS), now.plus(6, ChronoUnit.DAYS), 1, 2, true)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("USAGE_LIMIT_BELOW_USED_COUNT"));

        mockMvc.perform(delete("/api/v1/admin/coupons/" + couponId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COUPON_IN_USE"));

        // Coupon referenced only by an active HOLD booking (zero coupon_usage rows) is also protected -> 409 COUPON_IN_USE
        String holdRefCode = ("HREF_" + tag).toUpperCase();
        long holdRefCouponId = createCouponAdmin(holdRefCode, "FLAT", 20.00, null, 0.00,
                now.minus(1, ChronoUnit.HOURS), now.plus(3, ChronoUnit.DAYS), 5, 1, true);
        long holdRefBookingId = createHoldViaHttp(userAToken, show.showId(), List.of(show.seatIds().get(2)));
        APP_JDBC.update("UPDATE public.bookings SET coupon_id = ? WHERE id = ?", holdRefCouponId, holdRefBookingId);

        mockMvc.perform(delete("/api/v1/admin/coupons/" + holdRefCouponId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COUPON_IN_USE"));

        mockMvc.perform(put("/api/v1/bookings/" + holdRefBookingId + "/cancel-hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isOk());

        for (String expectedAction : List.of("ADMIN_COUPON_CREATE", "ADMIN_COUPON_UPDATE", "ADMIN_COUPON_DELETE")) {
            Integer actionCount = APP_JDBC.queryForObject(
                    "SELECT COUNT(*) FROM public.audit_logs WHERE actor_user_id = ? AND action = ?",
                    Integer.class, adminId, expectedAction
            );
            assertThat(actionCount).isGreaterThanOrEqualTo(1);
        }
    }

    @Test
    void publicOffersPreviewMatrixDiscountMathAttemptSwitchingAndFailedNonConsumption() throws Exception {
        Instant now = Instant.now();
        String pctCode = ("PCT20_" + tag).toUpperCase();
        String flatCode = ("FLT50_" + tag).toUpperCase();
        String fullCode = ("FREE100_" + tag).toUpperCase();
        String expiredCode = ("EXP_" + tag).toUpperCase();
        String futureCode = ("FUT_" + tag).toUpperCase();
        String inactiveCode = ("OFF_" + tag).toUpperCase();
        String highMinCode = ("MIN300_" + tag).toUpperCase();

        // Active offers
        createCouponAdmin(pctCode, "PERCENTAGE", 20.00, 80.00, 100.00,
                now.minus(1, ChronoUnit.HOURS), now.plus(3, ChronoUnit.DAYS), 10, 1, true);
        createCouponAdmin(flatCode, "FLAT", 50.00, null, 0.00,
                now.minus(1, ChronoUnit.HOURS), now.plus(3, ChronoUnit.DAYS), 10, 1, true);
        createCouponAdmin(fullCode, "PERCENTAGE", 100.00, null, 0.00,
                now.minus(1, ChronoUnit.HOURS), now.plus(3, ChronoUnit.DAYS), 10, 1, true);
        // Min order 260 on ticketSubtotal=250 (even though 250+25=275 >= 260, minOrder checks ticketSubtotal!)
        createCouponAdmin(highMinCode, "FLAT", 40.00, null, 260.00,
                now.minus(1, ChronoUnit.HOURS), now.plus(3, ChronoUnit.DAYS), 10, 1, true);
        // Non-eligible offers
        createCouponAdmin(expiredCode, "FLAT", 40.00, null, 0.00,
                now.minus(3, ChronoUnit.DAYS), now.minus(1, ChronoUnit.HOURS), 10, 1, true);
        createCouponAdmin(futureCode, "FLAT", 40.00, null, 0.00,
                now.plus(1, ChronoUnit.DAYS), now.plus(5, ChronoUnit.DAYS), 10, 1, true);
        createCouponAdmin(inactiveCode, "FLAT", 40.00, null, 0.00,
                now.minus(1, ChronoUnit.HOURS), now.plus(3, ChronoUnit.DAYS), 10, 1, false);

        // Public GET /api/v1/offers only returns active in-window offers with no usageLimit/usedCount leaked
        MvcResult offersRes = mockMvc.perform(get("/api/v1/offers"))
                .andExpect(status().isOk())
                .andReturn();
        String offersBody = offersRes.getResponse().getContentAsString();
        JsonNode offersJson = jsonMapper.readTree(offersBody);
        List<String> returnedCodes = new ArrayList<>();
        for (JsonNode item : offersJson) {
            returnedCodes.add(item.get("code").asString());
            assertThat(item.has("usedCount")).isFalse();
            assertThat(item.has("usageLimit")).isFalse();
            assertThat(item.has("maxUsesPerUser")).isFalse();
        }
        assertThat(returnedCodes).contains(pctCode, flatCode, fullCode, highMinCode);
        assertThat(returnedCodes).doesNotContain(expiredCode, futureCode, inactiveCode);

        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("prev_" + tag, new BigDecimal("250.00"), 6);
        long bookingA = createHoldViaHttp(userAToken, show.showId(), List.of(show.seatIds().get(0), show.seatIds().get(1)));
        // 2 seats @ 250 = 500.00 subtotal + 50.00 fee = 550.00 payable
        // 20% of 550 = 110 -> capped at maxDiscount=80.00 -> finalTotal=470.00 (case-insensitive lookup!)
        mockMvc.perform(post("/api/v1/coupons/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + bookingA + ",\"code\":\" " + pctCode.toLowerCase() + " \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.code").value(pctCode))
                .andExpect(jsonPath("$.discountAmount").value(80.00))
                .andExpect(jsonPath("$.finalTotal").value(470.00));

        // 100% coupon -> discount=550.00, finalTotal=0.00
        mockMvc.perform(post("/api/v1/coupons/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + bookingA + ",\"code\":\"" + fullCode + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.discountAmount").value(550.00))
                .andExpect(jsonPath("$.finalTotal").value(0.00));

        // 1-seat hold (subtotal=250, fee=25): minOrder 260 fails on ticketSubtotal
        long booking1Seat = createHoldViaHttp(userAToken, show.showId(), List.of(show.seatIds().get(2)));
        mockMvc.perform(post("/api/v1/coupons/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + booking1Seat + ",\"code\":\"" + highMinCode + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COUPON_MIN_ORDER_NOT_MET"));

        // Invalid preview cases
        mockMvc.perform(post("/api/v1/coupons/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + bookingA + ",\"code\":\"" + expiredCode + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COUPON_EXPIRED"));

        mockMvc.perform(post("/api/v1/coupons/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + bookingA + ",\"code\":\"" + futureCode + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COUPON_NOT_APPLICABLE"));

        mockMvc.perform(post("/api/v1/coupons/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + bookingA + ",\"code\":\"" + inactiveCode + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COUPON_INACTIVE"));

        mockMvc.perform(post("/api/v1/coupons/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + bookingA + ",\"code\":\"DOES_NOT_EXIST\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COUPON_NOT_FOUND"));

        // Other user's booking -> 403
        mockMvc.perform(post("/api/v1/coupons/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + bookingA + ",\"code\":\"" + flatCode + "\"}"))
                .andExpect(status().isForbidden());

        // Preview never mutated bookings financial columns or consumed any coupon
        assertThat(APP_JDBC.queryForObject(
                "SELECT coupon_id FROM public.bookings WHERE id = ?", Long.class, bookingA
        )).isNull();
        assertThat(APP_JDBC.queryForObject(
                "SELECT discount_amount FROM public.bookings WHERE id = ?", BigDecimal.class, bookingA
        )).isEqualByComparingTo("0.00");
        assertThat(APP_JDBC.queryForObject(
                "SELECT COALESCE(SUM(used_count), 0) FROM public.coupons WHERE code IN (?, ?, ?)",
                Integer.class, pctCode, flatCode, fullCode
        )).isZero();

        // Non-trivial HALF_UP rounding (195.00 + 19.50 = 214.50; 15% = 32.175 -> 32.18; finalTotal = 182.32)
        // and FLAT > payableTotal clamping (500.00 flat on 214.50 -> discount=214.50, finalTotal=0.00)
        String halfUpCode = ("HALF_" + tag).toUpperCase();
        String clampFlatCode = ("CLAMP_" + tag).toUpperCase();
        String oneUseCode = ("ONE_" + tag).toUpperCase();
        createCouponAdmin(halfUpCode, "PERCENTAGE", 15.00, null, 0.00,
                now.minus(1, ChronoUnit.HOURS), now.plus(3, ChronoUnit.DAYS), 10, 1, true);
        createCouponAdmin(clampFlatCode, "FLAT", 500.00, null, 0.00,
                now.minus(1, ChronoUnit.HOURS), now.plus(3, ChronoUnit.DAYS), 10, 1, true);
        createCouponAdmin(oneUseCode, "FLAT", 25.00, null, 0.00,
                now.minus(1, ChronoUnit.HOURS), now.plus(3, ChronoUnit.DAYS), 1, 1, true);

        FixtureBuilder.ShowFixture roundingShow = fx.createShowWithSeats("rnd_" + tag, new BigDecimal("195.00"), 3);
        stringRedisTemplate.delete(RedisKeys.rateLimitHold(userAId));
        long roundingHold = createHoldViaHttp(userAToken, roundingShow.showId(), List.of(roundingShow.seatIds().get(0)));
        mockMvc.perform(post("/api/v1/coupons/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + roundingHold + ",\"code\":\"" + halfUpCode + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.discountAmount").value(32.18))
                .andExpect(jsonPath("$.finalTotal").value(182.32));

        mockMvc.perform(post("/api/v1/coupons/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + roundingHold + ",\"code\":\"" + clampFlatCode + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.discountAmount").value(214.50))
                .andExpect(jsonPath("$.finalTotal").value(0.00));

        // Exhausted coupon (usedCount == usageLimit) disappears from public GET /api/v1/offers
        MvcResult beforeRedeemOffers = mockMvc.perform(get("/api/v1/offers"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(beforeRedeemOffers.getResponse().getContentAsString()).contains(oneUseCode);

        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(simulateJson(roundingHold, "UPI", oneUseCode, "SUCCESS")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("SUCCESS"));

        MvcResult afterRedeemOffers = mockMvc.perform(get("/api/v1/offers"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode afterOffersJson = jsonMapper.readTree(afterRedeemOffers.getResponse().getContentAsString());
        List<String> afterCodes = new ArrayList<>();
        for (JsonNode item : afterOffersJson) {
            afterCodes.add(item.get("code").asString());
        }
        assertThat(afterCodes).doesNotContain(oneUseCode);

        // Expired HOLD preview -> 409 HOLD_EXPIRED
        FixtureBuilder.HoldFixture expiredPreviewHold = fx.createHoldBooking(
                userAId,
                roundingShow,
                List.of(roundingShow.seatIds().get(1)),
                BigDecimal.ZERO.setScale(2),
                null,
                now.minus(1, ChronoUnit.MINUTES)
        );
        mockMvc.perform(post("/api/v1/coupons/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + expiredPreviewHold.bookingId() + ",\"code\":\"" + flatCode + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("HOLD_EXPIRED"));

        // Failed, Cancelled, and Timed-Out payments with couponCode leave used_count and coupon_usage untouched
        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(simulateJson(booking1Seat, "UPI", flatCode, "FAILED")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("FAILED"))
                .andExpect(jsonPath("$.bookingStatus").value("FAILED"));

        long cancelledHold = createHoldViaHttp(userBToken, show.showId(), List.of(show.seatIds().get(4)));
        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userBToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(simulateJson(cancelledHold, "CARD", flatCode, "CANCELLED")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("CANCELLED"))
                .andExpect(jsonPath("$.bookingStatus").value("CANCELLED"));

        long timedOutHold = createHoldViaHttp(userBToken, show.showId(), List.of(show.seatIds().get(5)));
        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userBToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(simulateJson(timedOutHold, "NET_BANKING", flatCode, "TIMED_OUT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("TIMED_OUT"))
                .andExpect(jsonPath("$.bookingStatus").value("EXPIRED"));

        assertThat(APP_JDBC.queryForObject(
                "SELECT used_count FROM public.coupons WHERE code = ?", Integer.class, flatCode
        )).isZero();
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.coupon_usage cu INNER JOIN public.coupons c ON c.id = cu.coupon_id WHERE c.code = ?",
                Integer.class, flatCode
        )).isZero();

        // Booking not HOLD -> preview 409
        mockMvc.perform(post("/api/v1/coupons/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + booking1Seat + ",\"code\":\"" + flatCode + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_NOT_IN_HOLD"));

        // Switching coupon A -> B and A -> none on HOLD bookings recomputes strictly from pre-coupon subtotal
        FixtureBuilder.ShowFixture switchShow = fx.createShowWithSeats("sw_" + tag, new BigDecimal("250.00"), 3);
        stringRedisTemplate.delete(RedisKeys.rateLimitHold(userAId));
        long switchAB = createHoldViaHttp(userAToken, switchShow.showId(), List.of(switchShow.seatIds().get(0)));
        // Attach coupon A (pctCode) to the HOLD booking with discounted total, then pay with coupon B (flatCode)
        long pctCouponId = APP_JDBC.queryForObject("SELECT id FROM public.coupons WHERE code = ?", Long.class, pctCode);
        APP_JDBC.update(
                "UPDATE public.bookings SET coupon_id = ?, discount_amount = 55.00, total_price = 220.00 WHERE id = ?",
                pctCouponId, switchAB
        );
        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(simulateJson(switchAB, "UPI", flatCode, "SUCCESS")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("SUCCESS"))
                .andExpect(jsonPath("$.amountPaid").value(225.00));

        // Switch coupon A -> none (couponCode = null) clears prior HOLD coupon and charges 250 + 25 = 275.00
        long switchNone = createHoldViaHttp(userAToken, switchShow.showId(), List.of(switchShow.seatIds().get(1)));
        APP_JDBC.update(
                "UPDATE public.bookings SET coupon_id = ?, discount_amount = 55.00, total_price = 220.00 WHERE id = ?",
                pctCouponId, switchNone
        );
        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(simulateJson(switchNone, "UPI", null, "SUCCESS")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("SUCCESS"))
                .andExpect(jsonPath("$.amountPaid").value(275.00));
        assertThat(APP_JDBC.queryForObject(
                "SELECT coupon_id FROM public.bookings WHERE id = ?", Long.class, switchNone
        )).isNull();
        assertThat(APP_JDBC.queryForObject(
                "SELECT discount_amount FROM public.bookings WHERE id = ?", BigDecimal.class, switchNone
        )).isEqualByComparingTo("0.00");

        // Failed coupon attempt rolls back, and retrying with a valid coupon succeeds
        long switchBooking = createHoldViaHttp(userAToken, show.showId(), List.of(show.seatIds().get(3)));
        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(simulateJson(switchBooking, "UPI", expiredCode, "SUCCESS")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COUPON_EXPIRED"));

        mockMvc.perform(post("/api/v1/payments/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(simulateJson(switchBooking, "UPI", halfUpCode, "SUCCESS")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("SUCCESS"))
                .andExpect(jsonPath("$.amountPaid").value(233.75));
    }

    @Test
    void test115And116_concurrentGlobalAndPerUserCouponLimitRacesAndLedgerParity() throws Exception {
        Instant now = Instant.now();
        String globalRaceCode = ("GLB1_" + tag).toUpperCase();
        String perUserRaceCode = ("USR1_" + tag).toUpperCase();
        long globalCouponId = createCouponAdmin(globalRaceCode, "FLAT", 40.00, null, 0.00,
                now.minus(1, ChronoUnit.HOURS), now.plus(3, ChronoUnit.DAYS), 1, 5, true);
        long perUserCouponId = createCouponAdmin(perUserRaceCode, "FLAT", 40.00, null, 0.00,
                now.minus(1, ChronoUnit.HOURS), now.plus(3, ChronoUnit.DAYS), 10, 1, true);

        // 8 distinct users hold separate seats on the same show and race for usage_limit=1
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("race_" + tag, new BigDecimal("200.00"), 12);
        List<String> tokens = new ArrayList<>();
        List<Long> bookingIds = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            String email = "race_" + i + "_" + tag + "@cinepulse.local";
            registerCustomer(email);
            String tok = loginMobile(email);
            tokens.add(tok);
            bookingIds.add(createHoldViaHttp(tok, show.showId(), List.of(show.seatIds().get(i))));
        }

        int threads = 8;
        CyclicBarrier barrier = new CyclicBarrier(threads);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<Integer>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            final int idx = i;
            futures.add(pool.submit((Callable<Integer>) () -> {
                barrier.await(15, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/v1/payments/simulate")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.get(idx))
                                .header("Idempotency-Key", UUID.randomUUID().toString())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(simulateJson(bookingIds.get(idx), "UPI", globalRaceCode, "SUCCESS")))
                        .andReturn().getResponse().getStatus();
            }));
        }
        pool.shutdown();
        assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();

        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> f : futures) {
            statuses.add(f.get());
        }
        assertThat(statuses.stream().filter(s -> s == 200).count()).isEqualTo(1);
        assertThat(statuses.stream().filter(s -> s == 409).count()).isEqualTo(7);

        // Verify ledger parity and that losing bookings remain HOLD with 0 payments
        assertThat(APP_JDBC.queryForObject(
                "SELECT used_count FROM public.coupons WHERE id = ?", Integer.class, globalCouponId
        )).isEqualTo(1);
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.coupon_usage WHERE coupon_id = ?", Integer.class, globalCouponId
        )).isEqualTo(1);
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.bookings WHERE id IN (" + joinIds(bookingIds) + ") AND status = 'HOLD'",
                Integer.class
        )).isEqualTo(7);
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.payments p INNER JOIN public.bookings b ON b.id = p.booking_id WHERE b.id IN (" + joinIds(bookingIds) + ") AND b.status = 'HOLD'",
                Integer.class
        )).isZero();

        // Preview on exhausted coupon -> COUPON_LIMIT_REACHED
        long remainingHold = bookingIds.stream()
                .filter(id -> "HOLD".equals(APP_JDBC.queryForObject(
                        "SELECT status FROM public.bookings WHERE id = ?", String.class, id)))
                .findFirst().orElseThrow();
        int loserIdx = bookingIds.indexOf(remainingHold);
        mockMvc.perform(post("/api/v1/coupons/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.get(loserIdx))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + remainingHold + ",\"code\":\"" + globalRaceCode + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COUPON_LIMIT_REACHED"));

        // Per-user limit race: same user creates 4 holds and fires 4 concurrent SUCCESS calls using perUserRaceCode
        List<Long> userAHolds = new ArrayList<>();
        for (int i = 8; i < 12; i++) {
            userAHolds.add(createHoldViaHttp(userAToken, show.showId(), List.of(show.seatIds().get(i))));
        }
        CyclicBarrier userBarrier = new CyclicBarrier(4);
        ExecutorService userPool = Executors.newFixedThreadPool(4);
        List<Future<Integer>> userFutures = new ArrayList<>();
        for (Long bkId : userAHolds) {
            userFutures.add(userPool.submit(() -> {
                userBarrier.await(15, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/v1/payments/simulate")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                                .header("Idempotency-Key", UUID.randomUUID().toString())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(simulateJson(bkId, "CARD", perUserRaceCode, "SUCCESS")))
                        .andReturn().getResponse().getStatus();
            }));
        }
        userPool.shutdown();
        assertThat(userPool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();

        List<Integer> userStatuses = new ArrayList<>();
        for (Future<Integer> f : userFutures) {
            userStatuses.add(f.get());
        }
        assertThat(userStatuses.stream().filter(s -> s == 200).count()).isEqualTo(1);
        assertThat(userStatuses.stream().filter(s -> s == 409).count()).isEqualTo(3);

        assertThat(APP_JDBC.queryForObject(
                "SELECT used_count FROM public.coupons WHERE id = ?", Integer.class, perUserCouponId
        )).isEqualTo(1);
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.coupon_usage WHERE coupon_id = ? AND user_id = ?",
                Integer.class, perUserCouponId, userAId
        )).isEqualTo(1);

        // Preview per-user exhausted -> COUPON_USER_LIMIT_REACHED
        long userAHoldLeft = userAHolds.stream()
                .filter(id -> "HOLD".equals(APP_JDBC.queryForObject(
                        "SELECT status FROM public.bookings WHERE id = ?", String.class, id)))
                .findFirst().orElseThrow();
        mockMvc.perform(post("/api/v1/coupons/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + userAHoldLeft + ",\"code\":\"" + perUserRaceCode + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COUPON_USER_LIMIT_REACHED"));
    }

    private long createCouponAdmin(
            String code,
            String discountType,
            double discountValue,
            Double maxDiscount,
            double minOrderAmount,
            Instant validFrom,
            Instant validUntil,
            int usageLimit,
            int maxUsesPerUser,
            boolean isActive
    ) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/admin/coupons")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(couponJson(code, discountType, discountValue, maxDiscount, minOrderAmount,
                                validFrom, validUntil, usageLimit, maxUsesPerUser, isActive)))
                .andExpect(status().isCreated())
                .andReturn();
        return jsonMapper.readTree(res.getResponse().getContentAsString()).get("id").asLong();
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

    private long registerCustomer(String email) {
        String hash = new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, 12).encode("Password123");
        Long userId = APP_JDBC.queryForObject(
                "SELECT user_id FROM public.fn_register_customer(?, ?, ?, NULL)",
                Long.class, "Customer " + email.substring(0, 6), email, hash
        );
        APP_JDBC.update(
                "UPDATE public.users SET whatsapp_number = '+919876543210', whatsapp_opt_in = TRUE, whatsapp_opted_in_at = NOW(), whatsapp_consent_source = 'REGISTRATION' WHERE id = ?",
                userId
        );
        return userId;
    }

    private String loginMobile(String email) throws Exception {
        int octet = IP_SEQ.incrementAndGet();
        String ip = "10.21." + (octet / 250) + "." + (octet % 250 + 1);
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

    private String couponJson(
            String code,
            String discountType,
            double discountValue,
            Double maxDiscount,
            double minOrderAmount,
            Instant validFrom,
            Instant validUntil,
            int usageLimit,
            int maxUsesPerUser,
            boolean isActive
    ) throws Exception {
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("code", code);
        body.put("description", "Promo " + code);
        body.put("discountType", discountType);
        body.put("discountValue", discountValue);
        if (maxDiscount != null) {
            body.put("maxDiscount", maxDiscount);
        }
        body.put("minOrderAmount", minOrderAmount);
        body.put("validFrom", validFrom.toString());
        body.put("validUntil", validUntil.toString());
        body.put("usageLimit", usageLimit);
        body.put("maxUsesPerUser", maxUsesPerUser);
        body.put("isActive", isActive);
        return jsonMapper.writeValueAsString(body);
    }

    private String simulateJson(long bookingId, String method, String couponCode, String outcome) throws Exception {
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("bookingId", bookingId);
        body.put("paymentMethod", method);
        if (couponCode != null) {
            body.put("couponCode", couponCode);
        }
        body.put("simulateOutcome", outcome);
        return jsonMapper.writeValueAsString(body);
    }

    private static String joinIds(List<Long> ids) {
        return String.join(",", ids.stream().map(String::valueOf).toList());
    }
}
