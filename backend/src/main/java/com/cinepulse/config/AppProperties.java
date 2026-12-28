package com.cinepulse.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Immutable, startup-validated configuration properties bound to {@code cinepulse.*}.
 * Sensitive secrets override empty defaults via environment variables and never appear in {@code toString()}.
 */
@Validated
@ConfigurationProperties(prefix = "cinepulse")
public record AppProperties(
        @Valid @NotNull Booking booking,
        @Valid @NotNull Payment payment,
        @Valid @NotNull Whatsapp whatsapp,
        @Valid @NotNull Security security,
        @Valid @NotNull Show show,
        @Valid Tmdb tmdb,
        @Valid Firebase firebase
) {

    @ConstructorBinding
    public AppProperties {
        show = show == null ? new Show(25) : show;
        tmdb = tmdb == null ? new Tmdb("", "", "https://api.themoviedb.org/3", "https://image.tmdb.org/t/p", 60) : tmdb;
        firebase = firebase == null ? new Firebase(false, "") : firebase;
    }

    public AppProperties(Booking booking, Payment payment, Whatsapp whatsapp, Security security) {
        this(booking, payment, whatsapp, security, new Show(25),
                new Tmdb("", "", "https://api.themoviedb.org/3", "https://image.tmdb.org/t/p", 60),
                new Firebase(false, ""));
    }

    public AppProperties(Booking booking, Payment payment, Whatsapp whatsapp, Security security, Show show) {
        this(booking, payment, whatsapp, security, show,
                new Tmdb("", "", "https://api.themoviedb.org/3", "https://image.tmdb.org/t/p", 60),
                new Firebase(false, ""));
    }

    public AppProperties(Booking booking, Payment payment, Whatsapp whatsapp, Security security, Show show, Tmdb tmdb) {
        this(booking, payment, whatsapp, security, show, tmdb, new Firebase(false, ""));
    }

    public record Firebase(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("") String credentialsFile,
            @DefaultValue("") String credentialsBase64
    ) {
        public Firebase(boolean enabled, String credentialsFile) {
            this(enabled, credentialsFile, "");
        }

        public boolean isConfigured() {
            return enabled && ((credentialsFile != null && !credentialsFile.isBlank())
                    || (credentialsBase64 != null && !credentialsBase64.isBlank()));
        }

        @Override
        public String toString() {
            return "Firebase[enabled=" + enabled + ", configured=" + isConfigured() + "]";
        }
    }

    public record Tmdb(
            @DefaultValue("") String readAccessToken,
            @DefaultValue("") String apiKey,
            @DefaultValue("https://api.themoviedb.org/3") @NotBlank String baseUrl,
            @DefaultValue("https://image.tmdb.org/t/p") @NotBlank String imageBaseUrl,
            @DefaultValue("60") @Min(1) @Max(1440) int cacheTtlMinutes
    ) {
        public boolean isConfigured() {
            return (readAccessToken != null && !readAccessToken.isBlank())
                    || (apiKey != null && !apiKey.isBlank());
        }

        @Override
        public String toString() {
            return "Tmdb[configured=" + isConfigured()
                    + ", baseUrl=" + baseUrl
                    + ", imageBaseUrl=" + imageBaseUrl
                    + ", cacheTtlMinutes=" + cacheTtlMinutes + "]";
        }
    }

    public record Show(
            @DefaultValue("25") @Min(1) @Max(99) int fillingFastPercent
    ) {
    }

    public record Booking(
            @DefaultValue("10") @Min(1) @Max(60) int holdMinutes,
            @DefaultValue("10") @Min(1) @Max(20) int maxSeatsPerBooking,
            @DefaultValue("2") @Min(0) @Max(48) int cancelCutoffHours,
            @DefaultValue("0.10") @NotNull @DecimalMin("0.00") @DecimalMax("1.00") BigDecimal convenienceFeeRate,
            @DefaultValue("150.00") @NotNull @DecimalMin("0.00") BigDecimal convenienceFeeMaxInr,
            @DefaultValue("15") @Min(1) @Max(60) int dateStripDays,
            @DefaultValue("15") @Min(1) @Max(60) int advanceBookingDays,
            @DefaultValue("20") @Min(1) @Max(1000) int holdRateLimitPerMinute,
            @DefaultValue("30000") @Min(50) @Max(300000) long holdSweepFixedDelayMs,
            @DefaultValue("100") @Min(1) @Max(1000) int holdSweepBatchSize,
            @DefaultValue("true") boolean holdSweepEnabled,
            @DefaultValue("0.85") @DecimalMin("0.10") @DecimalMax("1.00") double dbPoolShedThreshold
    ) {
        @ConstructorBinding
        public Booking {
        }

        public Booking(
                int holdMinutes,
                int maxSeatsPerBooking,
                int cancelCutoffHours,
                BigDecimal convenienceFeeRate,
                BigDecimal convenienceFeeMaxInr,
                int dateStripDays,
                int holdRateLimitPerMinute,
                long holdSweepFixedDelayMs,
                int holdSweepBatchSize,
                boolean holdSweepEnabled,
                double dbPoolShedThreshold
        ) {
            this(holdMinutes, maxSeatsPerBooking, cancelCutoffHours, convenienceFeeRate, convenienceFeeMaxInr,
                    dateStripDays, dateStripDays, holdRateLimitPerMinute, holdSweepFixedDelayMs,
                    holdSweepBatchSize, holdSweepEnabled, dbPoolShedThreshold);
        }

        public Booking(
                int holdMinutes,
                int maxSeatsPerBooking,
                int cancelCutoffHours,
                BigDecimal convenienceFeeRate,
                BigDecimal convenienceFeeMaxInr,
                int dateStripDays
        ) {
            this(holdMinutes, maxSeatsPerBooking, cancelCutoffHours, convenienceFeeRate, convenienceFeeMaxInr,
                    dateStripDays, dateStripDays, 20, 30000L, 100, true, 0.85);
        }

        public int effectiveAdvanceBookingDays() {
            return advanceBookingDays > 0 ? advanceBookingDays : Math.max(1, dateStripDays);
        }
    }

    public record Payment(
            @DefaultValue("MOCK") @NotNull String mode,
            @Valid Stripe stripe
    ) {
        @ConstructorBinding
        public Payment {
            stripe = stripe == null ? Stripe.emptyDefault() : stripe;
        }

        public Payment(String mode) {
            this(mode, Stripe.emptyDefault());
        }
    }

    public record Stripe(
            @DefaultValue("") String secretKey,
            @DefaultValue("") String publishableKey,
            @DefaultValue("") String webhookSecret
    ) {
        public static Stripe emptyDefault() {
            return new Stripe("", "", "");
        }

        public boolean isConfigured() {
            return secretKey != null && !secretKey.isBlank()
                    && publishableKey != null && !publishableKey.isBlank()
                    && webhookSecret != null && !webhookSecret.isBlank();
        }

        @Override
        public String toString() {
            return "Stripe[configured=" + isConfigured() + ", secrets=[REDACTED]]";
        }
    }

    public record Whatsapp(
            @DefaultValue("MOCK") @NotBlank String mode,
            @DefaultValue("false") boolean testEnabled,
            @DefaultValue("false") boolean liveEnabled,
            @DefaultValue("") String graphApiVersion,
            @DefaultValue("") String phoneNumberId,
            @DefaultValue("") String accessToken,
            @DefaultValue("") String verifyToken,
            @DefaultValue("") String appSecret,
            @DefaultValue("false") boolean useTemplate,
            @DefaultValue("cinepulse_booking_confirmed_v1") @NotBlank String templateName,
            @DefaultValue("5000") @Min(100) @Max(60000) int connectTimeoutMs,
            @DefaultValue("20000") @Min(100) @Max(120000) int readTimeoutMs,
            @DefaultValue("120") @Min(1) @Max(600) int outboxLeaseSeconds,
            @DefaultValue("10000") @Min(100) @Max(60000) int writeTimeoutMs,
            @DefaultValue("https://graph.facebook.com") @NotBlank String graphBaseUrl,
            @DefaultValue("true") boolean workerEnabled,
            @DefaultValue("5000") @Min(50) @Max(600000) long workerFixedDelayMs,
            @DefaultValue("10") @Min(1) @Max(100) int workerBatchSize,
            @DefaultValue("true") boolean leaseRecoveryEnabled,
            @DefaultValue("30000") @Min(50) @Max(600000) long leaseRecoveryFixedDelayMs,
            @DefaultValue({"1", "5", "15"}) @NotNull List<Integer> retryBackoffMinutes,
            @DefaultValue("262144") @Min(1024) @Max(2097152) int webhookMaxBodyBytes,
            @DefaultValue("120") @Min(1) @Max(10000) int webhookRateLimitPerMinute,
            @DefaultValue("META") @NotBlank String provider,
            @DefaultValue("") String twilioAccountSid,
            @DefaultValue("") String twilioAuthToken,
            @DefaultValue("whatsapp:+14155238886") String twilioWhatsappFrom,
            @DefaultValue("https://api.twilio.com") @NotBlank String twilioBaseUrl
    ) {
        @ConstructorBinding
        public Whatsapp {
            provider = provider == null || provider.isBlank() ? "META" : provider.trim();
            twilioWhatsappFrom = twilioWhatsappFrom == null || twilioWhatsappFrom.isBlank()
                    ? "whatsapp:+14155238886"
                    : twilioWhatsappFrom.trim();
            twilioBaseUrl = twilioBaseUrl == null || twilioBaseUrl.isBlank()
                    ? "https://api.twilio.com"
                    : twilioBaseUrl.trim();
            retryBackoffMinutes = retryBackoffMinutes == null || retryBackoffMinutes.isEmpty()
                    ? List.of(1, 5, 15)
                    : List.copyOf(retryBackoffMinutes);
        }

        public Whatsapp(
                String mode,
                boolean testEnabled,
                boolean liveEnabled,
                String graphApiVersion,
                String phoneNumberId,
                String accessToken,
                String verifyToken,
                String appSecret,
                boolean useTemplate,
                String templateName,
                int connectTimeoutMs,
                int readTimeoutMs,
                int outboxLeaseSeconds,
                int writeTimeoutMs,
                String graphBaseUrl,
                boolean workerEnabled,
                long workerFixedDelayMs,
                int workerBatchSize,
                boolean leaseRecoveryEnabled,
                long leaseRecoveryFixedDelayMs,
                List<Integer> retryBackoffMinutes,
                int webhookMaxBodyBytes,
                int webhookRateLimitPerMinute
        ) {
            this(
                    mode,
                    testEnabled,
                    liveEnabled,
                    graphApiVersion,
                    phoneNumberId,
                    accessToken,
                    verifyToken,
                    appSecret,
                    useTemplate,
                    templateName,
                    connectTimeoutMs,
                    readTimeoutMs,
                    outboxLeaseSeconds,
                    writeTimeoutMs,
                    graphBaseUrl,
                    workerEnabled,
                    workerFixedDelayMs,
                    workerBatchSize,
                    leaseRecoveryEnabled,
                    leaseRecoveryFixedDelayMs,
                    retryBackoffMinutes,
                    webhookMaxBodyBytes,
                    webhookRateLimitPerMinute,
                    "META",
                    "",
                    "",
                    "whatsapp:+14155238886",
                    "https://api.twilio.com"
            );
        }

        public Whatsapp(
                String mode,
                boolean testEnabled,
                boolean liveEnabled,
                String graphApiVersion,
                String phoneNumberId,
                String accessToken,
                String verifyToken,
                String appSecret,
                boolean useTemplate,
                String templateName,
                int connectTimeoutMs,
                int readTimeoutMs,
                int outboxLeaseSeconds
        ) {
            this(
                    mode,
                    testEnabled,
                    liveEnabled,
                    graphApiVersion,
                    phoneNumberId,
                    accessToken,
                    verifyToken,
                    appSecret,
                    useTemplate,
                    templateName,
                    connectTimeoutMs,
                    readTimeoutMs,
                    outboxLeaseSeconds,
                    10000,
                    "https://graph.facebook.com",
                    true,
                    5000L,
                    10,
                    true,
                    30000L,
                    List.of(1, 5, 15),
                    262144,
                    120
            );
        }

        public Whatsapp(
                String mode,
                boolean testEnabled,
                boolean liveEnabled,
                String graphApiVersion,
                String phoneNumberId,
                String accessToken,
                String verifyToken,
                String appSecret,
                boolean useTemplate,
                String templateName,
                int connectTimeoutMs,
                int readTimeoutMs,
                int outboxLeaseSeconds,
                int writeTimeoutMs,
                String graphBaseUrl,
                boolean workerEnabled,
                long workerFixedDelayMs,
                int workerBatchSize,
                boolean leaseRecoveryEnabled,
                long leaseRecoveryFixedDelayMs,
                List<Integer> retryBackoffMinutes
        ) {
            this(
                    mode,
                    testEnabled,
                    liveEnabled,
                    graphApiVersion,
                    phoneNumberId,
                    accessToken,
                    verifyToken,
                    appSecret,
                    useTemplate,
                    templateName,
                    connectTimeoutMs,
                    readTimeoutMs,
                    outboxLeaseSeconds,
                    writeTimeoutMs,
                    graphBaseUrl,
                    workerEnabled,
                    workerFixedDelayMs,
                    workerBatchSize,
                    leaseRecoveryEnabled,
                    leaseRecoveryFixedDelayMs,
                    retryBackoffMinutes,
                    262144,
                    120
            );
        }

        @Override
        public String toString() {
            return "Whatsapp[mode=" + mode
                    + ", provider=" + provider
                    + ", testEnabled=" + testEnabled
                    + ", liveEnabled=" + liveEnabled
                    + ", graphApiVersion=" + graphApiVersion
                    + ", graphBaseUrl=" + graphBaseUrl
                    + ", useTemplate=" + useTemplate
                    + ", templateName=" + templateName
                    + ", connectTimeoutMs=" + connectTimeoutMs
                    + ", writeTimeoutMs=" + writeTimeoutMs
                    + ", readTimeoutMs=" + readTimeoutMs
                    + ", outboxLeaseSeconds=" + outboxLeaseSeconds
                    + ", workerEnabled=" + workerEnabled
                    + ", leaseRecoveryEnabled=" + leaseRecoveryEnabled
                    + ", credentials=[REDACTED]]";
        }
    }

    public record Security(
            @DefaultValue("") String jwtSecret,
            @DefaultValue("") String refreshTokenPepper,
            @NotNull Map<Integer, String> ticketHmacKeys,
            @DefaultValue("1") @Min(1) int ticketActiveKeyVersion,
            @DefaultValue({"http://localhost:5173", "https://localhost", "http://localhost"})
            @NotNull List<String> corsAllowedOrigins,
            @DefaultValue({"https://localhost"})
            @NotNull List<String> mobileAllowedOrigins,
            @DefaultValue("true") boolean cookieSecure,
            @DefaultValue("15") @Min(1) @Max(1440) int accessTokenMinutes,
            @DefaultValue("7") @Min(1) @Max(90) int refreshTokenDays,
            @DefaultValue("60") @Min(1) @Max(3600) int authzCacheSeconds,
            @DefaultValue("10") @Min(1) @Max(1000) int loginRateLimitPerMinute,
            @DefaultValue("5") @Min(1) @Max(1000) int forgotPasswordRateLimitPerMinute,
            @DefaultValue("900") @Min(1) @Max(86400) long passwordResetTtlSeconds
    ) {
        @ConstructorBinding
        public Security {
            ticketHmacKeys = ticketHmacKeys == null ? Map.of() : Map.copyOf(ticketHmacKeys);
            corsAllowedOrigins = corsAllowedOrigins == null ? List.of() : List.copyOf(corsAllowedOrigins);
            mobileAllowedOrigins = mobileAllowedOrigins == null ? List.of() : List.copyOf(mobileAllowedOrigins);
        }

        public Security(
                String jwtSecret,
                String refreshTokenPepper,
                Map<Integer, String> ticketHmacKeys,
                int ticketActiveKeyVersion,
                List<String> corsAllowedOrigins,
                List<String> mobileAllowedOrigins,
                boolean cookieSecure,
                int accessTokenMinutes,
                int refreshTokenDays,
                int authzCacheSeconds,
                int loginRateLimitPerMinute,
                int forgotPasswordRateLimitPerMinute
        ) {
            this(
                    jwtSecret,
                    refreshTokenPepper,
                    ticketHmacKeys,
                    ticketActiveKeyVersion,
                    corsAllowedOrigins,
                    mobileAllowedOrigins,
                    cookieSecure,
                    accessTokenMinutes,
                    refreshTokenDays,
                    authzCacheSeconds,
                    loginRateLimitPerMinute,
                    forgotPasswordRateLimitPerMinute,
                    900L
            );
        }

        @Override
        public String toString() {
            return "Security[ticketKeyVersions=" + ticketHmacKeys.keySet()
                    + ", ticketActiveKeyVersion=" + ticketActiveKeyVersion
                    + ", corsAllowedOrigins=" + corsAllowedOrigins
                    + ", mobileAllowedOrigins=" + mobileAllowedOrigins
                    + ", cookieSecure=" + cookieSecure
                    + ", accessTokenMinutes=" + accessTokenMinutes
                    + ", refreshTokenDays=" + refreshTokenDays
                    + ", authzCacheSeconds=" + authzCacheSeconds
                    + ", loginRateLimitPerMinute=" + loginRateLimitPerMinute
                    + ", forgotPasswordRateLimitPerMinute=" + forgotPasswordRateLimitPerMinute
                    + ", secrets=[REDACTED]]";
        }
    }
}
