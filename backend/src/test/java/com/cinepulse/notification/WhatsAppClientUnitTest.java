package com.cinepulse.notification;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.cinepulse.config.AppProperties;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.ConnectException;
import java.net.http.HttpTimeoutException;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class WhatsAppClientUnitTest {

    private static final String ACCESS_TOKEN = "EAAG_SECRET_WA_TOKEN_NEVER_LOG_12345";
    private static final String VERIFY_TOKEN = "SECRET_VERIFY_TOKEN_NEVER_LOG_67890";
    private static final String APP_SECRET = "SECRET_APP_SECRET_NEVER_LOG_ABCDE";
    private static final String RAW_PHONE = "+919876543210";
    private static final String GRAPH_BASE = "https://mock-graph.local";
    private static final String EXPECTED_URL = GRAPH_BASE + "/v21.0/99887766/messages";

    @Test
    void mockAndLiveModesAreBlockedBeforeAnyHttpRequest() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        MetaWhatsAppClient mockClient = new MetaWhatsAppClient(
                props("MOCK", false, false),
                JsonMapper.builder().build(),
                builder.build()
        );
        assertThatThrownBy(() -> mockClient.sendBookingConfirmation(textRequest(10L, 1)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("WHATSAPP_MODE=TEST");

        MetaWhatsAppClient liveClient = new MetaWhatsAppClient(
                props("TEST", true, true),
                JsonMapper.builder().build(),
                builder.build()
        );
        assertThatThrownBy(() -> liveClient.sendBookingConfirmation(textRequest(11L, 1)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("LIVE");

        server.verify();
    }

    @Test
    void testModeSendsTextPayloadAndMasksSecretsInLogs() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(EXPECTED_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + ACCESS_TOKEN))
                .andExpect(jsonPath("$.type").value("text"))
                .andExpect(jsonPath("$.to").value(RAW_PHONE))
                .andExpect(jsonPath("$.biz_opaque_callback_data").value("CP_NOTIF:42:1"))
                .andExpect(jsonPath("$.text.body").value("Demo Confirmation Message"))
                .andRespond(withSuccess(
                        "{\"messaging_product\":\"whatsapp\",\"messages\":[{\"id\":\"wamid.TEXT_OK_1\"}]}",
                        MediaType.APPLICATION_JSON
                ));

        Logger logger = (Logger) LoggerFactory.getLogger(MetaWhatsAppClient.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);

        try {
            MetaWhatsAppClient client = new MetaWhatsAppClient(
                    props("TEST", true, false),
                    JsonMapper.builder().build(),
                    builder.build()
            );

            WhatsAppSendResult result = client.sendBookingConfirmation(textRequest(42L, 1));
            assertThat(result.outcomeStatus()).isEqualTo(NotificationStatus.ACCEPTED_BY_PROVIDER);
            assertThat(result.autoRetrySafe()).isFalse();
            assertThat(result.httpStatus()).isEqualTo(200);
            assertThat(result.providerMessageId()).isEqualTo("wamid.TEXT_OK_1");
            server.verify();

            List<String> logged = appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
            assertThat(logged).noneMatch(msg ->
                    msg.contains(ACCESS_TOKEN)
                            || msg.contains(VERIFY_TOKEN)
                            || msg.contains(APP_SECRET)
                            || msg.contains(RAW_PHONE)
            );
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void testModeSendsEightVariableTemplatePayload() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(EXPECTED_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.type").value("template"))
                .andExpect(jsonPath("$.template.name").value("cinepulse_booking_confirmed_v1"))
                .andExpect(jsonPath("$.template.components[0].parameters[0].text").value("Aarav"))
                .andExpect(jsonPath("$.template.components[0].parameters[7].text").value("550.00"))
                .andExpect(jsonPath("$.biz_opaque_callback_data").value("CP_NOTIF:77:2"))
                .andRespond(withSuccess(
                        "{\"messaging_product\":\"whatsapp\",\"messages\":[{\"id\":\"wamid.TMPL_OK_1\"}]}",
                        MediaType.APPLICATION_JSON
                ));

        MetaWhatsAppClient client = new MetaWhatsAppClient(
                props("TEST", true, false),
                JsonMapper.builder().build(),
                builder.build()
        );

        WhatsAppSendRequest templateReq = new WhatsAppSendRequest(
                77L,
                2,
                RAW_PHONE,
                "fallback-text",
                "cinepulse_booking_confirmed_v1",
                true,
                List.of("Aarav", "Kalki", "PVR IMAX", "06 Dec 2026", "07:30 PM", "A1, A2", "CP-20261206-ABCDEF", "550.00"),
                "CP_NOTIF:77:2"
        );
        WhatsAppSendResult result = client.sendBookingConfirmation(templateReq);
        assertThat(result.outcomeStatus()).isEqualTo(NotificationStatus.ACCEPTED_BY_PROVIDER);
        assertThat(result.providerMessageId()).isEqualTo("wamid.TMPL_OK_1");
        server.verify();
    }

    @Test
    void mapsHttp429AndConnectFailedAsRetrySafeFiveXxAndMissingWamidOrTimeoutAsDeliveryUnknownAnd4xxAsNonRetryable() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        server.expect(requestTo(EXPECTED_URL))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":{\"code\":130429,\"message\":\"Rate limit\"}}"));
        server.expect(requestTo(EXPECTED_URL))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":{\"code\":503,\"message\":\"Upstream busy\"}}"));
        server.expect(requestTo(EXPECTED_URL))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":{\"code\":500,\"message\":\"Internal error\"}}"));
        server.expect(requestTo(EXPECTED_URL))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":{\"code\":131030,\"message\":\"Recipient " + RAW_PHONE + " not allowed\"}}"));
        server.expect(requestTo(EXPECTED_URL))
                .andRespond(withSuccess("{\"messaging_product\":\"whatsapp\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(EXPECTED_URL))
                .andRespond(req -> {
                    throw new IOException(new HttpTimeoutException("timed out waiting for response"));
                });
        server.expect(requestTo(EXPECTED_URL))
                .andRespond(req -> {
                    throw new ConnectException("Connection refused");
                });

        MetaWhatsAppClient client = new MetaWhatsAppClient(
                props("TEST", true, false),
                JsonMapper.builder().build(),
                builder.build()
        );

        WhatsAppSendResult res429 = client.sendBookingConfirmation(textRequest(1L, 1));
        assertThat(res429.outcomeStatus()).isEqualTo(NotificationStatus.FAILED);
        assertThat(res429.autoRetrySafe()).isTrue();
        assertThat(res429.httpStatus()).isEqualTo(429);

        WhatsAppSendResult res503 = client.sendBookingConfirmation(textRequest(2L, 1));
        assertThat(res503.outcomeStatus()).isEqualTo(NotificationStatus.DELIVERY_UNKNOWN);
        assertThat(res503.autoRetrySafe()).isFalse();
        assertThat(res503.httpStatus()).isEqualTo(503);

        WhatsAppSendResult res500 = client.sendBookingConfirmation(textRequest(7L, 1));
        assertThat(res500.outcomeStatus()).isEqualTo(NotificationStatus.DELIVERY_UNKNOWN);
        assertThat(res500.autoRetrySafe()).isFalse();
        assertThat(res500.httpStatus()).isEqualTo(500);

        WhatsAppSendResult res4xx = client.sendBookingConfirmation(textRequest(3L, 1));
        assertThat(res4xx.outcomeStatus()).isEqualTo(NotificationStatus.FAILED);
        assertThat(res4xx.autoRetrySafe()).isFalse();
        assertThat(res4xx.errorCode()).isEqualTo("131030");
        assertThat(res4xx.errorDetail()).doesNotContain(RAW_PHONE);

        WhatsAppSendResult missingWamid = client.sendBookingConfirmation(textRequest(4L, 1));
        assertThat(missingWamid.outcomeStatus()).isEqualTo(NotificationStatus.DELIVERY_UNKNOWN);
        assertThat(missingWamid.autoRetrySafe()).isFalse();
        assertThat(missingWamid.errorCode()).isEqualTo("MISSING_WAMID");

        WhatsAppSendResult readTimeout = client.sendBookingConfirmation(textRequest(5L, 1));
        assertThat(readTimeout.outcomeStatus()).isEqualTo(NotificationStatus.DELIVERY_UNKNOWN);
        assertThat(readTimeout.autoRetrySafe()).isFalse();
        assertThat(readTimeout.errorCode()).isEqualTo("READ_TIMEOUT");

        WhatsAppSendResult connectFailed = client.sendBookingConfirmation(textRequest(6L, 1));
        assertThat(connectFailed.outcomeStatus()).isEqualTo(NotificationStatus.FAILED);
        assertThat(connectFailed.autoRetrySafe()).isTrue();
        assertThat(connectFailed.errorCode()).isEqualTo("CONNECT_FAILED");

        server.verify();
    }

    private static WhatsAppSendRequest textRequest(long id, int seq) {
        return new WhatsAppSendRequest(
                id,
                seq,
                RAW_PHONE,
                "Demo Confirmation Message",
                "cinepulse_booking_confirmed_v1",
                false,
                List.of(),
                "CP_NOTIF:" + id + ":" + seq
        );
    }

    private static AppProperties props(String mode, boolean testEnabled, boolean liveEnabled) {
        return new AppProperties(
                new AppProperties.Booking(10, 10, 2, new BigDecimal("0.10"), new BigDecimal("150.00"), 7),
                new AppProperties.Payment("MOCK"),
                new AppProperties.Whatsapp(
                        mode, testEnabled, liveEnabled, "v21.0", "99887766",
                        ACCESS_TOKEN, VERIFY_TOKEN, APP_SECRET,
                        false, "cinepulse_booking_confirmed_v1",
                        1500, 3000, 120,
                        1500, GRAPH_BASE, false, 5000L, 10, false, 30000L, List.of(1, 5, 15)
                ),
                new AppProperties.Security(
                        "jwt-secret-min-32-bytes-placeholder",
                        "pepper-secret-min-32-bytes-placeholder",
                        Map.of(1, "hmac-secret-min-32-bytes-placeholder"),
                        1,
                        List.of("http://localhost:5173"),
                        List.of("https://localhost"),
                        true,
                        15, 7, 60, 10, 5
                )
        );
    }
}
