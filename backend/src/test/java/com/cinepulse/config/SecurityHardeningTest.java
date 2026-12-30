package com.cinepulse.config;

import com.cinepulse.admin.AdminAuditController;
import com.cinepulse.admin.AdminDashboardController;
import com.cinepulse.admin.AdminReportController;
import com.cinepulse.common.ForbiddenException;
import com.cinepulse.food.AdminFoodController;
import com.cinepulse.notification.AdminNotificationController;
import com.cinepulse.notification.BookingConfirmationNotifier;
import com.cinepulse.notification.TelegramLinkController;
import com.cinepulse.payment.AdminPaymentController;
import com.cinepulse.review.AdminReviewController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class SecurityHardeningTest {

    @Configuration
    @EnableMethodSecurity
    static class MethodSecurityConfig {
        @Bean
        SampleAdminResource sampleAdminResource() {
            return new SampleAdminResource();
        }
    }

    @PreAuthorize("hasRole('ADMIN')")
    static class SampleAdminResource {
        public String read() {
            return "ok";
        }
    }

    @Test
    void allSevenPreviouslyUnannotatedAdminControllersCarryPreAuthorizeAdmin() {
        List<Class<?>> controllers = List.of(
                AdminAuditController.class,
                AdminDashboardController.class,
                AdminReportController.class,
                AdminFoodController.class,
                AdminNotificationController.class,
                AdminPaymentController.class,
                AdminReviewController.class
        );
        for (Class<?> cls : controllers) {
            PreAuthorize annotation = cls.getAnnotation(PreAuthorize.class);
            assertThat(annotation)
                    .as("%s must carry @PreAuthorize(\"hasRole('ADMIN')\")", cls.getSimpleName())
                    .isNotNull();
            assertThat(annotation.value()).isEqualTo("hasRole('ADMIN')");
        }
    }

    @Test
    void methodSecurityAllowsAdminRoleAndRejectsUserRole() {
        try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext(MethodSecurityConfig.class)) {
            SampleAdminResource resource = ctx.getBean(SampleAdminResource.class);

            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken("admin", null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))
            );
            assertThat(resource.read()).isEqualTo("ok");

            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken("customer", null, List.of(new SimpleGrantedAuthority("ROLE_USER")))
            );
            assertThatThrownBy(resource::read).isInstanceOf(AccessDeniedException.class);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void telegramWebhookFailsClosedWhenSecretBlankOrInvalid() {
        ObjectProvider<StringRedisTemplate> redis = mock(ObjectProvider.class);
        BookingConfirmationNotifier notifier = mock(BookingConfirmationNotifier.class);
        JsonMapper mapper = JsonMapper.builder().build();

        TelegramLinkController unconfigured = new TelegramLinkController(redis, notifier, mapper, true, "cinepluse_bot", "");
        assertThatThrownBy(() -> unconfigured.handleTelegramWebhook("anything", new MockHttpServletRequest()))
                .isInstanceOf(ForbiddenException.class);

        TelegramLinkController configured = new TelegramLinkController(redis, notifier, mapper, true, "cinepluse_bot", "topsecret123456");
        assertThatThrownBy(() -> configured.handleTelegramWebhook("wrong", new MockHttpServletRequest()))
                .isInstanceOf(ForbiddenException.class);
        assertThat(configured.handleTelegramWebhook("topsecret123456", new MockHttpServletRequest()))
                .satisfies(resp -> assertThat(resp.getBody()).isEqualTo(Map.of("ok", true)));
    }

    @Test
    void failFastValidatorChecksEnabledOptionalChannels() {
        AppProperties props = new AppProperties(
                new AppProperties.Booking(10, 10, 2, new BigDecimal("0.10"), new BigDecimal("150.00"), 7),
                new AppProperties.Payment("MOCK"),
                new AppProperties.Whatsapp("MOCK", false, false, "", "", "", "", "", false, "tpl", 5000, 20000, 120),
                new AppProperties.Security(
                        "a".repeat(32),
                        "b".repeat(32),
                        Map.of(1, "c".repeat(32)),
                        1,
                        List.of("https://example.com"),
                        List.of("https://localhost"),
                        true,
                        15,
                        7,
                        60,
                        10,
                        5
                )
        );

        MockEnvironment tgMissing = new MockEnvironment()
                .withProperty("cinepulse.telegram.enabled", "true")
                .withProperty("cinepulse.telegram.bot-token", "123:abc");
        assertThatThrownBy(() -> new FailFastModeValidator(props, tgMissing, List.of("classpath:db/migration/common")).validate())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("TELEGRAM_WEBHOOK_SECRET");

        MockEnvironment gsBadUrl = new MockEnvironment()
                .withProperty("cinepulse.email.gmail-script-enabled", "true")
                .withProperty("cinepulse.email.gmail-script-url", "http://insecure.example")
                .withProperty("cinepulse.email.gmail-script-secret", "s".repeat(24));
        assertThatThrownBy(() -> new FailFastModeValidator(props, gsBadUrl, List.of("classpath:db/migration/common")).validate())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("GMAIL_SCRIPT_URL");

        MockEnvironment smtpMissing = new MockEnvironment()
                .withProperty("cinepulse.email.smtp-enabled", "true")
                .withProperty("cinepulse.email.smtp-username", "user@example.com");
        assertThatThrownBy(() -> new FailFastModeValidator(props, smtpMissing, List.of("classpath:db/migration/common")).validate())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SMTP_USERNAME and SMTP_PASSWORD");
    }
}
