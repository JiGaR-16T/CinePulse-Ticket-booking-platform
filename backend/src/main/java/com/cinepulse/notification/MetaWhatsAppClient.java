package com.cinepulse.notification;

import com.cinepulse.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.ConnectException;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.nio.charset.StandardCharsets;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Meta WhatsApp Cloud API transport enabled strictly for {@code WHATSAPP_MODE=TEST}.
 * Enforces finite HTTP connect/write/read timeouts and never logs credentials or raw recipient phones.
 */
@Service
@Profile("!foundation-smoke")
@ConditionalOnProperty(name = "cinepulse.whatsapp.provider", havingValue = "META", matchIfMissing = true)
public class MetaWhatsAppClient implements WhatsAppClient {

    private static final Logger log = LoggerFactory.getLogger(MetaWhatsAppClient.class);

    private final AppProperties appProperties;
    private final JsonMapper jsonMapper;
    private final RestClient restClient;

    @org.springframework.beans.factory.annotation.Autowired
    public MetaWhatsAppClient(AppProperties appProperties, JsonMapper jsonMapper) {
        this(appProperties, jsonMapper, buildRestClient(appProperties.whatsapp()));
    }

    MetaWhatsAppClient(AppProperties appProperties, JsonMapper jsonMapper, RestClient restClient) {
        this.appProperties = appProperties;
        this.jsonMapper = jsonMapper;
        this.restClient = restClient;
    }

