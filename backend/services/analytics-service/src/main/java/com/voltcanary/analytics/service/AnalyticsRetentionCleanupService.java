package com.voltcanary.analytics.service;

import com.voltcanary.analytics.config.AnalyticsRetentionProperties;
import com.voltcanary.analytics.repository.AnalyticsRetentionRepository;
import com.voltcanary.analytics.repository.RetainedHistory;
import com.voltcanary.common.web.SchedulerLockService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AnalyticsRetentionCleanupService {

    private static final String LOCK_NAME = "analytics.retention-cleanup";
    private static final Duration LOCK_LEASE = Duration.ofMinutes(30);

    private final AnalyticsRetentionRepository records;
    private final AnalyticsRetentionProperties properties;
    private final SchedulerLockService schedulerLockService;
    private final Clock clock;

    @Scheduled(cron = "${app.analytics.retention.cleanup-cron:0 20 3 * * *}")
    public void cleanup() {
        if (!properties.isEnabled()) {
            return;
        }
        if (!schedulerLockService.acquire(LOCK_NAME, LOCK_LEASE)) {
            return;
        }
        try {
            cleanupRecords();
        } finally {
            schedulerLockService.release(LOCK_NAME);
        }
    }

    private void cleanupRecords() {
        Instant now = clock.instant();
        delete(RetainedHistory.BASELINES, now, properties.getBaselines());
        delete(RetainedHistory.FEATURE_SETS, now, properties.getFeatureSets());
        delete(RetainedHistory.PREDICTIONS, now, properties.getPredictions());
        delete(RetainedHistory.ANOMALIES, now, properties.getAnomalies());
        delete(RetainedHistory.RISK_SCORES, now, properties.getRiskScores());
        delete(RetainedHistory.RECOMMENDATIONS, now, properties.getRecommendations());
        delete(RetainedHistory.JOBS, now, properties.getJobs());
        records.deleteFinishedEventsBefore(now.minus(properties.getOutbox()));
    }

    private void delete(RetainedHistory history, Instant now, Duration retention) {
        records.deleteBefore(history, now.minus(retention));
    }
}
