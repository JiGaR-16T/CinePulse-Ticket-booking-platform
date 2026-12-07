package com.cinepulse.ticket;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.cinepulse.booking.Booking;
import com.cinepulse.common.TicketDeliveryMode;
import com.cinepulse.config.AppProperties;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class QrTokenServiceTest {

    private static final String KEY_V1 = "ticket-hmac-secret-version-1-min-32-bytes";
    private static final String KEY_V2 = "ticket-hmac-secret-version-2-min-32-bytes";

    private static AppProperties properties(Map<Integer, String> keys, int activeVersion) {
        return new AppProperties(
                new AppProperties.Booking(10, 10, 2, new BigDecimal("0.10"), new BigDecimal("150.00"), 7),
                new AppProperties.Payment("MOCK"),
                new AppProperties.Whatsapp(
                        "MOCK", false, false, "", "", "", "", "",
                        false, "cinepulse_booking_confirmed_v1", 5000, 20000, 120
                ),
                new AppProperties.Security(
                        "jwt-secret-min-32-bytes-ok-123456",
                        "pepper-secret-min-32-bytes-ok-123",
                        keys,
                        activeVersion,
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
    }

    @Test
    void generateProducesValidFormatEntropyAndDeterministicHash() {
        QrTokenService service = new QrTokenService(properties(Map.of(1, KEY_V1), 1));
        QrTokenService.GeneratedTicketToken generated = service.generate(42L);

        assertThat(generated.ticketCode()).matches("^TKT-[0-9A-HJKMNP-TV-Z]{16}$");
        assertThat(generated.qrNonce()).hasSize(22);
        assertThat(Base64.getUrlDecoder().decode(generated.qrNonce())).hasSize(16);
        assertThat(generated.keyVersion()).isEqualTo(1);
        assertThat(generated.qrTokenHash()).matches("^[0-9a-f]{64}$");
        assertThat(generated.qrPayload()).startsWith("v1." + generated.ticketCode() + ".42." + generated.qrNonce() + ".");
        assertThat(generated.qrPayload()).doesNotContain(KEY_V1);

        assertThat(service.verifySignature(generated.qrPayload())).isTrue();

        Booking booking = mock(Booking.class);
        when(booking.getId()).thenReturn(42L);
        Ticket ticket = new Ticket(
                booking,
                generated.ticketCode(),
                generated.qrNonce(),
                generated.keyVersion(),
                generated.qrTokenHash(),
                TicketDeliveryMode.M_TICKET,
                TicketStatus.ACTIVE,
                Instant.now()
        );
        String regenerated = service.regenerate(ticket);
        assertThat(regenerated).isEqualTo(generated.qrPayload());
        assertThat(QrTokenService.sha256HexLower(regenerated)).isEqualTo(generated.qrTokenHash());

        Set<String> codes = new HashSet<>();
        for (int i = 0; i < 20; i++) {
            codes.add(service.generate(42L).ticketCode());
        }
        assertThat(codes).hasSize(20);
    }

    @Test
    void verifySignatureRejectsTamperedOrMalformedPayloads() {
        QrTokenService service = new QrTokenService(properties(Map.of(1, KEY_V1), 1));
        QrTokenService.GeneratedTicketToken generated = service.generate(99L);
        String[] parts = generated.qrPayload().split("\\.");

        assertThat(service.verifySignature(null)).isFalse();
        assertThat(service.verifySignature("")).isFalse();
        assertThat(service.verifySignature("v1.TKT-123")).isFalse();
        // Tamper bookingId
        assertThat(service.verifySignature(parts[0] + "." + parts[1] + ".100." + parts[3] + "." + parts[4])).isFalse();
        // Tamper nonce
        assertThat(service.verifySignature(parts[0] + "." + parts[1] + "." + parts[2] + ".AAAAAAAAAAAAAAAAAAAAAA." + parts[4])).isFalse();
        // Tamper MAC
        char flipped = parts[4].charAt(0) == 'A' ? 'B' : 'A';
        assertThat(service.verifySignature(parts[0] + "." + parts[1] + "." + parts[2] + "." + parts[3] + "." + flipped + parts[4].substring(1))).isFalse();
    }

    @Test
    void keyRotationPreservesV1VerificationAndMissingKeyVersionFailsSafely() {
        QrTokenService v1Service = new QrTokenService(properties(Map.of(1, KEY_V1), 1));
        QrTokenService.GeneratedTicketToken v1Token = v1Service.generate(55L);

        // Active version rotated to 2 while retaining key 1
        QrTokenService rotatedService = new QrTokenService(properties(Map.of(1, KEY_V1, 2, KEY_V2), 2));
        QrTokenService.GeneratedTicketToken v2Token = rotatedService.generate(55L);
        assertThat(v2Token.keyVersion()).isEqualTo(2);
        assertThat(rotatedService.verifySignature(v2Token.qrPayload())).isTrue();
        assertThat(rotatedService.verifySignature(v1Token.qrPayload())).isTrue();
        assertThat(rotatedService.regenerate(
                v1Token.ticketCode(), 55L, v1Token.qrNonce(), v1Token.keyVersion()
        )).isEqualTo(v1Token.qrPayload());

        // Unknown / retired key version
        QrTokenService onlyV2Service = new QrTokenService(properties(Map.of(2, KEY_V2), 2));
        assertThat(onlyV2Service.verifySignature(v1Token.qrPayload())).isFalse();
        assertThatThrownBy(() -> onlyV2Service.regenerate(v1Token.ticketCode(), 55L, v1Token.qrNonce(), 1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("version 1")
                .hasMessageNotContaining(KEY_V1)
                .hasMessageNotContaining(KEY_V2);
    }

    @Test
    void qrTokenOperationsNeverEmitSigningSecretsToLogs() {
        Logger logger = (Logger) LoggerFactory.getLogger("com.cinepulse.ticket");
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            QrTokenService service = new QrTokenService(properties(Map.of(1, KEY_V1, 2, KEY_V2), 2));
            QrTokenService.GeneratedTicketToken generated = service.generate(77L);
            service.regenerate(generated.ticketCode(), 77L, generated.qrNonce(), 2);
            service.verifySignature(generated.qrPayload());
            service.verifySignature("v99." + generated.ticketCode() + ".77." + generated.qrNonce() + ".bad");

            assertThat(appender.list)
                    .extracting(ILoggingEvent::getFormattedMessage)
                    .noneMatch(msg -> msg.contains(KEY_V1) || msg.contains(KEY_V2) || msg.contains(generated.qrNonce()));
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }
}
