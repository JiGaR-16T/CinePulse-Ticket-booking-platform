package com.cinepulse.payment.youpi;

import org.springframework.util.StringUtils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.HexFormat;

/**
 * Constant-time HMAC-SHA256 webhook signature and timestamp freshness verifier for YouPI PG V2
 * ({@code X-Gateway-Signature}, {@code X-Gateway-Signature-V2}, and {@code X-Gateway-Timestamp}).
 */
public final class YoupiWebhookVerifier {

    private static final String SIGNATURE_PREFIX = "sha256=";
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final int EXPECTED_SHA256_BYTES = 32;

    private YoupiWebhookVerifier() {
    }

    public record VerificationResult(boolean valid, String reasonCode, String detail) {
        public static VerificationResult ok() {
            return new VerificationResult(true, null, null);
        }

        public static VerificationResult fail(String reasonCode, String detail) {
            return new VerificationResult(false, reasonCode, detail);
        }
    }

    public static VerificationResult verify(
            String webhookSecret,
            byte[] rawBody,
            String signatureHeader,
            String signatureV2Header,
            String timestampHeader,
            String deliveryIdHeader,
            long toleranceMs,
            Clock clock
    ) {
        if (!StringUtils.hasText(webhookSecret) || rawBody == null || rawBody.length == 0) {
            return VerificationResult.fail("INVALID_WEBHOOK_REQUEST", "Webhook secret or body missing");
        }
        if (!StringUtils.hasText(deliveryIdHeader)) {
            return VerificationResult.fail("MISSING_DELIVERY_ID", "Missing X-Gateway-Delivery-Id header");
        }
        if (!verifyHmacHex(webhookSecret, rawBody, signatureHeader)) {
            return VerificationResult.fail("INVALID_WEBHOOK_SIGNATURE", "X-Gateway-Signature mismatch");
        }
        if (!StringUtils.hasText(timestampHeader)) {
            return VerificationResult.fail("MISSING_WEBHOOK_TIMESTAMP", "Missing X-Gateway-Timestamp header");
        }

        long timestampMs;
        try {
            timestampMs = Long.parseLong(timestampHeader.trim());
        } catch (NumberFormatException ex) {
            return VerificationResult.fail("INVALID_WEBHOOK_TIMESTAMP", "Invalid X-Gateway-Timestamp format");
        }

        long nowMs = clock.millis();
        if (Math.abs(nowMs - timestampMs) > toleranceMs) {
            return VerificationResult.fail("STALE_WEBHOOK_TIMESTAMP", "Webhook timestamp outside allowed freshness window");
        }

        if (StringUtils.hasText(signatureV2Header)) {
            byte[] prefix = (timestampHeader.trim() + ".").getBytes(StandardCharsets.UTF_8);
            byte[] v2Payload = new byte[prefix.length + rawBody.length];
            System.arraycopy(prefix, 0, v2Payload, 0, prefix.length);
            System.arraycopy(rawBody, 0, v2Payload, prefix.length, rawBody.length);
            if (!verifyHmacHex(webhookSecret, v2Payload, signatureV2Header)) {
                return VerificationResult.fail("INVALID_WEBHOOK_SIGNATURE_V2", "X-Gateway-Signature-V2 mismatch");
            }
        }

        return VerificationResult.ok();
    }

    public static boolean verifyHmacHex(String secret, byte[] messageBytes, String signatureHeader) {
        if (!StringUtils.hasText(secret) || messageBytes == null || !StringUtils.hasText(signatureHeader)) {
            return false;
        }
        String trimmed = signatureHeader.trim();
        if (!trimmed.startsWith(SIGNATURE_PREFIX)) {
            return false;
        }
        String hexPart = trimmed.substring(SIGNATURE_PREFIX.length());
        if (hexPart.length() != EXPECTED_SHA256_BYTES * 2) {
            return false;
        }
        byte[] providedBytes;
        try {
            providedBytes = HexFormat.of().parseHex(hexPart);
        } catch (IllegalArgumentException ex) {
            return false;
        }
        byte[] expectedBytes = computeHmacSha256(secret, messageBytes);
        return MessageDigest.isEqual(expectedBytes, providedBytes);
    }

    public static String signV1(String secret, byte[] rawBody) {
        return SIGNATURE_PREFIX + HexFormat.of().formatHex(computeHmacSha256(secret, rawBody));
    }

    public static String signV2(String secret, long timestampMs, byte[] rawBody) {
        byte[] prefix = (timestampMs + ".").getBytes(StandardCharsets.UTF_8);
        byte[] payload = new byte[prefix.length + rawBody.length];
        System.arraycopy(prefix, 0, payload, 0, prefix.length);
        System.arraycopy(rawBody, 0, payload, prefix.length, rawBody.length);
        return SIGNATURE_PREFIX + HexFormat.of().formatHex(computeHmacSha256(secret, payload));
    }

    private static byte[] computeHmacSha256(String secret, byte[] data) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            return mac.doFinal(data);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to initialize HMAC-SHA256 verifier", ex);
        }
    }
}
