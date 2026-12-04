package com.voltcanary.alert.notification.config;

import com.voltcanary.alert.config.AlertEscalationProperties;
import com.voltcanary.alert.config.AlertRetentionProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
@EnableConfigurationProperties({
    AlertNotificationProperties.class,
    AlertEscalationProperties.class,
    AlertRetentionProperties.class,
})
public class NotificationAsyncConfig {

    private static final int CORE_DELIVERY_THREADS = 2;
    private static final int MAX_DELIVERY_THREADS = 8;
    private static final int DELIVERY_QUEUE_CAPACITY = 500;

    @Bean(name = "alertNotificationExecutor")
    ThreadPoolTaskExecutor alertNotificationExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("alert-notification-");
        executor.setCorePoolSize(CORE_DELIVERY_THREADS);
        executor.setMaxPoolSize(MAX_DELIVERY_THREADS);
        executor.setQueueCapacity(DELIVERY_QUEUE_CAPACITY);
        executor.initialize();
        return executor;
    }
}
