package com.cinepulse.config;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Startup fail-fast guard enforcing {@code MOCK} or test-mode {@code STRIPE} payments (rejecting
 * any {@code sk_live_}/{@code pk_live_} keys), permanently disabled LIVE WhatsApp, required TEST
 * WhatsApp credentials when enabled, minimum 32-byte cryptographic secrets, and strict production
 * Flyway migration path isolation. Skipped only under {@code foundation-smoke}.
 */
@Component
@Profile("!foundation-smoke")
public class FailFastModeValidator {

    private static final int MIN_SECRET_BYTES = 32;

    private final AppProperties properties;
    private final Environment environment;
    private final List<String> flywayLocations;

    public FailFastModeValidator(
            AppProperties properties,
            Environment environment,
            @Value("${spring.flyway.locations:}") List<String> flywayLocations
    ) {
        this.properties = properties;
        this.environment = environment;
        this.flywayLocations = flywayLocations == null ? List.of() : flywayLocations;
    }

    @PostConstruct
    public void validate() {
        validatePaymentMode();
        validateWhatsappMode();
        validateSecuritySecrets();
        validateOptionalNotificationChannels();
        validateProdFlywayIsolation();
    }

    private void validateOptionalNotificationChannels() {
        if (environment.getProperty("cinepulse.telegram.enabled", Boolean.class, false)) {
            if (!StringUtils.hasText(environment.getProperty("cinepulse.telegram.bot-token"))) {
                throw new IllegalStateException("TELEGRAM_ENABLED=true requires non-blank TELEGRAM_BOT_TOKEN");
            }
            if (!StringUtils.hasText(environment.getProperty("cinepulse.telegram.webhook-secret"))) {
                throw new IllegalStateException("TELEGRAM_ENABLED=true requires non-blank TELEGRAM_WEBHOOK_SECRET");
            }
        }
        if (environment.getProperty("cinepulse.email.gmail-script-enabled", Boolean.class, false)) {
            String url = environment.getProperty("cinepulse.email.gmail-script-url", "");
            String secret = environment.getProperty("cinepulse.email.gmail-script-secret", "");
            if (!StringUtils.hasText(url) || !url.trim().startsWith("https://")) {
                throw new IllegalStateException("GMAIL_SCRIPT_ENABLED=true requires an https:// GMAIL_SCRIPT_URL");
            }
            if (!StringUtils.hasText(secret) || secret.trim().length() < 16) {
                throw new IllegalStateException("GMAIL_SCRIPT_ENABLED=true requires GMAIL_SCRIPT_SECRET (min 16 chars)");
            }
        }
        if (environment.getProperty("cinepulse.email.smtp-enabled", Boolean.class, false)) {
            if (!StringUtils.hasText(environment.getProperty("cinepulse.email.smtp-username"))
                    || !StringUtils.hasText(environment.getProperty("cinepulse.email.smtp-password"))) {
                throw new IllegalStateException("SMTP_ENABLED=true requires non-blank SMTP_USERNAME and SMTP_PASSWORD");
            }
        }
    }

    private void validatePaymentMode() {
        String mode = properties.payment().mode();
        AppProperties.Stripe stripe = properties.payment().stripe();

        // Always reject live Stripe keys regardless of active PAYMENT_MODE
        if (stripe != null) {
            if (isLiveStripeKey(stripe.secretKey(), "sk_live_")) {
                throw new IllegalStateException(
                        "STRIPE_SECRET_KEY with live prefix 'sk_live_' is strictly prohibited (test keys only)"
                );
            }
            if (isLiveStripeKey(stripe.publishableKey(), "pk_live_")) {
                throw new IllegalStateException(
                        "STRIPE_PUBLISHABLE_KEY with live prefix 'pk_live_' is strictly prohibited (test keys only)"
                );
            }
        }

        if ("MOCK".equals(mode)) {
            return;
        }
        if ("STRIPE".equals(mode)) {
            if (stripe == null
                    || !StringUtils.hasText(stripe.secretKey())
                    || !StringUtils.hasText(stripe.publishableKey())
                    || !StringUtils.hasText(stripe.webhookSecret())) {
                throw new IllegalStateException(
                        "PAYMENT_MODE=STRIPE requires non-blank STRIPE_SECRET_KEY, STRIPE_PUBLISHABLE_KEY, and STRIPE_WEBHOOK_SECRET"
                );
            }
            if (!stripe.secretKey().trim().startsWith("sk_test_")) {
                throw new IllegalStateException(
                        "STRIPE_SECRET_KEY must be a Stripe test key starting with 'sk_test_'"
                );
            }
            if (!stripe.publishableKey().trim().startsWith("pk_test_")) {
                throw new IllegalStateException(
                        "STRIPE_PUBLISHABLE_KEY must be a Stripe test key starting with 'pk_test_'"
                );
            }
            return;
        }
        throw new IllegalStateException(
                "Unsupported PAYMENT_MODE configured (only 'MOCK' or 'STRIPE' is permitted; got '"
                        + sanitizeModeLabel(mode) + "')"
        );
    }

