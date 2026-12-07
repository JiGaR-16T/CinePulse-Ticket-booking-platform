package com.cinepulse.ticket;

import com.cinepulse.config.AppProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Approach A digital ticket cryptographic service implementing key-versioned HMAC-SHA256
 * payload signing, deterministic regeneration from stored {@code (ticket_code, booking_id, qr_nonce, key_version)},
 * and constant-time signature verification without storing or logging signing secrets.
 */
@Service
@Profile("!foundation-smoke")
public class QrTokenService {

    private static final char[] CROCKFORD_BASE32 = "0123456789ABCDEFGHJKMNPQRSTVWXYZ".toCharArray();
    private static final int TICKET_CODE_SUFFIX_LEN = 16;
    private static final int QR_NONCE_BYTES = 16;
    private static final String HMAC_ALG = "HmacSHA256";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Base64.Encoder URL_ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder URL_DECODER = Base64.getUrlDecoder();
    private static final HexFormat LOWER_HEX = HexFormat.of();
    private static final Pattern VERSION_PART = Pattern.compile("^v([1-9]\\d*)$");
    private static final Pattern TICKET_CODE_PATTERN = Pattern.compile("^TKT-[0-9A-HJKMNP-TV-Z]{16}$");

    private final AppProperties appProperties;

    public QrTokenService(AppProperties appProperties) {
        this.appProperties = appProperties;
    }

    public record GeneratedTicketToken(
            String ticketCode,
            String qrNonce,
            int keyVersion,
            String qrPayload,
            String qrTokenHash
    ) {
    }

    public record VerifiedQrToken(
            int keyVersion,
            String ticketCode,
            long bookingId,
            String qrNonce
    ) {
    }

    public GeneratedTicketToken generate(long bookingId) {
        if (bookingId <= 0) {
            throw new IllegalArgumentException("bookingId must be positive");
        }
        int keyVersion = appProperties.security().ticketActiveKeyVersion();
        String signingKey = requireSigningKey(keyVersion);

        String ticketCode = "TKT-" + randomCrockfordBase32(TICKET_CODE_SUFFIX_LEN);
        byte[] nonceBytes = new byte[QR_NONCE_BYTES];
        SECURE_RANDOM.nextBytes(nonceBytes);
        String qrNonce = URL_ENCODER.encodeToString(nonceBytes);

        String qrPayload = buildSignedPayload(keyVersion, ticketCode, bookingId, qrNonce, signingKey);
        String qrTokenHash = sha256HexLower(qrPayload);
        return new GeneratedTicketToken(ticketCode, qrNonce, keyVersion, qrPayload, qrTokenHash);
    }

    public String regenerate(Ticket ticket) {
        if (ticket == null || ticket.getBooking() == null || ticket.getBooking().getId() == null) {
            throw new IllegalArgumentException("Ticket with non-null bookingId is required");
        }
        String qrPayload = regenerate(
                ticket.getTicketCode(),
                ticket.getBooking().getId(),
                ticket.getQrNonce(),
                ticket.getKeyVersion()
        );
        String regeneratedHash = sha256HexLower(qrPayload);
        if (ticket.getQrTokenHash() == null
                || !MessageDigest.isEqual(
                        regeneratedHash.getBytes(StandardCharsets.UTF_8),
                        ticket.getQrTokenHash().getBytes(StandardCharsets.UTF_8))) {
            throw new IllegalStateException("Regenerated QR token hash does not match persisted ticket hash");
        }
        return qrPayload;
    }

    public String regenerate(String ticketCode, long bookingId, String qrNonce, int keyVersion) {
        if (!StringUtils.hasText(ticketCode) || bookingId <= 0 || !StringUtils.hasText(qrNonce) || keyVersion < 1) {
            throw new IllegalArgumentException("Invalid stored ticket components for QR regeneration");
        }
        String signingKey = requireSigningKey(keyVersion);
        return buildSignedPayload(keyVersion, ticketCode, bookingId, qrNonce, signingKey);
    }

    public boolean verifySignature(String qrPayload) {
        return parseAndVerify(qrPayload).isPresent();
    }

    /**
     * Parses {@code v<keyVersion>.<ticketCode>.<bookingId>.<nonce>.<mac>} and validates
     * key version presence plus constant-time HMAC-SHA256 verification.
     */
    public Optional<VerifiedQrToken> parseAndVerify(String qrPayload) {
        if (!StringUtils.hasText(qrPayload)) {
            return Optional.empty();
        }
        String[] parts = qrPayload.split("\\.", -1);
        if (parts.length != 5) {
            return Optional.empty();
        }
        Matcher versionMatcher = VERSION_PART.matcher(parts[0]);
        if (!versionMatcher.matches()) {
            return Optional.empty();
        }
        final int keyVersion;
        final long bookingId;
        try {
            keyVersion = Integer.parseInt(versionMatcher.group(1));
            bookingId = Long.parseLong(parts[2]);
        } catch (NumberFormatException ex) {
            return Optional.empty();
        }
        if (bookingId <= 0
                || !TICKET_CODE_PATTERN.matcher(parts[1]).matches()
                || !StringUtils.hasText(parts[3])
                || !StringUtils.hasText(parts[4])) {
            return Optional.empty();
        }

        String signingKey = appProperties.security().ticketHmacKeys().get(keyVersion);
        if (!StringUtils.hasText(signingKey)) {
            return Optional.empty();
        }

        final byte[] providedMac;
        try {
            providedMac = URL_DECODER.decode(parts[4]);
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }

        String canonicalPayload = parts[0] + "." + parts[1] + "." + parts[2] + "." + parts[3];
        byte[] expectedMac = computeHmacSha256(signingKey, canonicalPayload);
        if (!MessageDigest.isEqual(expectedMac, providedMac)) {
            return Optional.empty();
        }
        return Optional.of(new VerifiedQrToken(keyVersion, parts[1], bookingId, parts[3]));
    }

    public static String sha256HexLower(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return LOWER_HEX.formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }

    private String requireSigningKey(int keyVersion) {
        String key = appProperties.security().ticketHmacKeys().get(keyVersion);
        if (!StringUtils.hasText(key)) {
            throw new IllegalStateException("Missing ticket HMAC signing key for version " + keyVersion);
        }
        return key;
    }

    private static String buildSignedPayload(
            int keyVersion,
            String ticketCode,
            long bookingId,
            String qrNonce,
            String signingKey
    ) {
        String canonicalPayload = "v" + keyVersion + "." + ticketCode + "." + bookingId + "." + qrNonce;
        String mac = URL_ENCODER.encodeToString(computeHmacSha256(signingKey, canonicalPayload));
        return canonicalPayload + "." + mac;
    }

    private static byte[] computeHmacSha256(String secretKey, String canonicalPayload) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALG);
            mac.init(new SecretKeySpec(secretKey.getBytes(StandardCharsets.UTF_8), HMAC_ALG));
            return mac.doFinal(canonicalPayload.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to compute HMAC-SHA256 signature", ex);
        }
    }

    private static String randomCrockfordBase32(int length) {
        char[] out = new char[length];
        for (int i = 0; i < length; i++) {
            out[i] = CROCKFORD_BASE32[SECURE_RANDOM.nextInt(CROCKFORD_BASE32.length)];
        }
        return new String(out);
    }
}
