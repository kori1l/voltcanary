package com.voltcanary.alert.service;

import com.voltcanary.alert.config.MaintenanceReconciliationProperties;
import com.voltcanary.alert.dto.MaintenanceWindowSnapshot;
import com.voltcanary.alert.repository.MaintenanceCheckpointRepository;
import com.voltcanary.alert.repository.MaintenanceCheckpointRepository.Cursor;
import com.voltcanary.common.web.SchedulerLockService;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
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

    private static final String LOCK_NAME = "alert-maintenance-reconciliation";
    private static final String CHECKPOINT_NAME = "device-service-maintenance";
    private static final Cursor START = new Cursor(Instant.EPOCH, null);

    private final MaintenanceReconciliationProperties properties;
    private final SchedulerLockService schedulerLockService;
    private final MaintenanceWindowDeviceClient deviceClient;
    private final MaintenanceWindowProjectionService projectionService;
    private final MaintenanceCheckpointRepository checkpoints;
    private final MeterRegistry meterRegistry;
    private final Clock clock;

    @Scheduled(fixedDelayString = "#{@maintenanceReconciliationProperties.interval.toMillis()}")
    public void reconcileScheduled() {
        try {
            if (!schedulerLockService.acquire(LOCK_NAME, properties.getLockLease())) {
                return;
            }
        } catch (DataAccessException exception) {
            meterRegistry
                .counter("alert.maintenance.reconciliation.completed", "status", "lock_unavailable")
                .increment();
            log.warn("alertMaintenanceReconciliationSkipped reason=lock_unavailable");
            return;
        }
        try {
            ReconciliationResult result = reconcile();
            log.info(
                "alertMaintenanceReconciliation fetched={} applied={}",
                result.fetched(),
                result.applied()
            );
        } finally {
            schedulerLockService.release(LOCK_NAME);
        }
    }

    public ReconciliationResult reconcile() {
        Cursor checkpoint = checkpoints.find(CHECKPOINT_NAME).orElse(START);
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
            checkpoints.save(
                CHECKPOINT_NAME,
                new Cursor(last.updatedAt(), last.id()),
                clock.instant()
            );
        }
        meterRegistry
            .counter("alert.maintenance.reconciliation.completed", "status", "success")
            .increment();
        return new ReconciliationResult(changes.size(), applied);
    }

    public record ReconciliationResult(int fetched, int applied) {}
}
