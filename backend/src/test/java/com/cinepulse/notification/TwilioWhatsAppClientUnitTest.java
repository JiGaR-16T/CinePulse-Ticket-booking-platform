package com.cinepulse.notification;

import com.cinepulse.config.AppProperties;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class TwilioWhatsAppClientUnitTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    private AppProperties mockProps(String mode, boolean testEnabled, boolean liveEnabled) {
        AppProperties props = mock(AppProperties.class);
        AppProperties.Whatsapp wa = new AppProperties.Whatsapp(
                mode, testEnabled, liveEnabled,
                "", "", "", "", "",
                false, "booking_confirmation",
                5000, 10000, 120, 5000,
                "https://graph.facebook.com",
                true, 5000L, 10, true, 30000L,
                List.of(1, 5, 15), 262144, 120,
                "TWILIO", "ACtest1234567890", "tok_test_secret",
                "whatsapp:+14155238886", "https://api.twilio.com"
        );
        when(props.whatsapp()).thenReturn(wa);
        return props;
    }

    @Test
    void refusesDispatchOutsideTestModeOrWhenLiveEnabled() {
        TwilioWhatsAppClient mockMode = new TwilioWhatsAppClient(
                mockProps("MOCK", false, false), jsonMapper, RestClient.builder().build()
        );
        WhatsAppSendRequest req = new WhatsAppSendRequest(
                1L, 1, "+919876543210", "Confirmed!", "booking_confirmation", false, List.of(), "CP:1:1"
        );
        assertThatThrownBy(() -> mockMode.sendBookingConfirmation(req))
                .isInstanceOf(IllegalStateException.class);

        TwilioWhatsAppClient liveMode = new TwilioWhatsAppClient(
                mockProps("TEST", true, true), jsonMapper, RestClient.builder().build()
        );
        assertThatThrownBy(() -> liveMode.sendBookingConfirmation(req))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void sendsFormEncodedMessageAndExtractsSidOn201() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://api.twilio.com/2010-04-01/Accounts/ACtest1234567890/Messages.json"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, org.hamcrest.Matchers.startsWith("Basic ")))
                .andRespond(withStatus(HttpStatus.CREATED)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"sid\":\"SM1234567890abcdef\",\"status\":\"queued\"}"));

        TwilioWhatsAppClient client = new TwilioWhatsAppClient(
                mockProps("TEST", true, false), jsonMapper, builder.build()
        );
        WhatsAppSendResult res = client.sendBookingConfirmation(new WhatsAppSendRequest(
                42L, 1, "+919876543210", "Booking Confirmed CP-1", "booking_confirmation", false, List.of(), "CP:42:1"
        ));

        server.verify();
        assertThat(res.outcomeStatus()).isEqualTo(NotificationStatus.ACCEPTED_BY_PROVIDER);
        assertThat(res.providerMessageId()).isEqualTo("SM1234567890abcdef");
        assertThat(res.httpStatus()).isEqualTo(201);
        assertThat(res.autoRetrySafe()).isFalse();
    }

    @Test
    void mapsRejectedErrorAndFormatsWhatsAppAddress() {
        assertThat(TwilioWhatsAppClient.formatWhatsAppAddress("+919876543210"))
                .isEqualTo("whatsapp:+919876543210");
        assertThat(TwilioWhatsAppClient.formatWhatsAppAddress("whatsapp:+14155238886"))
                .isEqualTo("whatsapp:+14155238886");

        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://api.twilio.com/2010-04-01/Accounts/ACtest1234567890/Messages.json"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":63016,\"message\":\"Recipient not joined sandbox\"}"));

        TwilioWhatsAppClient client = new TwilioWhatsAppClient(
                mockProps("TEST", true, false), jsonMapper, builder.build()
        );
        WhatsAppSendResult res = client.sendBookingConfirmation(new WhatsAppSendRequest(
                43L, 1, "+919876543210", "Confirmed", "booking_confirmation", false, List.of(), "CP:43:1"
        ));

        server.verify();
        assertThat(res.outcomeStatus()).isEqualTo(NotificationStatus.FAILED);
        assertThat(res.errorCode()).isEqualTo("63016");
        assertThat(res.errorDetail()).contains("Recipient not joined sandbox");
        assertThat(res.autoRetrySafe()).isFalse();

        // 200 without sid -> DELIVERY_UNKNOWN
        RestClient.Builder b2 = RestClient.builder();
        MockRestServiceServer s2 = MockRestServiceServer.bindTo(b2).build();
        s2.expect(requestTo("https://api.twilio.com/2010-04-01/Accounts/ACtest1234567890/Messages.json"))
                .andRespond(withSuccess("{\"status\":\"queued\"}", MediaType.APPLICATION_JSON));
        TwilioWhatsAppClient c2 = new TwilioWhatsAppClient(
                mockProps("TEST", true, false), jsonMapper, b2.build()
        );
        WhatsAppSendResult r2 = c2.sendBookingConfirmation(new WhatsAppSendRequest(
                44L, 1, "+919876543210", "Confirmed", "booking_confirmation", false, List.of(), "CP:44:1"
        ));
        assertThat(r2.outcomeStatus()).isEqualTo(NotificationStatus.DELIVERY_UNKNOWN);
        assertThat(r2.errorCode()).isEqualTo("MISSING_SID");
    }
}
