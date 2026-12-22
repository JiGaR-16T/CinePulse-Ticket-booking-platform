package com.cinepulse.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FailFastModeValidatorTest {

    private static final String VALID_JWT_SECRET = "test-jwt-secret-minimum-32-bytes-long-ok";
    private static final String VALID_PEPPER = "test-refresh-pepper-min-32-bytes-long-ok";
    private static final String VALID_HMAC = "test-ticket-hmac-key-min-32-bytes-long-ok";

    @Test
    void validMockConfigPasses() {
        FailFastModeValidator validator = new FailFastModeValidator(
                baseProperties("MOCK", "MOCK", false, false, true, VALID_JWT_SECRET, VALID_PEPPER, Map.of(1, VALID_HMAC)),
                new MockEnvironment().withProperty("spring.profiles.active", "dev"),
                List.of("classpath:db/migration/common", "classpath:db/migration/dev")
        );

        assertThatCode(validator::validate).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"DEMO", "LIVE", "mock", "RAZORPAY", "YOUPI"})
    void unsupportedPaymentModeFailsFastWithoutLeakingSecrets(String paymentMode) {
        FailFastModeValidator validator = new FailFastModeValidator(
                baseProperties(paymentMode, "MOCK", false, false, true, VALID_JWT_SECRET, VALID_PEPPER, Map.of(1, VALID_HMAC)),
                new MockEnvironment(),
                List.of("classpath:db/migration/common")
        );

        assertThatThrownBy(validator::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("PAYMENT_MODE")
                .hasMessageNotContaining(VALID_JWT_SECRET)
                .hasMessageNotContaining(VALID_PEPPER)
                .hasMessageNotContaining(VALID_HMAC);
    }

    @Test
    void whatsappLiveEnabledFailsFast() {
        FailFastModeValidator validator = new FailFastModeValidator(
                baseProperties("MOCK", "MOCK", false, true, true, VALID_JWT_SECRET, VALID_PEPPER, Map.of(1, VALID_HMAC)),
                new MockEnvironment(),
                List.of("classpath:db/migration/common")
        );

        assertThatThrownBy(validator::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("WHATSAPP_LIVE_ENABLED");
    }

    @Test
    void whatsappModeLiveFailsFast() {
        FailFastModeValidator validator = new FailFastModeValidator(
                baseProperties("MOCK", "LIVE", false, false, true, VALID_JWT_SECRET, VALID_PEPPER, Map.of(1, VALID_HMAC)),
                new MockEnvironment(),
                List.of("classpath:db/migration/common")
        );

        assertThatThrownBy(validator::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("WHATSAPP_MODE=LIVE");
    }

    @Test
    void whatsappModeTestWithoutEnableFlagOrMetaSettingsFailsFast() {
        FailFastModeValidator missingFlag = new FailFastModeValidator(
                baseProperties("MOCK", "TEST", false, false, true, VALID_JWT_SECRET, VALID_PEPPER, Map.of(1, VALID_HMAC)),
                new MockEnvironment(),
                List.of("classpath:db/migration/common")
        );

        assertThatThrownBy(missingFlag::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("WHATSAPP_TEST_ENABLED");

        FailFastModeValidator missingCreds = new FailFastModeValidator(
                baseProperties("MOCK", "TEST", true, false, false, VALID_JWT_SECRET, VALID_PEPPER, Map.of(1, VALID_HMAC)),
                new MockEnvironment(),
                List.of("classpath:db/migration/common")
        );

        assertThatThrownBy(missingCreds::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("graphApiVersion");
    }

    @Test
    void whatsappModeTestWithAllSettingsPasses() {
        FailFastModeValidator validTest = new FailFastModeValidator(
                baseProperties("MOCK", "TEST", true, false, true, VALID_JWT_SECRET, VALID_PEPPER, Map.of(1, VALID_HMAC)),
                new MockEnvironment(),
                List.of("classpath:db/migration/common")
        );

        assertThatCode(validTest::validate).doesNotThrowAnyException();
    }

    @Test
    void shortSecretsAndMissingActiveHmacKeyFailWithoutSecretDisclosure() {
        String shortSecret = "too-short-secret-value";
        FailFastModeValidator shortJwt = new FailFastModeValidator(
                baseProperties("MOCK", "MOCK", false, false, true, shortSecret, VALID_PEPPER, Map.of(1, VALID_HMAC)),
                new MockEnvironment(),
                List.of("classpath:db/migration/common")
        );
        assertThatThrownBy(shortJwt::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET")
                .hasMessageNotContaining(shortSecret);

        FailFastModeValidator shortPepper = new FailFastModeValidator(
                baseProperties("MOCK", "MOCK", false, false, true, VALID_JWT_SECRET, shortSecret, Map.of(1, VALID_HMAC)),
                new MockEnvironment(),
                List.of("classpath:db/migration/common")
        );
        assertThatThrownBy(shortPepper::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("REFRESH_TOKEN_PEPPER")
                .hasMessageNotContaining(shortSecret);

        FailFastModeValidator shortHmac = new FailFastModeValidator(
                baseProperties("MOCK", "MOCK", false, false, true, VALID_JWT_SECRET, VALID_PEPPER, Map.of(1, shortSecret)),
                new MockEnvironment(),
                List.of("classpath:db/migration/common")
        );
        assertThatThrownBy(shortHmac::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_TICKET_HMAC_KEYS")
                .hasMessageNotContaining(shortSecret);

        FailFastModeValidator missingActiveKey = new FailFastModeValidator(
                baseProperties("MOCK", "MOCK", false, false, true, VALID_JWT_SECRET, VALID_PEPPER, Map.of(2, VALID_HMAC)),
                new MockEnvironment(),
                List.of("classpath:db/migration/common")
        );
        assertThatThrownBy(missingActiveKey::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("active key version 1")
                .hasMessageNotContaining(VALID_HMAC);
    }

    @Test
    void prodProfileRejectsDevFlywayLocation() {
        MockEnvironment prodEnv = new MockEnvironment();
        prodEnv.setActiveProfiles("prod");

        FailFastModeValidator badProd = new FailFastModeValidator(
                baseProperties("MOCK", "MOCK", false, false, true, VALID_JWT_SECRET, VALID_PEPPER, Map.of(1, VALID_HMAC)),
                prodEnv,
                List.of("classpath:db/migration/common", "classpath:db/migration/dev")
        );
        assertThatThrownBy(badProd::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Production profile");

        FailFastModeValidator goodProd = new FailFastModeValidator(
                baseProperties("MOCK", "MOCK", false, false, true, VALID_JWT_SECRET, VALID_PEPPER, Map.of(1, VALID_HMAC)),
                prodEnv,
                List.of("classpath:db/migration/common")
        );
        assertThatCode(goodProd::validate).doesNotThrowAnyException();
    }

    @Test
    void stripeTestModePassesAndRejectsLiveOrMissingKeys() {
        AppProperties validStripe = new AppProperties(
                new AppProperties.Booking(10, 10, 2, new BigDecimal("0.10"), new BigDecimal("150.00"), 7),
                new AppProperties.Payment("STRIPE", new AppProperties.Stripe(
                        "sk_test_dummy_for_unit_test",
                        "pk_test_dummy_for_unit_test",
                        "whsec_dummy_for_unit_test"
                )),
                new AppProperties.Whatsapp("MOCK", false, false, "", "", "", "", "", false, "tpl", 5000, 20000, 120),
                new AppProperties.Security(VALID_JWT_SECRET, VALID_PEPPER, Map.of(1, VALID_HMAC),
                        1, List.of("http://localhost:5173"), List.of("https://localhost"), true, 15, 7, 60, 10, 5)
        );
        assertThatCode(() -> new FailFastModeValidator(
                validStripe, new MockEnvironment(), List.of("classpath:db/migration/common")
        ).validate()).doesNotThrowAnyException();

        AppProperties missingSecrets = new AppProperties(
                new AppProperties.Booking(10, 10, 2, new BigDecimal("0.10"), new BigDecimal("150.00"), 7),
                new AppProperties.Payment("STRIPE", new AppProperties.Stripe("sk_test_only", "", "")),
                new AppProperties.Whatsapp("MOCK", false, false, "", "", "", "", "", false, "tpl", 5000, 20000, 120),
                new AppProperties.Security(VALID_JWT_SECRET, VALID_PEPPER, Map.of(1, VALID_HMAC),
                        1, List.of("http://localhost:5173"), List.of("https://localhost"), true, 15, 7, 60, 10, 5)
        );
        assertThatThrownBy(() -> new FailFastModeValidator(
                missingSecrets, new MockEnvironment(), List.of("classpath:db/migration/common")
        ).validate())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("PAYMENT_MODE=STRIPE");

        AppProperties liveSecretKey = new AppProperties(
                new AppProperties.Booking(10, 10, 2, new BigDecimal("0.10"), new BigDecimal("150.00"), 7),
                new AppProperties.Payment("STRIPE", new AppProperties.Stripe(
                        "sk_live_must_be_rejected",
                        "pk_test_dummy",
                        "whsec_dummy"
                )),
                new AppProperties.Whatsapp("MOCK", false, false, "", "", "", "", "", false, "tpl", 5000, 20000, 120),
                new AppProperties.Security(VALID_JWT_SECRET, VALID_PEPPER, Map.of(1, VALID_HMAC),
                        1, List.of("http://localhost:5173"), List.of("https://localhost"), true, 15, 7, 60, 10, 5)
        );
        assertThatThrownBy(() -> new FailFastModeValidator(
                liveSecretKey, new MockEnvironment(), List.of("classpath:db/migration/common")
        ).validate())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("sk_live_")
                .hasMessageNotContaining("sk_live_must_be_rejected");

        AppProperties livePublishableKeyEvenInMock = new AppProperties(
                new AppProperties.Booking(10, 10, 2, new BigDecimal("0.10"), new BigDecimal("150.00"), 7),
                new AppProperties.Payment("MOCK", new AppProperties.Stripe(
                        "",
                        "pk_live_must_be_rejected",
                        ""
                )),
                new AppProperties.Whatsapp("MOCK", false, false, "", "", "", "", "", false, "tpl", 5000, 20000, 120),
                new AppProperties.Security(VALID_JWT_SECRET, VALID_PEPPER, Map.of(1, VALID_HMAC),
                        1, List.of("http://localhost:5173"), List.of("https://localhost"), true, 15, 7, 60, 10, 5)
        );
        assertThatThrownBy(() -> new FailFastModeValidator(
                livePublishableKeyEvenInMock, new MockEnvironment(), List.of("classpath:db/migration/common")
        ).validate())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("pk_live_")
                .hasMessageNotContaining("pk_live_must_be_rejected");
    }

    private static AppProperties baseProperties(
            String paymentMode,
            String whatsappMode,
            boolean waTestEnabled,
            boolean waLiveEnabled,
            boolean includeWaCreds,
            String jwtSecret,
            String pepper,
            Map<Integer, String> hmacKeys
    ) {
        return new AppProperties(
                new AppProperties.Booking(10, 10, 2, new BigDecimal("0.10"), new BigDecimal("150.00"), 7),
                new AppProperties.Payment(paymentMode),
                new AppProperties.Whatsapp(
                        whatsappMode,
                        waTestEnabled,
                        waLiveEnabled,
                        includeWaCreds ? "v21.0" : "",
                        includeWaCreds ? "1234567890" : "",
                        includeWaCreds ? "secret-wa-token-never-logged" : "",
                        includeWaCreds ? "secret-verify-token-never-logged" : "",
                        includeWaCreds ? "secret-app-secret-never-logged" : "",
                        false,
                        "cinepulse_booking_confirmed_v1",
                        5000,
                        20000,
                        120
                ),
                new AppProperties.Security(
                        jwtSecret,
                        pepper,
                        hmacKeys,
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
    }
}
