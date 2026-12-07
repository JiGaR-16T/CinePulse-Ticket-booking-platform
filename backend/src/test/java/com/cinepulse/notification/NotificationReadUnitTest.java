package com.cinepulse.notification;

import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.WhatsAppMode;
import com.cinepulse.config.AppProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class NotificationReadUnitTest {

    @Test
    void validatesPaginationAndChannelParametersAndSanitizesFailureReasons() {
        NotificationService service = new NotificationService(
                mock(JdbcTemplate.class),
                mock(PlatformTransactionManager.class)
        );

        assertThatThrownBy(() -> service.listMyNotifications(1L, null, null, -1, 20))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("page");

        assertThatThrownBy(() -> service.listMyNotifications(1L, null, null, 0, 101))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("size");

        assertThatThrownBy(() -> service.listMyNotifications(1L, null, "SMS", 0, 20))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("IN_APP or WHATSAPP");

        assertThat(NotificationService.sanitizeFailureReason("Bearer super.secret.token failed for +919876543210"))
                .isEqualTo("Bearer [REDACTED] failed for [PHONE_REDACTED]");
        assertThat(NotificationService.sanitizeFailureReason("   ")).isNull();
    }

    @Test
    @SuppressWarnings("unchecked")
    void outboxWorkerIsSilentWhenWorkerDisabledOrTestDisabled() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        WhatsAppClient client = mock(WhatsAppClient.class);

        AppProperties workerOffProps = buildProps("TEST", true, false);
        OutboxWorker workerOff = new OutboxWorker(
                jdbc, workerOffProps, client, null, null, null,
                mock(ObjectProvider.class), mock(ObjectProvider.class), mock(PlatformTransactionManager.class)
        );
        workerOff.pollOutbox();
        workerOff.onNotificationQueued(new NotificationQueuedEvent(1L, 10L, WhatsAppMode.TEST));

        AppProperties testFlagOffProps = buildProps("TEST", false, true);
        OutboxWorker flagOff = new OutboxWorker(
                jdbc, testFlagOffProps, client, null, null, null,
                mock(ObjectProvider.class), mock(ObjectProvider.class), mock(PlatformTransactionManager.class)
        );
        assertThat(flagOff.processBatch()).isZero();
        flagOff.pollOutbox();
        flagOff.onNotificationQueued(new NotificationQueuedEvent(1L, 10L, WhatsAppMode.TEST));

        verifyNoInteractions(jdbc, client);
    }

    private static AppProperties buildProps(String mode, boolean testEnabled, boolean workerEnabled) {
        return new AppProperties(
                new AppProperties.Booking(10, 10, 2, new BigDecimal("0.10"), new BigDecimal("150.00"), 7),
                new AppProperties.Payment("MOCK"),
                new AppProperties.Whatsapp(
                        mode, testEnabled, false, "v21.0", "12345", "tok", "ver", "sec",
                        false, "tpl", 5000, 20000, 120,
                        10000, "https://graph.facebook.com", workerEnabled, 5000L, 10, true, 30000L, List.of(1, 5, 15)
                ),
                new AppProperties.Security(
                        "jwt-secret-placeholder-1234567890abcdef",
                        "pepper-placeholder-1234567890abcdef",
                        Map.of(1, "hmac-secret-placeholder-1234567890abcdef"),
                        1, List.of("http://localhost:5173"), List.of("https://localhost"),
                        false, 15, 7, 60, 10, 5, 900
                )
        );
    }
}