    private static RestClient buildRestClient(AppProperties.Whatsapp wa) {
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(wa.connectTimeoutMs()))
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        int exchangeTimeoutMs = Math.max(wa.writeTimeoutMs(), wa.readTimeoutMs());
        requestFactory.setReadTimeout(Duration.ofMillis(exchangeTimeoutMs));
        return RestClient.builder()
                .requestFactory(requestFactory)
                .build();
    }

    @Override
    public WhatsAppSendResult sendBookingConfirmation(WhatsAppSendRequest request) {
        AppProperties.Whatsapp wa = appProperties.whatsapp();
        assertTestModeActive(wa);

        String endpoint = buildMessagesEndpoint(wa);
        String payloadJson = jsonMapper.writeValueAsString(buildPayload(request));

        try {
            WhatsAppSendResult result = restClient.post()
                    .uri(endpoint)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + wa.accessToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payloadJson)
                    .exchange((req, res) -> {
                        int statusCode = res.getStatusCode().value();
                        byte[] raw = res.getBody().readAllBytes();
                        String responseBody = raw.length == 0 ? "" : new String(raw, StandardCharsets.UTF_8);
                        return mapHttpResponse(statusCode, responseBody, request.notificationId(), request.attemptSeq());
                    });
            return result != null
                    ? result
                    : new WhatsAppSendResult(
                            NotificationStatus.DELIVERY_UNKNOWN,
                            false,
                            null,
                            "unknown",
                            null,
                            "EMPTY_RESPONSE",
                            "Empty provider exchange result"
                    );
        } catch (ResourceAccessException ex) {
            return mapTransportException(ex, request.notificationId(), request.attemptSeq());
        }
    }

    private void assertTestModeActive(AppProperties.Whatsapp wa) {
        String mode = wa.mode() == null ? "" : wa.mode().trim().toUpperCase(Locale.ROOT);
        if (wa.liveEnabled() || "LIVE".equals(mode)) {
            throw new IllegalStateException("WhatsApp LIVE mode is permanently prohibited");
        }
        if (!"TEST".equals(mode) || !wa.testEnabled()) {
            throw new IllegalStateException("External WhatsApp HTTP dispatch requires WHATSAPP_MODE=TEST and WHATSAPP_TEST_ENABLED=true");
        }
        if (!StringUtils.hasText(wa.graphBaseUrl())
                || !StringUtils.hasText(wa.graphApiVersion())
                || !StringUtils.hasText(wa.phoneNumberId())
                || !StringUtils.hasText(wa.accessToken())) {
            throw new IllegalStateException("WhatsApp TEST transport requires configured Meta Graph URL, version, phoneNumberId, and accessToken");
        }
    }

    private String buildMessagesEndpoint(AppProperties.Whatsapp wa) {
        String base = stripTrailingSlashes(wa.graphBaseUrl().trim());
        String version = stripSlashes(wa.graphApiVersion().trim());
        String phoneId = stripSlashes(wa.phoneNumberId().trim());
        return base + "/" + version + "/" + phoneId + "/messages";
    }

    private Map<String, Object> buildPayload(WhatsAppSendRequest request) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("messaging_product", "whatsapp");
        payload.put("recipient_type", "individual");
        payload.put("to", request.recipientE164());
        if (StringUtils.hasText(request.bizOpaqueCallbackData())) {
            payload.put("biz_opaque_callback_data", request.bizOpaqueCallbackData());
        }

        if (request.useTemplate()) {
            payload.put("type", "template");
            List<Map<String, Object>> parameters = request.templateVariables().stream()
                    .map(value -> Map.<String, Object>of(
                            "type", "text",
                            "text", value == null ? "" : value
                    ))
                    .toList();
            Map<String, Object> component = Map.of(
                    "type", "body",
                    "parameters", parameters
            );
            Map<String, Object> template = new LinkedHashMap<>();
            template.put("name", request.templateName());
            template.put("language", Map.of("code", "en"));
            template.put("components", List.of(component));
            payload.put("template", template);
        } else {
            payload.put("type", "text");
            payload.put("text", Map.of(
                    "preview_url", false,
                    "body", request.renderedMessage()
            ));
        }
        return payload;
    }

    private WhatsAppSendResult mapHttpResponse(
            int statusCode,
            String responseBody,
            long notificationId,
            int attemptSeq
    ) {
        if (statusCode >= 200 && statusCode < 300) {
            String wamid = extractWamid(responseBody);
            if (!StringUtils.hasText(wamid)) {
                log.warn("WhatsApp TEST dispatch ambiguous 2xx without wamid for notificationId={} attemptSeq={} httpStatus={}",
                        notificationId, attemptSeq, statusCode);
                return new WhatsAppSendResult(
                        NotificationStatus.DELIVERY_UNKNOWN,
                        false,
                        statusCode,
                        "unknown",
                        null,
                        "MISSING_WAMID",
                        "Meta 2xx response missing messages[0].id"
                );
            }
            log.info("WhatsApp TEST dispatch accepted notificationId={} attemptSeq={} httpStatus={} wamid={}",
                    notificationId, attemptSeq, statusCode, wamid);
            return new WhatsAppSendResult(
                    NotificationStatus.ACCEPTED_BY_PROVIDER,
                    false,
                    statusCode,
                    "accepted",
                    wamid,
                    null,
                    null
            );
        }

        MetaError parsedError = extractMetaError(responseBody, statusCode);
        if (statusCode >= 500 && statusCode <= 599) {
            log.warn("WhatsApp TEST dispatch ambiguous 5xx notificationId={} attemptSeq={} httpStatus={} errorCode={}",
                    notificationId, attemptSeq, statusCode, parsedError.code());
            return new WhatsAppSendResult(
                    NotificationStatus.DELIVERY_UNKNOWN,
                    false,
                    statusCode,
                    "unknown",
                    null,
                    parsedError.code(),
                    parsedError.detail()
            );
        }

        boolean autoRetrySafe = statusCode == 429;
        log.warn("WhatsApp TEST dispatch rejected notificationId={} attemptSeq={} httpStatus={} autoRetrySafe={} errorCode={}",
                notificationId, attemptSeq, statusCode, autoRetrySafe, parsedError.code());
        return new WhatsAppSendResult(
                NotificationStatus.FAILED,
                autoRetrySafe,
                statusCode,
                "failed",
                null,
                parsedError.code(),
                parsedError.detail()
        );
    }

    private WhatsAppSendResult mapTransportException(
            ResourceAccessException ex,
            long notificationId,
            int attemptSeq
    ) {
        if (hasCause(ex, HttpConnectTimeoutException.class)
                || hasCause(ex, ConnectException.class)
                || hasCause(ex, UnknownHostException.class)
                || hasCause(ex, UnresolvedAddressException.class)) {
            log.warn("WhatsApp TEST connect failure notificationId={} attemptSeq={} reason={}",
                    notificationId, attemptSeq, NotificationService.sanitizeFailureReason(ex.getMessage()));
            return new WhatsAppSendResult(
                    NotificationStatus.FAILED,
                    true,
                    null,
                    "connect_failed",
                    null,
                    "CONNECT_FAILED",
                    "Connection to Meta Cloud API failed prior to request transmission"
            );
        }

        if (hasCause(ex, HttpTimeoutException.class) || hasCause(ex, SocketTimeoutException.class)) {
            log.warn("WhatsApp TEST read timeout notificationId={} attemptSeq={}", notificationId, attemptSeq);
            return new WhatsAppSendResult(
                    NotificationStatus.DELIVERY_UNKNOWN,
                    false,
                    null,
                    "timeout",
                    null,
                    "READ_TIMEOUT",
                    "Timed out waiting for Meta Cloud API response; delivery outcome unknown"
            );
        }

        log.warn("WhatsApp TEST ambiguous network I/O error notificationId={} attemptSeq={}", notificationId, attemptSeq);
        return new WhatsAppSendResult(
                NotificationStatus.DELIVERY_UNKNOWN,
                false,
                null,
                "io_error",
                null,
                "NETWORK_AMBIGUOUS",
                "Ambiguous transport failure after opening Meta Cloud API connection"
        );
    }

    private String extractWamid(String responseBody) {
        if (!StringUtils.hasText(responseBody)) {
            return null;
        }
        try {
            JsonNode root = jsonMapper.readTree(responseBody);
            JsonNode messages = root.path("messages");
            if (messages.isArray() && !messages.isEmpty()) {
                JsonNode idNode = messages.get(0).path("id");
                return idNode.isString() && StringUtils.hasText(idNode.asString()) ? idNode.asString().trim() : null;
            }
            return null;
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private record MetaError(String code, String detail) {
    }

    private MetaError extractMetaError(String responseBody, int statusCode) {
        String defaultCode = "HTTP_" + statusCode;
        String defaultDetail = "Meta Cloud API returned HTTP " + statusCode;
        if (!StringUtils.hasText(responseBody)) {
            return new MetaError(defaultCode, defaultDetail);
        }
        try {
            JsonNode errNode = jsonMapper.readTree(responseBody).path("error");
            if (errNode.isMissingNode() || errNode.isNull()) {
                return new MetaError(defaultCode, defaultDetail);
            }
            String code = errNode.hasNonNull("code") ? String.valueOf(errNode.get("code").asString()) : defaultCode;
            String message = errNode.hasNonNull("message") ? errNode.get("message").asString() : defaultDetail;
            if ("131030".equals(code)) {
                message = "Recipient phone number is not in the Meta WhatsApp sandbox allow-list (error 131030)";
            }
            String sanitized = NotificationService.sanitizeFailureReason(message);
            if (sanitized != null && sanitized.length() > 300) {
                sanitized = sanitized.substring(0, 300);
            }
            return new MetaError(
                    code.length() > 64 ? code.substring(0, 64) : code,
                    sanitized == null ? defaultDetail : sanitized
            );
        } catch (RuntimeException ex) {
            return new MetaError(defaultCode, defaultDetail);
        }
    }

    private static boolean hasCause(Throwable root, Class<? extends Throwable> target) {
        Throwable cursor = root;
        while (cursor != null) {
            if (target.isInstance(cursor)) {
                return true;
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    private static String stripTrailingSlashes(String value) {
        int end = value.length();
        while (end > 0 && value.charAt(end - 1) == '/') {
            end--;
        }
        return value.substring(0, end);
    }

    private static String stripSlashes(String value) {
        int start = 0;
        int end = value.length();
        while (start < end && value.charAt(start) == '/') {
            start++;
        }
        while (end > start && value.charAt(end - 1) == '/') {
            end--;
        }
        return value.substring(start, end);
    }
}
