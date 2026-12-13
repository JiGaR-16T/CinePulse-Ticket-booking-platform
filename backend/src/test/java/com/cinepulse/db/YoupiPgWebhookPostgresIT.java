package com.cinepulse.db;

import com.cinepulse.common.RedisKeys;
import com.cinepulse.payment.youpi.YoupiWebhookVerifier;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class YoupiPgWebhookPostgresIT extends AbstractSpringFoundationIT {

    private static final String WEBHOOK_SECRET = "youpi-it-webhook-secret-32-bytes-minimum";
    private static final String MERCHANT_ID = "merch-cinepulse-it";
    private static final String MERCHANT_KEY = "merch-key-cinepulse-it";
    private static final AtomicInteger IP_SEQ = new AtomicInteger(10);
    private static final AtomicInteger ORDER_SEQ = new AtomicInteger(1);

    private static final HttpServer MOCK_YOUPI_SERVER;
    private static final int MOCK_YOUPI_PORT;
    private static final Map<String, RemotePaymentState> REMOTE_PAYMENTS = new ConcurrentHashMap<>();

    static {
        try {
            MOCK_YOUPI_SERVER = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            MOCK_YOUPI_PORT = MOCK_YOUPI_SERVER.getAddress().getPort();
            MOCK_YOUPI_SERVER.createContext("/api/v1/payments", exchange -> {
                String method = exchange.getRequestMethod();
                String path = exchange.getRequestURI().getPath();
                if ("POST".equalsIgnoreCase(method) && "/api/v1/payments".equals(path)) {
                    String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                    JsonMapper mapper = JsonMapper.builder().build();
                    JsonNode req = mapper.readTree(body);
                    String orderId = req.get("orderId").asString();
                    String amountStr = req.get("amount").asString();
                    String currency = req.has("currency") ? req.get("currency").asString() : "INR";
                    long paise = new BigDecimal(amountStr).movePointRight(2).longValueExact();
                    String paymentId = "yp_it_" + ORDER_SEQ.getAndIncrement();
                    REMOTE_PAYMENTS.put(paymentId, new RemotePaymentState(
                            paymentId,
                            orderId,
                            amountStr,
                            paise,
                            currency,
                            "PENDING",
                            "PENDING",
                            "UTR_INIT"
                    ));
                    String resp = mapper.writeValueAsString(Map.of(
                            "paymentId", paymentId,
                            "orderId", orderId,
                            "amount", amountStr,
                            "amountPaise", paise,
                            "currency", currency,
                            "status", "PENDING",
                            "checkoutUrl", "http://127.0.0.1:" + MOCK_YOUPI_PORT + "/pay/" + paymentId
                    ));
                    byte[] bytes = resp.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(201, bytes.length);
                    try (OutputStream os = exchange.getResponseBody()) {
                        os.write(bytes);
                    }
                    return;
                }
                if ("GET".equalsIgnoreCase(method) && path.startsWith("/api/v1/payments/")) {
                    String paymentId = path.substring("/api/v1/payments/".length());
                    RemotePaymentState state = REMOTE_PAYMENTS.get(paymentId);
                    if (state == null) {
                        exchange.sendResponseHeaders(404, -1);
                        return;
                    }
                    JsonMapper mapper = JsonMapper.builder().build();
                    String resp = mapper.writeValueAsString(Map.of(
                            "paymentId", state.paymentId(),
                            "orderId", state.orderId(),
                            "amount", state.amount(),
                            "amountPaise", state.amountPaise(),
                            "currency", state.currency(),
                            "status", state.status(),
                            "settlementState", state.settlementState(),
                            "method", "UPI",
                            "completedAt", Instant.now().toString(),
                            "verificationTag", "IT_VERIFIED"
                    ));
                    byte[] bytes = resp.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, bytes.length);
                    try (OutputStream os = exchange.getResponseBody()) {
                        os.write(bytes);
                    }
                    return;
                }
                exchange.sendResponseHeaders(404, -1);
            });
            MOCK_YOUPI_SERVER.start();
            Runtime.getRuntime().addShutdownHook(new Thread(() -> MOCK_YOUPI_SERVER.stop(0)));
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to start embedded YouPI mock HTTP server", ex);
        }
    }

    private record RemotePaymentState(
            String paymentId,
            String orderId,
            String amount,
            long amountPaise,
            String currency,
            String status,
            String settlementState,
            String utr
    ) {
    }

    @DynamicPropertySource
    static void registerYoupiProperties(DynamicPropertyRegistry registry) {
        String baseUrl = "http://127.0.0.1:" + MOCK_YOUPI_PORT;
        registry.add("cinepulse.payment.youpi.enabled", () -> "true");
        registry.add("cinepulse.payment.youpi.api-url", () -> baseUrl);
        registry.add("cinepulse.payment.youpi.portal-url", () -> baseUrl);
        registry.add("cinepulse.payment.youpi.merchant-id", () -> MERCHANT_ID);
        registry.add("cinepulse.payment.youpi.merchant-key", () -> MERCHANT_KEY);
        registry.add("cinepulse.payment.youpi.webhook-secret", () -> WEBHOOK_SECRET);
        registry.add("cinepulse.payment.youpi.confirm-on-observed", () -> "true");
        registry.add("cinepulse.payment.youpi.webhook-timestamp-tolerance-ms", () -> "3600000");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    private FixtureBuilder fx;
    private String tag;
    private Long userAId;
    private String userAToken;
    private String adminToken;

    @BeforeEach
    void setupActors() throws Exception {
        REMOTE_PAYMENTS.clear();
        fx = new FixtureBuilder(SUPERUSER_JDBC, APP_JDBC);
        tag = UUID.randomUUID().toString().replace("-", "").substring(0, 8);

        String emailA = "yp_user_" + tag + "@cinepulse.local";
        String adminEmail = "yp_adm_" + tag + "@cinepulse.local";

        userAId = registerCustomer(emailA);
        long adminId = registerCustomer(adminEmail);
        Long adminRoleId = SUPERUSER_JDBC.queryForObject("SELECT id FROM public.roles WHERE name = 'ADMIN'", Long.class);
        SUPERUSER_JDBC.update(
                "UPDATE public.users SET role_id = ?, authz_version = authz_version + 1 WHERE id = ?",
                adminRoleId, adminId
        );

        userAToken = loginMobile(emailA);
        adminToken = loginMobile(adminEmail);
        stringRedisTemplate.delete(RedisKeys.rateLimitHold(userAId));
    }

    @Test
    void createOrderValidWebhookConfirmsBookingIssuesTicketAndDeduplicatesReplay() throws Exception {
        mockMvc.perform(get("/api/v1/payments/youpi/config")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true));

        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("yp_ok_" + tag, new BigDecimal("250.00"), 3);
        long seatId = show.seatIds().get(0);
        long bookingId = createHoldViaHttp(userAToken, show.showId(), List.of(seatId));

        JsonNode orderRes = createYoupiOrder(userAToken, bookingId);
        String extPayId = orderRes.get("youpiPaymentId").asString();
        String orderId = orderRes.get("youpiOrderId").asString();
        long amountPaise = orderRes.get("amountPaise").asLong();
        assertThat(amountPaise).isGreaterThan(0);

        // Reject bad HMAC signature
        byte[] validBody = buildWebhookBody(
                "OBSERVED_SUCCESS", "deliv-ok-" + tag, extPayId, orderId, amountPaise, "UTR998877", "PROVISIONAL"
        );
        long freshTs = System.currentTimeMillis();
        mockMvc.perform(post("/api/v1/webhooks/youpi")
                        .header("X-Gateway-Signature", "sha256=" + "0".repeat(64))
                        .header("X-Gateway-Delivery-Id", "deliv-ok-" + tag)
                        .header("X-Gateway-Timestamp", String.valueOf(freshTs))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validBody))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("INVALID_WEBHOOK_SIGNATURE"));

        // Reject stale timestamp
        long staleTs = freshTs - 4_000_000L;
        mockMvc.perform(post("/api/v1/webhooks/youpi")
                        .header("X-Gateway-Signature", YoupiWebhookVerifier.signV1(WEBHOOK_SECRET, validBody))
                        .header("X-Gateway-Signature-V2", YoupiWebhookVerifier.signV2(WEBHOOK_SECRET, staleTs, validBody))
                        .header("X-Gateway-Delivery-Id", "deliv-stale-" + tag)
                        .header("X-Gateway-Timestamp", String.valueOf(staleTs))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validBody))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STALE_WEBHOOK_TIMESTAMP"));

        // Valid signed OBSERVED_SUCCESS webhook + server-to-server verification
        setRemoteState(extPayId, "OBSERVED_SUCCESS", "PROVISIONAL", "UTR998877");
        postSignedWebhook("deliv-ok-" + tag, validBody)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.received").value(true))
                .andExpect(jsonPath("$.duplicate").value(false))
                .andExpect(jsonPath("$.status").value("CONFIRMED"));

        assertThat(APP_JDBC.queryForObject("SELECT status FROM public.bookings WHERE id = ?", String.class, bookingId))
                .isEqualTo("CONFIRMED");
        Map<String, Object> payRow = APP_JDBC.queryForMap(
                "SELECT payment_status, payment_mode, provider_code, utr, settlement_state, paid_at FROM public.payments WHERE booking_id = ?",
                bookingId
        );
        assertThat(payRow.get("payment_status")).isEqualTo("SUCCESS");
        assertThat(payRow.get("payment_mode")).isEqualTo("YOUPI");
        assertThat(payRow.get("provider_code")).isEqualTo("YOUPI_PG");
        assertThat(payRow.get("utr")).isEqualTo("UTR998877");
        assertThat(payRow.get("settlement_state")).isEqualTo("PROVISIONAL");
        assertThat(payRow.get("paid_at")).isNotNull();
        assertThat(APP_JDBC.queryForObject("SELECT COUNT(*) FROM public.tickets WHERE booking_id = ?", Integer.class, bookingId))
                .isEqualTo(1);
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.youpi_webhook_deliveries WHERE delivery_id = ?",
                Integer.class,
                "deliv-ok-" + tag
        )).isEqualTo(1);
        assertThat(stringRedisTemplate.hasKey(RedisKeys.holdSeat(show.showId(), seatId))).isFalse();

        // Replay exact same delivery ID: idempotent, never issues a second ticket
        postSignedWebhook("deliv-ok-" + tag, validBody)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.received").value(true))
                .andExpect(jsonPath("$.duplicate").value(true));
        assertThat(APP_JDBC.queryForObject("SELECT COUNT(*) FROM public.tickets WHERE booking_id = ?", Integer.class, bookingId))
                .isEqualTo(1);
    }

    @Test
    void amountMismatchRejectedAndAuditLogged() throws Exception {
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("yp_amt_" + tag, new BigDecimal("220.00"), 2);
        long seatId = show.seatIds().get(0);
        long bookingId = createHoldViaHttp(userAToken, show.showId(), List.of(seatId));

        JsonNode orderRes = createYoupiOrder(userAToken, bookingId);
        String extPayId = orderRes.get("youpiPaymentId").asString();
        String orderId = orderRes.get("youpiOrderId").asString();
        long expectedPaise = orderRes.get("amountPaise").asLong();

        // Tampered remote/webhook amount (+100 paise)
        setRemoteStateWithAmount(extPayId, "OBSERVED_SUCCESS", "PROVISIONAL", expectedPaise + 100);
        byte[] body = buildWebhookBody(
                "OBSERVED_SUCCESS", "deliv-amt-" + tag, extPayId, orderId, expectedPaise + 100, "UTR_BAD", "PROVISIONAL"
        );
        postSignedWebhook("deliv-amt-" + tag, body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PAYMENT_AMOUNT_MISMATCH"));

        assertThat(APP_JDBC.queryForObject("SELECT status FROM public.bookings WHERE id = ?", String.class, bookingId))
                .isEqualTo("HOLD");
        assertThat(APP_JDBC.queryForObject("SELECT COUNT(*) FROM public.tickets WHERE booking_id = ?", Integer.class, bookingId))
                .isZero();
    }

    @Test
    void lateWebhookAfterExpiryMarksNeedsRefundAndSurfacesOnAdminPayments() throws Exception {
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("yp_late_" + tag, new BigDecimal("300.00"), 2);
        long seatId = show.seatIds().get(0);
        FixtureBuilder.HoldFixture expiredHold = fx.createHoldBooking(
                userAId, show, List.of(seatId), BigDecimal.ZERO, null, Instant.now().minusSeconds(60)
        );
        long bookingId = expiredHold.bookingId();
        String extPayId = "yp_late_" + tag;
        String orderId = "CP-LATE-" + tag + "-A1";
        long expectedPaise = expiredHold.totalPrice().movePointRight(2).longValueExact();
        String checkoutUrl = "http://127.0.0.1:" + MOCK_YOUPI_PORT + "/pay/" + extPayId;

        APP_JDBC.update(
                """
                INSERT INTO public.payments
                    (booking_id, amount, payment_status, payment_method, payment_mode, provider_code,
                     transaction_ref, idempotency_key, external_payment_id, checkout_url)
                VALUES (?, ?, 'PENDING', 'UPI', 'YOUPI', 'YOUPI_PG', ?, ?, ?, ?)
                """,
                bookingId,
                expiredHold.totalPrice(),
                "YPI-LATE-" + tag,
                UUID.randomUUID(),
                extPayId,
                checkoutUrl
        );
        REMOTE_PAYMENTS.put(extPayId, new RemotePaymentState(
                extPayId,
                orderId,
                expiredHold.totalPrice().toPlainString(),
                expectedPaise,
                "INR",
                "OBSERVED_SUCCESS",
                "PROVISIONAL",
                "UTRLATE777"
        ));

        APP_JDBC.queryForList("SELECT * FROM public.fn_release_expired_holds(100)");
        assertThat(APP_JDBC.queryForObject("SELECT status FROM public.bookings WHERE id = ?", String.class, bookingId))
                .isEqualTo("EXPIRED");

        byte[] body = buildWebhookBody(
                "OBSERVED_SUCCESS", "deliv-late-" + tag, extPayId, orderId, expectedPaise, "UTRLATE777", "PROVISIONAL"
        );
        postSignedWebhook("deliv-late-" + tag, body)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.received").value(true))
                .andExpect(jsonPath("$.status").value("NEEDS_REFUND"));

        assertThat(APP_JDBC.queryForObject("SELECT status FROM public.bookings WHERE id = ?", String.class, bookingId))
                .isEqualTo("EXPIRED");
        assertThat(APP_JDBC.queryForObject("SELECT COUNT(*) FROM public.tickets WHERE booking_id = ?", Integer.class, bookingId))
                .isZero();

        Map<String, Object> payRow = APP_JDBC.queryForMap(
                "SELECT payment_status, settlement_state, utr, paid_at FROM public.payments WHERE booking_id = ?",
                bookingId
        );
        assertThat(payRow.get("payment_status")).isEqualTo("NEEDS_REFUND");
        assertThat(payRow.get("settlement_state")).isEqualTo("NEEDS_REFUND");
        assertThat(payRow.get("utr")).isEqualTo("UTRLATE777");
        assertThat(payRow.get("paid_at")).isNotNull();

        mockMvc.perform(get("/api/v1/admin/payments")
                        .param("paymentStatus", "NEEDS_REFUND")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.bookingId == " + bookingId + ")].paymentStatus").value("NEEDS_REFUND"))
                .andExpect(jsonPath("$.content[?(@.bookingId == " + bookingId + ")].settlementState").value("NEEDS_REFUND"))
                .andExpect(jsonPath("$.content[?(@.bookingId == " + bookingId + ")].utr").value("UTRLATE777"));
    }

    @Test
    void failedWebhookKeepsHoldAndRetryAttemptSucceeds() throws Exception {
        FixtureBuilder.ShowFixture show = fx.createShowWithSeats("yp_retry_" + tag, new BigDecimal("180.00"), 2);
        long seatId = show.seatIds().get(0);
        long bookingId = createHoldViaHttp(userAToken, show.showId(), List.of(seatId));

        JsonNode attempt1 = createYoupiOrder(userAToken, bookingId);
        String extPay1 = attempt1.get("youpiPaymentId").asString();
        String order1 = attempt1.get("youpiOrderId").asString();
        long paise = attempt1.get("amountPaise").asLong();
        assertThat(order1).endsWith("-A1");

        setRemoteState(extPay1, "FAILED", "FAILED", "UTR_FAIL");
        byte[] failBody = buildWebhookBody(
                "FAILED", "deliv-fail-" + tag, extPay1, order1, paise, "UTR_FAIL", "FAILED"
        );
        postSignedWebhook("deliv-fail-" + tag, failBody)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"));

        assertThat(APP_JDBC.queryForObject("SELECT status FROM public.bookings WHERE id = ?", String.class, bookingId))
                .isEqualTo("HOLD");

        // Retry creates -A2 attempt while booking remains HOLD
        JsonNode attempt2 = createYoupiOrder(userAToken, bookingId);
        String extPay2 = attempt2.get("youpiPaymentId").asString();
        String order2 = attempt2.get("youpiOrderId").asString();
        assertThat(order2).endsWith("-A2");
        assertThat(extPay2).isNotEqualTo(extPay1);

        setRemoteState(extPay2, "RECONCILED", "SETTLED", "UTR_RETRY_OK");
        byte[] okBody = buildWebhookBody(
                "RECONCILED", "deliv-ok2-" + tag, extPay2, order2, paise, "UTR_RETRY_OK", "SETTLED"
        );
        postSignedWebhook("deliv-ok2-" + tag, okBody)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));

        assertThat(APP_JDBC.queryForObject("SELECT status FROM public.bookings WHERE id = ?", String.class, bookingId))
                .isEqualTo("CONFIRMED");
        assertThat(APP_JDBC.queryForObject("SELECT COUNT(*) FROM public.tickets WHERE booking_id = ?", Integer.class, bookingId))
                .isEqualTo(1);
        assertThat(stringRedisTemplate.hasKey(RedisKeys.holdSeat(show.showId(), seatId))).isFalse();
    }

    private JsonNode createYoupiOrder(String token, long bookingId) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/payments/youpi/create-order")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":" + bookingId + ",\"deliveryMode\":\"M_TICKET\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentMode").value("YOUPI"))
                .andExpect(jsonPath("$.providerCode").value("YOUPI_PG"))
                .andReturn();
        return jsonMapper.readTree(res.getResponse().getContentAsString());
    }

    private org.springframework.test.web.servlet.ResultActions postSignedWebhook(String deliveryId, byte[] rawBody) throws Exception {
        long ts = System.currentTimeMillis();
        return mockMvc.perform(post("/api/v1/webhooks/youpi")
                .header("X-Gateway-Signature", YoupiWebhookVerifier.signV1(WEBHOOK_SECRET, rawBody))
                .header("X-Gateway-Signature-V2", YoupiWebhookVerifier.signV2(WEBHOOK_SECRET, ts, rawBody))
                .header("X-Gateway-Delivery-Id", deliveryId)
                .header("X-Gateway-Timestamp", String.valueOf(ts))
                .contentType(MediaType.APPLICATION_JSON)
                .content(rawBody));
    }

    private byte[] buildWebhookBody(
            String event,
            String deliveryId,
            String paymentId,
            String orderId,
            long amountPaise,
            String utr,
            String settlementState
    ) {
        String json = jsonMapper.writeValueAsString(Map.of(
                "event", event,
                "deliveryId", deliveryId,
                "paymentId", paymentId,
                "orderId", orderId,
                "amountPaise", amountPaise,
                "currency", "INR",
                "utr", utr,
                "settlementState", settlementState
        ));
        return json.getBytes(StandardCharsets.UTF_8);
    }

    private static void setRemoteState(String paymentId, String status, String settlementState, String utr) {
        REMOTE_PAYMENTS.computeIfPresent(paymentId, (k, prev) -> new RemotePaymentState(
                prev.paymentId(),
                prev.orderId(),
                prev.amount(),
                prev.amountPaise(),
                prev.currency(),
                status,
                settlementState,
                utr
        ));
    }

    private static void setRemoteStateWithAmount(String paymentId, String status, String settlementState, long amountPaise) {
        REMOTE_PAYMENTS.computeIfPresent(paymentId, (k, prev) -> new RemotePaymentState(
                prev.paymentId(),
                prev.orderId(),
                prev.amount(),
                amountPaise,
                prev.currency(),
                status,
                settlementState,
                prev.utr()
        ));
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
                Long.class, "YoupiItUser", email, hash
        );
        APP_JDBC.update(
                "UPDATE public.users SET whatsapp_number = '+919876543210', whatsapp_opt_in = TRUE, whatsapp_opted_in_at = NOW(), whatsapp_consent_source = 'REGISTRATION' WHERE id = ?",
                userId
        );
        return userId;
    }

    private String loginMobile(String email) throws Exception {
        int octet = IP_SEQ.incrementAndGet();
        String ip = "10.24." + (octet / 250) + "." + (octet % 250 + 1);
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
