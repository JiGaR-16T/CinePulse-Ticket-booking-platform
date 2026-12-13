package com.cinepulse.payment.youpi;

import com.cinepulse.payment.youpi.YoupiWebhookVerifier.VerificationResult;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class YoupiWebhookVerifierTest {

    private static final String SECRET = "test-youpi-webhook-secret-32-bytes-minimum-key";
    private static final Instant NOW = Instant.parse("2026-12-13T10:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final long ONE_HOUR_MS = 3_600_000L;

    @Test
    void acceptsValidV1AndV2SignatureWithFreshTimestamp() {
        byte[] raw = "{\"event\": \"OBSERVED_SUCCESS\", \"paymentId\": \"pay-1\", \"amountPaise\": 49900}"
                .getBytes(StandardCharsets.UTF_8);
        long ts = NOW.minusSeconds(30).toEpochMilli();
        String sig1 = YoupiWebhookVerifier.signV1(SECRET, raw);
        String sig2 = YoupiWebhookVerifier.signV2(SECRET, ts, raw);

        VerificationResult res = YoupiWebhookVerifier.verify(
                SECRET, raw, sig1, sig2, String.valueOf(ts), "deliv-123", ONE_HOUR_MS, FIXED_CLOCK
        );

        assertThat(res.valid()).isTrue();
    }

    @Test
    void rejectsBadSignatureAndMutatedRawBytes() {
        byte[] raw = "{\"event\": \"OBSERVED_SUCCESS\", \"amountPaise\": 49900}"
                .getBytes(StandardCharsets.UTF_8);
        byte[] compacted = "{\"event\":\"OBSERVED_SUCCESS\",\"amountPaise\":49900}"
                .getBytes(StandardCharsets.UTF_8);
        long ts = NOW.toEpochMilli();
        String sig1 = YoupiWebhookVerifier.signV1(SECRET, raw);
        String sig2 = YoupiWebhookVerifier.signV2(SECRET, ts, raw);

        assertThat(YoupiWebhookVerifier.verify(
                SECRET, raw, "sha256=" + "0".repeat(64), sig2, String.valueOf(ts), "deliv-1", ONE_HOUR_MS, FIXED_CLOCK
        ).valid()).isFalse();

        // Compacted/reserialized JSON must fail raw-byte signature verification
        assertThat(YoupiWebhookVerifier.verify(
                SECRET, compacted, sig1, sig2, String.valueOf(ts), "deliv-1", ONE_HOUR_MS, FIXED_CLOCK
        ).valid()).isFalse();

        // Mismatched V2 signature must also fail even if V1 matches
        assertThat(YoupiWebhookVerifier.verify(
                SECRET, raw, sig1, "sha256=" + "f".repeat(64), String.valueOf(ts), "deliv-1", ONE_HOUR_MS, FIXED_CLOCK
        ).valid()).isFalse();
    }

    @Test
    void rejectsOldTimestampAndMissingHeaders() {
        byte[] raw = "{\"event\":\"OBSERVED_SUCCESS\"}".getBytes(StandardCharsets.UTF_8);
        long staleTs = NOW.minusMillis(ONE_HOUR_MS + 10_000L).toEpochMilli();
        String sig1 = YoupiWebhookVerifier.signV1(SECRET, raw);
        String sig2 = YoupiWebhookVerifier.signV2(SECRET, staleTs, raw);

        VerificationResult staleRes = YoupiWebhookVerifier.verify(
                SECRET, raw, sig1, sig2, String.valueOf(staleTs), "deliv-stale", ONE_HOUR_MS, FIXED_CLOCK
        );
        assertThat(staleRes.valid()).isFalse();
        assertThat(staleRes.reasonCode()).isEqualTo("STALE_WEBHOOK_TIMESTAMP");

        long freshTs = NOW.toEpochMilli();
        VerificationResult missingDelivery = YoupiWebhookVerifier.verify(
                SECRET, raw, sig1, null, String.valueOf(freshTs), "  ", ONE_HOUR_MS, FIXED_CLOCK
        );
        assertThat(missingDelivery.valid()).isFalse();
        assertThat(missingDelivery.reasonCode()).isEqualTo("MISSING_DELIVERY_ID");
    }
}
