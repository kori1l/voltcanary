package com.voltcanary.identity.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration(proxyBeanMethods = false)
public class RecoveryMailConfiguration {

    private static final int CORE_DELIVERY_THREADS = 1;
    private static final int MAX_DELIVERY_THREADS = 2;
    private static final int DELIVERY_QUEUE_CAPACITY = 100;
    private static final int SHUTDOWN_WAIT_SECONDS = 10;

    @Bean
    ThreadPoolTaskExecutor recoveryMailExecutor() {
        var executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(CORE_DELIVERY_THREADS);
        executor.setMaxPoolSize(MAX_DELIVERY_THREADS);
        executor.setQueueCapacity(DELIVERY_QUEUE_CAPACITY);
        executor.setThreadNamePrefix("recovery-mail-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(SHUTDOWN_WAIT_SECONDS);
        return executor;
    }
}
