package com.cinepulse.notification;

import com.cinepulse.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Locale;

/**
 * Twilio WhatsApp Sandbox transport enabled strictly when {@code WHATSAPP_MODE=TEST},
 * {@code WHATSAPP_TEST_ENABLED=true}, and {@code WHATSAPP_PROVIDER=TWILIO}.
 * Never logs credentials or raw recipient phone numbers.
 */
@Service
@Profile("!foundation-smoke")
@ConditionalOnProperty(name = "cinepulse.whatsapp.provider", havingValue = "TWILIO")
public class TwilioWhatsAppClient implements WhatsAppClient {

    private static final Logger log = LoggerFactory.getLogger(TwilioWhatsAppClient.class);

    private final AppProperties appProperties;
    private final JsonMapper jsonMapper;
    private final RestClient restClient;

    @Autowired
    public TwilioWhatsAppClient(AppProperties appProperties, JsonMapper jsonMapper) {
        this(appProperties, jsonMapper, buildRestClient(appProperties.whatsapp()));
    }

    TwilioWhatsAppClient(AppProperties appProperties, JsonMapper jsonMapper, RestClient restClient) {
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
        requestFactory.setReadTimeout(Duration.ofMillis(Math.max(wa.writeTimeoutMs(), wa.readTimeoutMs())));
        return RestClient.builder()
                .requestFactory(requestFactory)
                .build();
    }

