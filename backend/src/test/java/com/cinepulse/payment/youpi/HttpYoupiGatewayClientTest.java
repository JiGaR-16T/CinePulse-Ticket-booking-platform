package com.cinepulse.payment.youpi;

import com.cinepulse.config.AppProperties;
import com.cinepulse.payment.youpi.YoupiGatewayClient.YoupiOrderRequest;
import com.cinepulse.payment.youpi.YoupiGatewayClient.YoupiOrderResponse;
import com.cinepulse.payment.youpi.YoupiGatewayClient.YoupiRemotePayment;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class HttpYoupiGatewayClientTest {

    private HttpServer server;
    private HttpYoupiGatewayClient client;
    private final AtomicReference<String> lastMerchantId = new AtomicReference<>();
    private final AtomicReference<String> lastMerchantKey = new AtomicReference<>();
    private final AtomicReference<String> lastIdempotencyKey = new AtomicReference<>();

    @BeforeEach
    void setup() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();

        server.createContext("/api/v1/payments", exchange -> {
            lastMerchantId.set(exchange.getRequestHeaders().getFirst("X-Merchant-Id"));
            lastMerchantKey.set(exchange.getRequestHeaders().getFirst("X-Merchant-Key"));
            lastIdempotencyKey.set(exchange.getRequestHeaders().getFirst("Idempotency-Key"));

            String body;
            if ("POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                body = """
                        {
                          "paymentId": "youpi-pay-001",
                          "orderId": "CP-ORD-1-A1",
                          "amount": "499.00",
                          "amountPaise": "49900",
                          "currency": "INR",
                          "status": "INITIATED",
                          "checkoutUrl": "http://localhost:7000/checkout/youpi-pay-001"
                        }
                        """;
            } else {
                body = """
                        {
                          "paymentId": "youpi-pay-001",
                          "orderId": "CP-ORD-1-A1",
                          "amount": "499.00",
                          "amountPaise": "49900",
                          "currency": "INR",
                          "status": "OBSERVED_SUCCESS",
                          "settlementState": "NOT_RECONCILED",
                          "method": "UPI",
                          "verificationTag": "ANDROID_OBSERVER"
                        }
                        """;
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();

        AppProperties props = new AppProperties(
                new AppProperties.Booking(10, 10, 2, new BigDecimal("0.10"), new BigDecimal("150.00"), 15),
                new AppProperties.Payment("MOCK", new AppProperties.Youpi(
                        true,
                        "http://127.0.0.1:" + port,
                        "http://localhost:7000",
                        "merchant-uuid-1",
                        "merchant-secret-key",
                        "webhook-secret-key-at-least-32-chars",
                        true,
                        3_600_000L,
                        2000,
                        5000
                )),
                new AppProperties.Whatsapp("MOCK", false, false, "", "", "", "", "", false, "tpl", 5000, 10000, 120),
                new AppProperties.Security("jwt", "pepper", Map.of(1, "k"), 1, List.of("http://localhost:5173"),
                        List.of("https://localhost"), false, 15, 7, 60, 10, 5)
        );
        client = new HttpYoupiGatewayClient(props, JsonMapper.builder().build());
    }

    @AfterEach
    void teardown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void createsAndVerifiesPaymentUsingExactPaiseAndHeaders() {
        YoupiOrderResponse created = client.createPayment(new YoupiOrderRequest(
                "CP-ORD-1-A1",
                "499.00",
                "INR",
                null,
                "idem-uuid-1",
                Map.of("bookingId", 42)
        ));

        assertThat(lastMerchantId.get()).isEqualTo("merchant-uuid-1");
        assertThat(lastMerchantKey.get()).isEqualTo("merchant-secret-key");
        assertThat(lastIdempotencyKey.get()).isEqualTo("idem-uuid-1");
        assertThat(created.paymentId()).isEqualTo("youpi-pay-001");
        assertThat(created.amountPaise()).isEqualTo(49900L);
        assertThat(created.checkoutUrl()).isEqualTo("http://localhost:7000/checkout/youpi-pay-001");

        YoupiRemotePayment remote = client.getPayment("youpi-pay-001");
        assertThat(lastMerchantKey.get()).isEqualTo("merchant-secret-key");
        assertThat(remote.status()).isEqualTo("OBSERVED_SUCCESS");
        assertThat(remote.amountPaise()).isEqualTo(49900L);
        assertThat(remote.settlementState()).isEqualTo("NOT_RECONCILED");
    }
}
