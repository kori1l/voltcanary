package com.voltcanary.analytics.service;

import com.voltcanary.analytics.config.MaintenanceReconciliationProperties;
import com.voltcanary.analytics.dto.MaintenanceOutcomeSnapshot;
import com.voltcanary.analytics.dto.MaintenanceWindowSnapshot;
import com.voltcanary.analytics.repository.MaintenanceCheckpointRepository;
import com.voltcanary.analytics.repository.MaintenanceCheckpointRepository.Cursor;
import com.voltcanary.analytics.repository.MaintenanceCheckpointRepository.Feed;
import com.voltcanary.common.web.SchedulerLockService;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(
    prefix = "app.maintenance.reconciliation",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true
)
@RequiredArgsConstructor
@Slf4j
public class MaintenanceWindowReconciliationService {

    private static final String LOCK_NAME = "analytics-maintenance-reconciliation";

    private final MaintenanceReconciliationProperties properties;
    private final SchedulerLockService schedulerLockService;
    private final MaintenanceWindowDeviceClient deviceClient;
    private final MaintenanceWindowProjectionService projectionService;
    private final MaintenanceOutcomeProjectionService outcomeProjectionService;
    private final MaintenanceCheckpointRepository checkpoints;
    private final MeterRegistry meterRegistry;

    @Scheduled(fixedDelayString = "#{@maintenanceReconciliationProperties.interval.toMillis()}")
    public void reconcileScheduled() {
        try {
            if (!schedulerLockService.acquire(LOCK_NAME, properties.getLockLease())) {
                return;
            }
        } catch (DataAccessException exception) {
            meterRegistry
                .counter(
                    "analytics.maintenance.reconciliation.completed",
                    "status",
                    "lock_unavailable"
                )
                .increment();
            log.warn("analyticsMaintenanceReconciliationSkipped reason=lock_unavailable");
            return;
        }
        try {
            ReconciliationResult result = reconcile();
            log.info(
                "analyticsMaintenanceReconciliation windowsFetched={} windowsApplied={} outcomesFetched={} outcomesApplied={}",
                result.fetched(),
                result.applied(),
                result.outcomesFetched(),
                result.outcomesApplied()
            );
        } finally {
            schedulerLockService.release(LOCK_NAME);
        }
    }

    public ReconciliationResult reconcile() {
        Cursor checkpoint = checkpoints.find(Feed.WINDOWS);
        List<MaintenanceWindowSnapshot> changes = deviceClient.changes(
            checkpoint.at(),
            checkpoint.id(),
            properties.getBatchSize()
        );
        int applied = 0;
        for (MaintenanceWindowSnapshot snapshot : changes) {
            if (projectionService.upsertSnapshot(snapshot)) {
                applied++;
            }
        }
        if (!changes.isEmpty()) {
            var last = changes.getLast();
            checkpoints.save(Feed.WINDOWS, new Cursor(last.updatedAt(), last.id()));
        }
        Cursor outcomeCheckpoint = checkpoints.find(Feed.OUTCOMES);
        List<MaintenanceOutcomeSnapshot> outcomeChanges = deviceClient.outcomeChanges(
            outcomeCheckpoint.at(),
            outcomeCheckpoint.id(),
            properties.getBatchSize()
        );
        int outcomesApplied = 0;
        for (MaintenanceOutcomeSnapshot snapshot : outcomeChanges) {
            if (outcomeProjectionService.upsertSnapshot(snapshot)) {
                outcomesApplied++;
            }
        }
        if (!outcomeChanges.isEmpty()) {
            var last = outcomeChanges.getLast();
            checkpoints.save(Feed.OUTCOMES, new Cursor(last.updatedAt(), last.id()));
        }
        meterRegistry
            .counter("analytics.maintenance.reconciliation.completed", "status", "success")
            .increment();
        return new ReconciliationResult(
            changes.size(),
            applied,
            outcomeChanges.size(),
            outcomesApplied
        );
    }

    public record ReconciliationResult(
        int fetched,
        int applied,
        int outcomesFetched,
        int outcomesApplied
    ) {}
}