    @Override
    public WhatsAppSendResult sendBookingConfirmation(WhatsAppSendRequest request) {
        AppProperties.Whatsapp wa = appProperties.whatsapp();
        assertTwilioTestModeActive(wa);

        String endpoint = buildMessagesEndpoint(wa);
        String basicAuth = "Basic " + Base64.getEncoder().encodeToString(
                (wa.twilioAccountSid().trim() + ":" + wa.twilioAuthToken().trim()).getBytes(StandardCharsets.UTF_8)
        );

        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("From", formatWhatsAppAddress(wa.twilioWhatsappFrom()));
        form.add("To", formatWhatsAppAddress(request.recipientE164()));
        form.add("Body", buildBodyText(request));

        try {
            WhatsAppSendResult result = restClient.post()
                    .uri(endpoint)
                    .header(HttpHeaders.AUTHORIZATION, basicAuth)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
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
                            "Empty Twilio provider exchange result"
                    );
        } catch (ResourceAccessException ex) {
            return mapTransportException(ex, request.notificationId(), request.attemptSeq());
        }
    }

    private void assertTwilioTestModeActive(AppProperties.Whatsapp wa) {
        String mode = wa.mode() == null ? "" : wa.mode().trim().toUpperCase(Locale.ROOT);
        if (wa.liveEnabled() || "LIVE".equals(mode)) {
            throw new IllegalStateException("WhatsApp LIVE mode is permanently prohibited");
        }
        if (!"TEST".equals(mode) || !wa.testEnabled()) {
            throw new IllegalStateException(
                    "External WhatsApp HTTP dispatch requires WHATSAPP_MODE=TEST and WHATSAPP_TEST_ENABLED=true"
            );
        }
        if (!StringUtils.hasText(wa.twilioAccountSid())
                || !StringUtils.hasText(wa.twilioAuthToken())
                || !StringUtils.hasText(wa.twilioWhatsappFrom())
                || !StringUtils.hasText(wa.twilioBaseUrl())) {
            throw new IllegalStateException(
                    "Twilio WhatsApp TEST transport requires TWILIO_ACCOUNT_SID, TWILIO_AUTH_TOKEN, and TWILIO_WHATSAPP_FROM"
            );
        }
    }

    private String buildMessagesEndpoint(AppProperties.Whatsapp wa) {
        String base = wa.twilioBaseUrl().trim().replaceAll("/+$", "");
        return base + "/2010-04-01/Accounts/" + wa.twilioAccountSid().trim() + "/Messages.json";
    }

    static String formatWhatsAppAddress(String phoneOrAddress) {
        String trimmed = phoneOrAddress == null ? "" : phoneOrAddress.trim();
        if (trimmed.startsWith("whatsapp:")) {
            return trimmed;
        }
        return "whatsapp:" + (trimmed.startsWith("+") ? trimmed : "+" + trimmed);
    }

    private static String buildBodyText(WhatsAppSendRequest request) {
        if (StringUtils.hasText(request.renderedMessage())) {
            return request.renderedMessage();
        }
        if (!request.templateVariables().isEmpty()) {
            return "CinePulse Booking Confirmed: " + String.join(" | ", request.templateVariables());
        }
        return "Your CinePulse movie ticket booking is confirmed.";
    }

    private WhatsAppSendResult mapHttpResponse(
            int statusCode,
            String responseBody,
            long notificationId,
            int attemptSeq
    ) {
        if (statusCode >= 200 && statusCode < 300) {
            String sid = extractField(responseBody, "sid");
            if (!StringUtils.hasText(sid)) {
                log.warn("Twilio WhatsApp dispatch ambiguous 2xx without sid notificationId={} attemptSeq={} httpStatus={}",
                        notificationId, attemptSeq, statusCode);
                return new WhatsAppSendResult(
                        NotificationStatus.DELIVERY_UNKNOWN,
                        false,
                        statusCode,
                        "unknown",
                        null,
                        "MISSING_SID",
                        "Twilio 2xx response missing sid"
                );
            }
            log.info("Twilio WhatsApp dispatch accepted notificationId={} attemptSeq={} httpStatus={} sid={}",
                    notificationId, attemptSeq, statusCode, sid);
            return new WhatsAppSendResult(
                    NotificationStatus.ACCEPTED_BY_PROVIDER,
                    false,
                    statusCode,
                    "accepted",
                    sid,
                    null,
                    null
            );
        }

        String code = extractField(responseBody, "code");
        String message = extractField(responseBody, "message");
        String safeCode = StringUtils.hasText(code) ? code : ("HTTP_" + statusCode);
        String safeDetail = StringUtils.hasText(message)
                ? NotificationService.sanitizeFailureReason(message)
                : ("Twilio HTTP " + statusCode);

        if (statusCode >= 500 && statusCode <= 599) {
            log.warn("Twilio WhatsApp dispatch ambiguous 5xx notificationId={} attemptSeq={} httpStatus={} errorCode={}",
                    notificationId, attemptSeq, statusCode, safeCode);
            return new WhatsAppSendResult(
                    NotificationStatus.DELIVERY_UNKNOWN,
                    false,
                    statusCode,
                    "unknown",
                    null,
                    safeCode,
                    safeDetail
            );
        }

        boolean autoRetrySafe = statusCode == 429;
        log.warn("Twilio WhatsApp dispatch rejected notificationId={} attemptSeq={} httpStatus={} autoRetrySafe={} errorCode={}",
                notificationId, attemptSeq, statusCode, autoRetrySafe, safeCode);
        return new WhatsAppSendResult(
                NotificationStatus.FAILED,
                autoRetrySafe,
                statusCode,
                "failed",
                null,
                safeCode,
                safeDetail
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
            log.warn("Twilio WhatsApp connect failure notificationId={} attemptSeq={} reason={}",
                    notificationId, attemptSeq, NotificationService.sanitizeFailureReason(ex.getMessage()));
            return new WhatsAppSendResult(
                    NotificationStatus.FAILED,
                    true,
                    null,
                    "connect_failed",
                    null,
                    "CONNECT_FAILED",
                    "Connection to Twilio API failed prior to request transmission"
            );
        }
        if (hasCause(ex, HttpTimeoutException.class) || hasCause(ex, SocketTimeoutException.class)) {
            log.warn("Twilio WhatsApp read timeout notificationId={} attemptSeq={}", notificationId, attemptSeq);
            return new WhatsAppSendResult(
                    NotificationStatus.DELIVERY_UNKNOWN,
                    false,
                    null,
                    "timeout",
                    null,
                    "READ_TIMEOUT",
                    "Timed out waiting for Twilio API response; delivery outcome unknown"
            );
        }
        log.warn("Twilio WhatsApp ambiguous transport error notificationId={} attemptSeq={} reason={}",
                notificationId, attemptSeq, NotificationService.sanitizeFailureReason(ex.getMessage()));
        return new WhatsAppSendResult(
                NotificationStatus.DELIVERY_UNKNOWN,
                false,
                null,
                "transport_unknown",
                null,
                "TRANSPORT_ERROR",
                "Transport error while communicating with Twilio API"
        );
    }

    private String extractField(String responseBody, String field) {
        if (!StringUtils.hasText(responseBody)) {
            return null;
        }
        try {
            JsonNode node = jsonMapper.readTree(responseBody).path(field);
            if (node.isMissingNode() || node.isNull()) {
                return null;
            }
            return node.asString();
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static boolean hasCause(Throwable root, Class<? extends Throwable> type) {
        Throwable cur = root;
        while (cur != null) {
            if (type.isInstance(cur)) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }
}
