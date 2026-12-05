package com.cinepulse.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Enables Spring scheduled background sweepers (disabled under {@code foundation-smoke}
 * or when {@code cinepulse.booking.hold-sweep-enabled=false}).
 */
@Configuration
@EnableScheduling
@Profile("!foundation-smoke")
@ConditionalOnProperty(prefix = "cinepulse.booking", name = "hold-sweep-enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {
}
