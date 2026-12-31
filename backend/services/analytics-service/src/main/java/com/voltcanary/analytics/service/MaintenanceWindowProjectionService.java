package com.voltcanary.analytics.service;

import com.voltcanary.analytics.domain.MaintenanceWindowReadModel;
import com.voltcanary.analytics.dto.MaintenanceWindowSnapshot;
import com.voltcanary.analytics.repository.MaintenanceWindowReadModelRepository;
import com.voltcanary.common.events.device.MaintenanceWindowChangedEvent;
import com.voltcanary.common.web.ProcessedEventService;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MaintenanceWindowProjectionService {

    private final DeviceHistoryDeletion deletions;

    private static final String SOURCE_TOPIC = "maintenance-window.changed.v1";

    private final ProcessedEventService processedEventService;
    private final MaintenanceWindowReadModelRepository repository;
    private final MeterRegistry meterRegistry;
    private final Clock clock;

    public MaintenanceWindowProjectionService(
        ProcessedEventService processedEventService,
        MaintenanceWindowReadModelRepository repository,
        MeterRegistry meterRegistry,
        DeviceHistoryDeletion deletions,
        Clock clock
    ) {
        this.clock = clock;
        this.deletions = deletions;
        this.processedEventService = processedEventService;
        this.repository = repository;
        this.meterRegistry = meterRegistry;
    }

    @Transactional
    public boolean project(MaintenanceWindowChangedEvent event) {
        if (!deletions.writable(event.deviceId())) {
            return false;
        }
        if (!processedEventService.markIfNew(SOURCE_TOPIC, event.eventId())) {
            return false;
        }
        MaintenanceWindowReadModel entity = repository
            .findById(event.maintenanceWindowId())
            .orElseGet(MaintenanceWindowReadModel::new);
        if (entity.getMaintenanceWindowId() != null && entity.getVersion() >= event.version()) {
            meterRegistry
                .counter("analytics.maintenance.events_projected", "status", "stale")
                .increment();
            return true;
        }
        entity.setMaintenanceWindowId(event.maintenanceWindowId());
        entity.setAccountId(event.accountId());
        entity.setDeviceId(event.deviceId());
        entity.setTitle(event.title());
        entity.setStartAt(event.startAt());
        entity.setEndAt(event.endAt());
        entity.setSuppressAlerts(event.suppressAlerts());
        entity.setExcludeFromAnalytics(event.excludeFromAnalytics());
        entity.setExcludeFromMl(event.excludeFromMl());
        entity.setCancelledAt(event.cancelledAt());
        entity.setVersion(event.version());
        entity.setUpdatedAt(event.occurredAt() == null ? clock.instant() : event.occurredAt());
        repository.save(entity);
        meterRegistry
            .counter("analytics.maintenance.events_projected", "status", "applied")
            .increment();
        return true;
    }

    @Transactional
    public boolean upsertSnapshot(MaintenanceWindowSnapshot snapshot) {
        if (!deletions.writable(snapshot.deviceId())) {
            return false;
        }
        MaintenanceWindowReadModel entity = repository
            .findById(snapshot.id())
            .orElseGet(MaintenanceWindowReadModel::new);
        if (entity.getMaintenanceWindowId() != null && entity.getVersion() >= snapshot.version()) {
            meterRegistry
                .counter("analytics.maintenance.reconciliation.projected", "status", "stale")
                .increment();
            return false;
        }
        entity.setMaintenanceWindowId(snapshot.id());
        entity.setAccountId(snapshot.accountId());
        entity.setDeviceId(snapshot.deviceId());
        entity.setTitle(snapshot.title());
        entity.setStartAt(snapshot.startAt());
        entity.setEndAt(snapshot.endAt());
        entity.setSuppressAlerts(snapshot.suppressAlerts());
        entity.setExcludeFromAnalytics(snapshot.excludeFromAnalytics());
        entity.setExcludeFromMl(snapshot.excludeFromMl());
        entity.setCancelledAt(snapshot.cancelledAt());
        entity.setVersion(snapshot.version());
        entity.setUpdatedAt(snapshot.updatedAt() == null ? clock.instant() : snapshot.updatedAt());
        repository.save(entity);
        meterRegistry
            .counter("analytics.maintenance.reconciliation.projected", "status", "applied")
            .increment();
        return true;
    }

    @Transactional(readOnly = true)
    public List<MaintenanceWindowReadModel> activeOverlapping(
        UUID deviceId,
        Instant from,
        Instant to
    ) {
        return repository.findActiveOverlapping(deviceId, from, to);
    }

    @Transactional(readOnly = true)
    public boolean excludesAnalyticsAt(UUID deviceId, Instant timestamp) {
        return repository
            .findActiveOverlapping(deviceId, timestamp, timestamp.plusMillis(1))
            .stream()
            .anyMatch(MaintenanceWindowReadModel::isExcludeFromAnalytics);
    }
}
