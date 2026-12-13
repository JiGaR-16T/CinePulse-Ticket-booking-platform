package com.cinepulse.payment.youpi;

import com.cinepulse.common.BadRequestException;
import com.cinepulse.config.AppProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Native {@link java.net.http.HttpClient} implementation calling YouPI PG V2 REST endpoints
 * using integer-paise parsing with zero floating-point conversion.
 */
@Component
@Profile("!foundation-smoke")
public class HttpYoupiGatewayClient implements YoupiGatewayClient {

    private final AppProperties appProperties;
    private final JsonMapper jsonMapper;
    private volatile HttpClient cachedClient;

    public HttpYoupiGatewayClient(AppProperties appProperties, JsonMapper jsonMapper) {
        this.appProperties = appProperties;
        this.jsonMapper = jsonMapper;
    }

    @Override
    public YoupiOrderResponse createPayment(YoupiOrderRequest request) {
        AppProperties.Youpi cfg = requireConfigured();
        String url = trimTrailingSlash(cfg.apiUrl()) + "/api/v1/payments";

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orderId", request.orderId());
        payload.put("amount", request.amount());
        payload.put("currency", StringUtils.hasText(request.currency()) ? request.currency() : "INR");
        if (StringUtils.hasText(request.returnUrl())) {
            payload.put("returnUrl", request.returnUrl());
        }
        if (request.metadata() != null && !request.metadata().isEmpty()) {
            payload.put("metadata", request.metadata());
        }

        String jsonBody = jsonMapper.writeValueAsString(payload);
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofMillis(cfg.readTimeoutMs()))
                .header("Content-Type", "application/json")
                .header("X-Merchant-Id", cfg.merchantId())
                .header("X-Merchant-Key", cfg.merchantKey())
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8));

        if (StringUtils.hasText(request.idempotencyKey())) {
            builder.header("Idempotency-Key", request.idempotencyKey());
        }

        HttpResponse<String> response = send(builder.build(), cfg);
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new BadRequestException(
                    "YOUPI_CREATE_PAYMENT_FAILED",
                    "YouPI PG createPayment failed with HTTP " + response.statusCode()
            );
        }

        JsonNode root = jsonMapper.readTree(response.body());
        String paymentId = textOrNull(root, "paymentId");
        String checkoutUrl = textOrNull(root, "checkoutUrl");
        if (!StringUtils.hasText(paymentId) || !StringUtils.hasText(checkoutUrl)) {
            throw new BadRequestException("YOUPI_INVALID_RESPONSE", "YouPI PG response missing paymentId or checkoutUrl");
        }

        return new YoupiOrderResponse(
                paymentId,
                textOrNull(root, "orderId"),
                textOrNull(root, "amount"),
                parseAmountPaise(root),
                textOrNull(root, "currency"),
                textOrNull(root, "status"),
                checkoutUrl
        );
    }

    @Override
    public YoupiRemotePayment getPayment(String externalPaymentId) {
        if (!StringUtils.hasText(externalPaymentId)) {
            throw new BadRequestException("INVALID_EXTERNAL_PAYMENT_ID", "externalPaymentId is required");
        }
        AppProperties.Youpi cfg = requireConfigured();
        String url = trimTrailingSlash(cfg.apiUrl()) + "/api/v1/payments/" + externalPaymentId.trim();

        HttpRequest httpRequest = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofMillis(cfg.readTimeoutMs()))
                .header("X-Merchant-Key", cfg.merchantKey())
                .GET()
                .build();

        HttpResponse<String> response = send(httpRequest, cfg);
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new BadRequestException(
                    "YOUPI_VERIFY_PAYMENT_FAILED",
                    "YouPI PG getPayment failed with HTTP " + response.statusCode()
            );
        }

        JsonNode root = jsonMapper.readTree(response.body());
        return new YoupiRemotePayment(
                textOrNull(root, "paymentId"),
                textOrNull(root, "orderId"),
                textOrNull(root, "amount"),
                parseAmountPaise(root),
                textOrNull(root, "currency"),
                textOrNull(root, "status"),
                textOrNull(root, "settlementState"),
                textOrNull(root, "method"),
                textOrNull(root, "completedAt"),
                textOrNull(root, "verificationTag")
        );
    }

    private HttpResponse<String> send(HttpRequest req, AppProperties.Youpi cfg) {
        try {
            return client(cfg).send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while communicating with YouPI PG", ex);
        } catch (IOException ex) {
            throw new BadRequestException("YOUPI_GATEWAY_UNREACHABLE", "Unable to reach YouPI PG gateway");
        }
    }

    private HttpClient client(AppProperties.Youpi cfg) {
        HttpClient current = cachedClient;
        if (current == null) {
            current = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofMillis(cfg.connectTimeoutMs()))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();
            cachedClient = current;
        }
        return current;
    }

    private AppProperties.Youpi requireConfigured() {
        AppProperties.Youpi cfg = appProperties.payment().youpi();
        if (cfg == null || !cfg.enabled()) {
            throw new BadRequestException("YOUPI_DISABLED", "YouPI PG payment method is not enabled");
        }
        return cfg;
    }

    private static long parseAmountPaise(JsonNode root) {
        JsonNode node = root.get("amountPaise");
        if (node == null || node.isNull()) {
            throw new BadRequestException("YOUPI_INVALID_RESPONSE", "YouPI response missing amountPaise");
        }
        if (node.isIntegralNumber()) {
            return node.asLong();
        }
        if (node.isString()) {
            try {
                return Long.parseLong(node.asString().trim());
            } catch (NumberFormatException ex) {
                throw new BadRequestException("YOUPI_INVALID_RESPONSE", "Invalid amountPaise from YouPI PG");
            }
        }
        throw new BadRequestException("YOUPI_INVALID_RESPONSE", "Invalid amountPaise type from YouPI PG");
    }

    private static String textOrNull(JsonNode root, String field) {
        JsonNode node = root.get(field);
        return node == null || node.isNull() ? null : node.asString();
    }

    private static String trimTrailingSlash(String url) {
        String value = url == null ? "" : url.trim();
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }
}
