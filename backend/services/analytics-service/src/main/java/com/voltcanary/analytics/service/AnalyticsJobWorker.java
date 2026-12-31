package com.voltcanary.analytics.service;

import com.voltcanary.analytics.config.AnalyticsJobProperties;
import com.voltcanary.analytics.repository.AnalyticsJobClaimRepository;
import java.lang.management.ManagementFactory;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@RequiredArgsConstructor
@Slf4j
public class AnalyticsJobWorker {

    private record Claim(UUID id, String owner) {}

    private static final int BATCH_SIZE = 10;

    private final AnalyticsJobClaimRepository jobs;
    private final TransactionTemplate transactionTemplate;
    private final AnalyticsJobRunner jobRunner;
    private final AnalyticsJobProperties properties;
    private final Clock clock;
    private final String workerId =
        ManagementFactory.getRuntimeMXBean().getName() + ":" + UUID.randomUUID();

    @Scheduled(fixedDelayString = "${app.analytics.jobs.worker-delay:5s}")
    public void runClaimedJobs() {
        if (!properties.isWorkerEnabled()) {
            return;
        }
        for (int processed = 0; processed < BATCH_SIZE; processed++) {
            var claimed = claimJob();
            if (claimed.isEmpty()) {
                break;
            }
            Claim claim = claimed.get();
            try {
                jobRunner.run(claim.id(), claim.owner());
            } catch (RuntimeException exception) {
                // The lease of this job ends later and another run takes it; the rest continues.
                log.warn(
                    "analyticsClaimedJobRunFailed jobId={} reasonCode={}",
                    claim.id(),
                    exception.getClass().getSimpleName()
                );
            }
        }
    }

    private Optional<Claim> claimJob() {
        return transactionTemplate.execute(status -> {
            Instant now = clock.instant();
            var id = jobs.lockNext(properties.isAsync(), now.minus(AnalyticsJobLease.TTL));
            if (id.isEmpty()) {
                return Optional.empty();
            }
            var claim = new Claim(id.get(), workerId + ":" + UUID.randomUUID());
            jobs.markRunning(claim.id(), claim.owner(), now);
            return Optional.of(claim);
        });
    }
}
