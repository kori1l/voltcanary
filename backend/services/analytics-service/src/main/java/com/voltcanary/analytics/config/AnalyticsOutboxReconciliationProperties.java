package com.voltcanary.analytics.config;

import java.time.Duration;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "app.analytics.outbox.reconciliation")
@Getter
@Setter
public class AnalyticsOutboxReconciliationProperties {

    private static final Duration DEFAULT_INTERVAL = Duration.ofMinutes(1);
    private static final Duration DEFAULT_LOCK_LEASE = Duration.ofSeconds(30);
    private static final Duration DEFAULT_FAILED_AFTER = Duration.ofMinutes(5);
    private static final Duration DEFAULT_PROCESSING_TIMEOUT = Duration.ofMinutes(5);
    private static final Duration DEFAULT_RETRY_DELAY = Duration.ofSeconds(30);
    private static final int DEFAULT_BATCH_SIZE = 100;

    private boolean enabled = true;
    private Duration interval = DEFAULT_INTERVAL;
    private Duration lockLease = DEFAULT_LOCK_LEASE;
    private Duration failedAfter = DEFAULT_FAILED_AFTER;
    private Duration processingTimeout = DEFAULT_PROCESSING_TIMEOUT;
    private Duration retryDelay = DEFAULT_RETRY_DELAY;
    private int batchSize = DEFAULT_BATCH_SIZE;
}