    private static boolean isLiveStripeKey(String key, String livePrefix) {
        return key != null && key.trim().startsWith(livePrefix);
    }

    private void validateWhatsappMode() {
        AppProperties.Whatsapp wa = properties.whatsapp();
        if (wa.liveEnabled()) {
            throw new IllegalStateException("WHATSAPP_LIVE_ENABLED=true is permanently prohibited");
        }
        String mode = wa.mode() == null ? "" : wa.mode().trim().toUpperCase(Locale.ROOT);
        if ("LIVE".equals(mode)) {
            throw new IllegalStateException("WHATSAPP_MODE=LIVE is permanently prohibited");
        }
        if ("MOCK".equals(mode)) {
            return;
        }
        if ("TEST".equals(mode)) {
            if (!wa.testEnabled()) {
                throw new IllegalStateException(
                        "WHATSAPP_MODE=TEST requires WHATSAPP_TEST_ENABLED=true"
                );
            }
            String provider = wa.provider() == null ? "META" : wa.provider().trim().toUpperCase(Locale.ROOT);
            if ("TWILIO".equals(provider)) {
                if (!StringUtils.hasText(wa.twilioAccountSid())
                        || !StringUtils.hasText(wa.twilioAuthToken())
                        || !StringUtils.hasText(wa.twilioWhatsappFrom())
                        || !StringUtils.hasText(wa.twilioBaseUrl())) {
                    throw new IllegalStateException(
                            "WHATSAPP_MODE=TEST with WHATSAPP_PROVIDER=TWILIO requires non-blank "
                                    + "TWILIO_ACCOUNT_SID, TWILIO_AUTH_TOKEN, TWILIO_WHATSAPP_FROM, and twilioBaseUrl"
                    );
                }
                return;
            }
            if (!"META".equals(provider)) {
                throw new IllegalStateException(
                        "Unsupported WHATSAPP_PROVIDER '" + sanitizeModeLabel(provider) + "' (expected META or TWILIO)"
                );
            }
            if (!StringUtils.hasText(wa.graphApiVersion())
                    || !StringUtils.hasText(wa.graphBaseUrl())
                    || !StringUtils.hasText(wa.phoneNumberId())
                    || !StringUtils.hasText(wa.accessToken())
                    || !StringUtils.hasText(wa.verifyToken())
                    || !StringUtils.hasText(wa.appSecret())) {
                throw new IllegalStateException(
                        "WHATSAPP_MODE=TEST requires non-blank graphApiVersion, graphBaseUrl, phoneNumberId, "
                                + "accessToken, verifyToken, and appSecret"
                );
            }
            return;
        }
        throw new IllegalStateException(
                "Unsupported WHATSAPP_MODE '" + sanitizeModeLabel(mode) + "' (expected MOCK or TEST)"
        );
    }

    private void validateSecuritySecrets() {
        AppProperties.Security security = properties.security();
        requireMinBytes(security.jwtSecret(), "JWT_SECRET");
        requireMinBytes(security.refreshTokenPepper(), "REFRESH_TOKEN_PEPPER");

        Map<Integer, String> keys = security.ticketHmacKeys();
        int activeVersion = security.ticketActiveKeyVersion();
        if (keys == null || !keys.containsKey(activeVersion)) {
            throw new IllegalStateException(
                    "APP_TICKET_HMAC_KEYS must define a secret for active key version " + activeVersion
            );
        }
        for (Map.Entry<Integer, String> entry : keys.entrySet()) {
            if (entry.getKey() == null || entry.getKey() < 1) {
                throw new IllegalStateException("APP_TICKET_HMAC_KEYS contains an invalid key version");
            }
            requireMinBytes(entry.getValue(), "APP_TICKET_HMAC_KEYS[" + entry.getKey() + "]");
        }
    }

    private void validateProdFlywayIsolation() {
        if (environment.acceptsProfiles(Profiles.of("prod"))) {
            for (String location : flywayLocations) {
                if (location != null && location.toLowerCase(Locale.ROOT).contains("dev")) {
                    throw new IllegalStateException(
                            "Production profile must never configure a Flyway migration location referencing 'dev'"
                    );
                }
            }
        }
    }

    private static void requireMinBytes(String secretValue, String name) {
        if (!StringUtils.hasText(secretValue)
                || secretValue.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                    name + " must be configured with at least " + MIN_SECRET_BYTES + " bytes"
            );
        }
    }

    private static String sanitizeModeLabel(String mode) {
        return mode == null ? "<null>" : (mode.isBlank() ? "<blank>" : mode);
    }
}
