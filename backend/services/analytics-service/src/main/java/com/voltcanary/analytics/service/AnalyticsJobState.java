package com.voltcanary.analytics.service;

import com.voltcanary.analytics.domain.AnalyticsJob;
import com.voltcanary.analytics.domain.AnalyticsJobStatus;
import com.voltcanary.analytics.repository.AnalyticsJobRepository;
import com.voltcanary.analytics.repository.ManagedRows;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Job state commits independently of a failed recalculation transaction. */
@Service
@RequiredArgsConstructor
public class AnalyticsJobState {

    private final AnalyticsJobRepository repository;
    private final DeviceHistoryDeletion deletions;
    private final ManagedRows rows;
    private final Clock clock;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AnalyticsJob start(UUID id, String owner) {
        AnalyticsJob job = repository.findById(id).orElse(null);
        if (job == null || !deletions.writable(job.getDeviceId())) {
            return null;
        }
        job = repository.lockById(id).orElse(null);
        if (job == null) {
            return null;
        }
        rows.reload(job);
        if (
            owner == null
                ? job.getStatus() != AnalyticsJobStatus.PENDING
                : job.getStatus() != AnalyticsJobStatus.RUNNING ||
                      !owner.equals(job.getLockedBy()) ||
                      job.getLockedAt() == null ||
                      job.getLockedAt().isBefore(clock.instant().minus(AnalyticsJobLease.TTL))
        ) {
            return null;
        }
        if (owner == null) {
            job.setLockedBy("sync:" + UUID.randomUUID());
            job.setLockedAt(clock.instant());
        }
        job.setStatus(AnalyticsJobStatus.RUNNING);
        job.setStartedAt(clock.instant());
        repository.saveAndFlush(job);
        // Use the database timestamp precision for subsequent exact-claim comparisons.
        rows.reload(job);
        rows.detach(job);
        return job;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void finish(
        AnalyticsJob expected,
        AnalyticsRecalculationService.RecalculationResult result,
        String error
    ) {
        if (!deletions.writable(expected.getDeviceId())) {
            return;
        }
        AnalyticsJob job = repository.lockById(expected.getId()).orElse(null);
        if (job != null) {
            rows.reload(job);
        }
        if (
            job == null ||
            job.getStatus() != AnalyticsJobStatus.RUNNING ||
            !Objects.equals(job.getLockedBy(), expected.getLockedBy()) ||
            !Objects.equals(job.getLockedAt(), expected.getLockedAt()) ||
            job.getLockedAt() == null ||
            job.getLockedAt().isBefore(clock.instant().minus(AnalyticsJobLease.TTL))
        ) {
            return;
        }
        job.setStatus(
            error != null
                ? AnalyticsJobStatus.FAILED
                : result.skipped()
                  ? AnalyticsJobStatus.SKIPPED
                  : AnalyticsJobStatus.COMPLETED
        );
        job.setActiveKey(null);
        job.setCompletedAt(clock.instant());
        job.setLockedAt(null);
        job.setLockedBy(null);
        job.setErrorMessage(error);
        if (result != null) {
            job.setWindowStart(result.windowStart());
            job.setWindowEnd(result.windowEnd());
            job.setInputHash(result.inputHash());
            job.setSkipReason(result.skipReason());
        }
        repository.save(job);
    }
}
