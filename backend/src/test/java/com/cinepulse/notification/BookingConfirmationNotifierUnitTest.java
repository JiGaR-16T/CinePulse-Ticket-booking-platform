package com.cinepulse.notification;

import com.cinepulse.notification.BookingConfirmationNotifier.BookingSummary;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class BookingConfirmationNotifierUnitTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    private final BookingSummary sample = new BookingSummary(
            77L, "CP-20261228-0077", "Aditya", "user@example.com",
            "Spider-Man: Brand New Day", "CinePulse Grand Mumbai", "Mumbai",
            "28 Dec 2026", "07:30 PM", "A1, A2", "550.00", "TKT-9988"
    );

    @Test
    void doesNothingWhenBothChannelsDisabled() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        BookingConfirmationNotifier notifier = new BookingConfirmationNotifier(
                jdbc, jsonMapper, RestClient.builder().build(),
                false, "", "", "https://api.telegram.org",
                false, "", "CinePulse <onboarding@resend.dev>", "", "https://api.resend.com"
        );
        notifier.onBookingConfirmed(new FirebasePushDispatcher.PushNotificationEvent(
                1L, 77L, "BOOKING_CONFIRMED", "Title", "Body", "CP-1", "Movie", "Cinema", "/bookings/77/confirmation"
        ));
        verifyNoInteractions(jdbc);
    }

    @Test
    void sendsTelegramAndResendWithOverrideRecipientAndSwallowsFailures() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        server.expect(requestTo("https://api.telegram.org/botTEST_TOKEN/sendMessage"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().string(containsString("\"chat_id\":\"123456\"")))
                .andExpect(content().string(containsString("CP-20261228-0077")))
                .andRespond(withSuccess("{\"ok\":true}", MediaType.APPLICATION_JSON));

        server.expect(requestTo("https://api.resend.com/emails"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer re_test_key"))
                .andExpect(content().string(containsString("\"to\":[\"owner@example.com\"]")))
                .andExpect(content().string(containsString("TKT-9988")))
                .andRespond(withStatus(HttpStatus.OK).contentType(MediaType.APPLICATION_JSON).body("{\"id\":\"em_1\"}"));

        BookingConfirmationNotifier notifier = new BookingConfirmationNotifier(
                mock(JdbcTemplate.class), jsonMapper, builder.build(),
                true, "TEST_TOKEN", "123456", "https://api.telegram.org",
                true, "re_test_key", "CinePulse <onboarding@resend.dev>", "owner@example.com", "https://api.resend.com"
        );
        notifier.sendTelegramQuietly(sample);
        notifier.sendEmailQuietly(sample);
        server.verify();

        // Provider 500 must not throw
        RestClient.Builder errBuilder = RestClient.builder();
        MockRestServiceServer errServer = MockRestServiceServer.bindTo(errBuilder).build();
        errServer.expect(requestTo("https://api.resend.com/emails"))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
        BookingConfirmationNotifier errNotifier = new BookingConfirmationNotifier(
                mock(JdbcTemplate.class), jsonMapper, errBuilder.build(),
                false, "", "", "https://api.telegram.org",
                true, "re_test_key", "CinePulse <onboarding@resend.dev>", "", "https://api.resend.com"
        );
        errNotifier.sendEmailQuietly(sample);
        errServer.verify();
    }

    @Test
    void sendsPasswordResetEmailWithEncodedLinkAndToken() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://api.resend.com/emails"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer re_test_key"))
                .andExpect(content().string(containsString("\"to\":[\"owner@example.com\"]")))
                .andExpect(content().string(containsString("https://cinepulse-ticket-booking-platform.vercel.app/reset-password?token=tok_abc%2B123")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("Or paste this reset token manually"))))
                .andRespond(withStatus(HttpStatus.OK).contentType(MediaType.APPLICATION_JSON).body("{\"id\":\"em_rst_1\"}"));

        BookingConfirmationNotifier notifier = new BookingConfirmationNotifier(
                mock(JdbcTemplate.class), jsonMapper, builder.build(),
                false, "", "", "https://api.telegram.org",
                true, "re_test_key", "CinePulse <onboarding@resend.dev>", "owner@example.com", "https://api.resend.com",
                BookingConfirmationNotifier.resolvePublicBaseUrl("https://cinepulse-ticket-booking-platform.vercel.app,https://localhost")
        );
        notifier.sendPasswordResetEmail("student@example.com", "Aditya", "tok_abc+123", 15L);
        server.verify();
    }

    @Test
    void prefersSmtpDirectToUserEmailIgnoringResendOverride() {
        java.util.List<String> sentTo = new java.util.ArrayList<>();
        BookingConfirmationNotifier notifier = new BookingConfirmationNotifier(
                mock(JdbcTemplate.class), jsonMapper, RestClient.builder().build(),
                false, "", "", "https://api.telegram.org",
                true, "re_unused", "CinePulse <onboarding@resend.dev>", "override@example.com", "https://api.resend.com",
                "https://cinepulse-ticket-booking-platform.vercel.app",
                true, "smtp.gmail.com", 587, "sender@gmail.com", "abcd efgh ijkl mnop", "CinePulse",
                (to, subject, html) -> sentTo.add(to + "|" + subject)
        );
        notifier.sendEmailQuietly(sample);
        notifier.sendPasswordResetEmail("student@example.com", "Aditya", "tok_xyz", 15L);
        org.assertj.core.api.Assertions.assertThat(sentTo).hasSize(2);
        org.assertj.core.api.Assertions.assertThat(sentTo.get(0)).startsWith("user@example.com|");
        org.assertj.core.api.Assertions.assertThat(sentTo.get(1)).startsWith("student@example.com|");
    }

    @Test
    void neverFallsBackToOwnerTelegramChatWhenUserNotLinked() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        BookingConfirmationNotifier notifier = new BookingConfirmationNotifier(
                jdbc, jsonMapper, RestClient.builder().build(),
                true, "BOT_TOK", "5959002067", "https://api.telegram.org",
                false, "", "CinePulse <onboarding@resend.dev>", "", "https://api.resend.com",
                "https://cinepulse-ticket-booking-platform.vercel.app",
                false, "smtp.gmail.com", 587, "", "", "CinePulse", null, null
        );
        notifier.onBookingConfirmed(new FirebasePushDispatcher.PushNotificationEvent(
                99L, 77L, "BOOKING_CONFIRMED", "Title", "Body", "CP-1", "Movie", "Cinema", "/bookings/77/confirmation"
        ));
        verifyNoInteractions(jdbc);
    }
}
