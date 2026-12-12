package com.cinepulse.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Enables Spring scheduled background sweepers (disabled under {@code foundation-smoke}
 * or when all scheduled background jobs are explicitly disabled).
 */
@Configuration
@EnableScheduling
@Profile("!foundation-smoke")
@ConditionalOnExpression(
        "${cinepulse.booking.hold-sweep-enabled:true} "
                + "or ${cinepulse.whatsapp.worker-enabled:true} "
                + "or ${cinepulse.whatsapp.lease-recovery-enabled:true}"
)
public class SchedulingConfig {

    @Bean(name = "whatsappOutboxExecutor")
    public TaskExecutor whatsappOutboxExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(200);
        executor.setThreadNamePrefix("wa-outbox-");
        executor.setDaemon(true);
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(5);
        executor.initialize();
        return executor;
    }

    @Bean(name = "pushOutboxExecutor")
    public TaskExecutor pushOutboxExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(200);
        executor.setThreadNamePrefix("fcm-push-");
        executor.setDaemon(true);
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(5);
        executor.initialize();
        return executor;
    }
}
