package com.cinepulse.common;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.cinepulse.config.AppProperties;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("foundation-smoke")
class LoggingSecretsTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void requestHeadersCookiesBodySecretsAndAppPropertiesDoNotAppearInLogs() throws Exception {
        String bearerSecret = "eyJhbGciOiJIUzI1NiJ9.super-secret-jwt-payload.sig";
        String cookieSecret = "super-secret-refresh-cookie-value-999";
        String bodyPassword = "TopSecretPassword!2026#CinePulse";

        Logger rootLogger = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        rootLogger.addAppender(appender);

        try {
            mockMvc.perform(post("/api/v1/users/me")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + bearerSecret)
                            .header(HttpHeaders.COOKIE, "cinepulse_refresh=" + cookieSecret)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"user@cinepulse.local\",\"password\":\"" + bodyPassword + "\"}"))
                    .andExpect(status().isUnauthorized());

            AppProperties props = new AppProperties(
                    new AppProperties.Booking(10, 10, 2, new BigDecimal("0.10"), new BigDecimal("150.00"), 7),
                    new AppProperties.Payment("MOCK"),
                    new AppProperties.Whatsapp(
                            "TEST", true, false, "v21.0", "1234",
                            "secret-wa-access-token-xyz", "secret-verify-xyz", "secret-app-xyz",
                            false, "tmpl", 5000, 20000, 120
                    ),
                    new AppProperties.Security(
                            "secret-jwt-key-minimum-32-bytes-value",
                            "secret-pepper-minimum-32-bytes-value",
                            Map.of(1, "secret-hmac-key-minimum-32-bytes-value"),
                            1,
                            List.of("http://localhost:5173"),
                            List.of("https://localhost"),
                            true,
                            15,
                            7,
                            60,
                            10,
                            5
                    )
            );
            rootLogger.info("Properties summary: {}", props);

            List<String> loggedMessages = appender.list.stream()
                    .map(ILoggingEvent::getFormattedMessage)
                    .toList();

            assertThat(loggedMessages).noneMatch(msg ->
                    msg.contains(bearerSecret)
                            || msg.contains(cookieSecret)
                            || msg.contains(bodyPassword)
                            || msg.contains("secret-wa-access-token-xyz")
                            || msg.contains("secret-verify-xyz")
                            || msg.contains("secret-app-xyz")
                            || msg.contains("secret-jwt-key-minimum-32-bytes-value")
                            || msg.contains("secret-pepper-minimum-32-bytes-value")
                            || msg.contains("secret-hmac-key-minimum-32-bytes-value")
            );
        } finally {
            rootLogger.detachAppender(appender);
            appender.stop();
        }
    }
}
