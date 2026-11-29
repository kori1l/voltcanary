package com.voltcanary.analytics.scheduling;

import com.voltcanary.common.web.JdbcSchedulerLease;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;

@Service
public class SchedulerLockService {

    private final JdbcSchedulerLease leases;

    public SchedulerLockService(
        JdbcTemplate jdbc,
        PlatformTransactionManager transactions,
        MeterRegistry metrics
    ) {
        leases = new JdbcSchedulerLease(jdbc, transactions, (name, acquired) ->
            metrics
                .counter(
                    "analytics.scheduler.lock.acquire",
                    "lock",
                    name,
                    "outcome",
                    acquired ? "acquired" : "skipped"
                )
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
