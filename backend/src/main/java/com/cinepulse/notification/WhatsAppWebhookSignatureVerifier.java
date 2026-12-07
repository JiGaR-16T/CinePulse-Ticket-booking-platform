package com.cinepulse.notification;

import org.springframework.util.StringUtils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * Constant-time cryptographic verification helpers for Meta WhatsApp webhooks
 * (GET {@code hub.verify_token} handshake and POST {@code X-Hub-Signature-256} HMAC-SHA256
 * over exact raw HTTP body bytes).
 */
public final class WhatsAppWebhookSignatureVerifier {

    private static final String SIGNATURE_PREFIX = "sha256=";
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final int EXPECTED_SHA256_BYTES = 32;

    private WhatsAppWebhookSignatureVerifier() {
    }

    public static boolean verifyVerifyToken(String expectedVerifyToken, String providedVerifyToken) {
        if (!StringUtils.hasText(expectedVerifyToken) || !StringUtils.hasText(providedVerifyToken)) {
            return false;
        }
        return MessageDigest.isEqual(
                expectedVerifyToken.getBytes(StandardCharsets.UTF_8),
                providedVerifyToken.getBytes(StandardCharsets.UTF_8)
        );
    }

    public static boolean verifySignature(String appSecret, byte[] rawBody, String signatureHeader) {
        if (!StringUtils.hasText(appSecret) || rawBody == null || !StringUtils.hasText(signatureHeader)) {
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
        byte[] expectedBytes = computeHmacSha256(appSecret, rawBody);
        return MessageDigest.isEqual(expectedBytes, providedBytes);
    }

    static byte[] computeHmacSha256(String appSecret, byte[] rawBody) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(appSecret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            return mac.doFinal(rawBody);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to initialize HMAC-SHA256 verifier", ex);
        }
    }

    static String signHexForTestOrHeader(String appSecret, byte[] rawBody) {
        return SIGNATURE_PREFIX + HexFormat.of().formatHex(computeHmacSha256(appSecret, rawBody));
    }
}
