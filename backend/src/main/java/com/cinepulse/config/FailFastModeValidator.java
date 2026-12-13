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
 * Startup fail-fast guard enforcing safe MOCK-only payments, permanently disabled LIVE WhatsApp,
 * required TEST WhatsApp credentials when enabled, minimum 32-byte cryptographic secrets,
 * and strict production Flyway migration path isolation. Skipped only under {@code foundation-smoke}.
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
        validateProdFlywayIsolation();
    }

    private void validatePaymentMode() {
        String mode = properties.payment().mode();
        if (!"MOCK".equals(mode)) {
            throw new IllegalStateException(
                    "Unsupported PAYMENT_MODE configured (only 'MOCK' is permitted; got '"
                            + sanitizeModeLabel(mode) + "')"
            );
        }
        AppProperties.Youpi youpi = properties.payment().youpi();
        if (youpi != null && youpi.enabled()) {
            if (!StringUtils.hasText(youpi.apiUrl())
                    || !StringUtils.hasText(youpi.portalUrl())
                    || !StringUtils.hasText(youpi.merchantId())
                    || !StringUtils.hasText(youpi.merchantKey())
                    || !StringUtils.hasText(youpi.webhookSecret())) {
                throw new IllegalStateException(
                        "YOUPI_ENABLED=true requires non-blank YOUPI_API_URL, YOUPI_PORTAL_URL, "
                                + "YOUPI_MERCHANT_ID, YOUPI_MERCHANT_KEY, and YOUPI_WEBHOOK_SECRET"
                );
            }
        }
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
