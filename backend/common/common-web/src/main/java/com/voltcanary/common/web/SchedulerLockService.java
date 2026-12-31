package com.voltcanary.common.web;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/** Lets one replica run a scheduled job and counts the attempts of each lock. */
public class SchedulerLockService {

    private static final String SERVICE_SUFFIX = "-service";
    private static final String METRIC_SUFFIX = ".scheduler.lock.acquire";

    private final JdbcSchedulerLease leases;

    public SchedulerLockService(
        JdbcTemplate jdbc,
        PlatformTransactionManager transactions,
        MeterRegistry metrics,
        @Value("${spring.application.name}") String applicationName
    ) {
        String metric = applicationName.replace(SERVICE_SUFFIX, "") + METRIC_SUFFIX;
        leases = new JdbcSchedulerLease(jdbc, transactions, (name, acquired) ->
            metrics
                .counter(metric, "lock", name, "outcome", acquired ? "acquired" : "skipped")
                .increment()
        );
    }

    public boolean acquire(String name, Duration duration) {
        return leases.acquire(name, duration);
    }

    public void release(String name) {
        leases.release(name);
    }
}
