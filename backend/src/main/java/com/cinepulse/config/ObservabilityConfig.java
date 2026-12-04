package com.cinepulse.config;

import org.springframework.boot.actuate.info.Info;
import org.springframework.boot.actuate.info.InfoContributor;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

/**
 * Actuator health and info contributors reporting non-sensitive runtime modes only.
 */
@Configuration
public class ObservabilityConfig {

    @Bean
    public HealthIndicator whatsappHealthIndicator(AppProperties properties) {
        return () -> {
            AppProperties.Whatsapp wa = properties.whatsapp();
            return Health.up()
                    .withDetail("mode", wa.mode())
                    .withDetail("testEnabled", wa.testEnabled())
                    .withDetail("liveEnabled", wa.liveEnabled())
                    .build();
        };
    }

    @Bean
    public InfoContributor cinepulseInfoContributor(AppProperties properties) {
        return (Info.Builder builder) -> builder.withDetail("cinepulse", Map.of(
                "paymentMode", properties.payment().mode(),
                "whatsappMode", properties.whatsapp().mode(),
                "whatsappTestEnabled", properties.whatsapp().testEnabled(),
                "whatsappLiveEnabled", properties.whatsapp().liveEnabled()
        ));
    }
}
