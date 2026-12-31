package com.voltcanary.device.service;

import com.voltcanary.device.domain.Device;
import com.voltcanary.device.domain.MaintenanceOperation;
import com.voltcanary.device.domain.MaintenancePolicy;
import com.voltcanary.device.domain.MaintenanceWindow;
import com.voltcanary.device.repository.MaintenanceWindowRepository;
import com.voltcanary.device.security.AuthenticatedUser;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Keeps the windows of the devices in step with their maintenance operation. */
@Service
@RequiredArgsConstructor
public class OperationWindows {

    private static final String REMOVED_DEVICE_REASON = "Removed from maintenance operation.";

    private final MaintenanceWindowRepository repository;
    private final MaintenanceChanges changes;
    private final Clock clock;

    List<MaintenanceWindow> of(MaintenanceOperation operation) {
        return repository.findByOperationIdOrderByStartAtAsc(operation.getId());
    }

    void create(
        AuthenticatedUser user,
        MaintenanceOperation operation,
        List<Device> devices,
        Instant now
    ) {
        for (Device device : devices) {
            create(user, operation, device, now);
        }
    }

    private void create(
        AuthenticatedUser user,
        MaintenanceOperation operation,
        Device device,
        Instant now
    ) {
        changes.created(user, repository.save(newWindow(operation, device, user.id(), now)));
    }

    /** Windows of removed devices are cancelled first, then the requested ones are written. */
    void replan(
        AuthenticatedUser user,
        MaintenanceOperation operation,
        List<Device> requested,
        List<MaintenanceWindow> planned,
        Instant now
    ) {
        Set<UUID> requestedIds = requested.stream().map(Device::getId).collect(Collectors.toSet());
        for (MaintenanceWindow window : planned) {
            if (!requestedIds.contains(window.getDeviceId()) && isOpen(window, now)) {
                cancel(user, window, REMOVED_DEVICE_REASON, now);
            }
        }
        Map<UUID, MaintenanceWindow> plannedByDevice = new LinkedHashMap<>();
        planned.forEach(window -> plannedByDevice.put(window.getDeviceId(), window));
        for (Device device : requested) {
            MaintenanceWindow existing = plannedByDevice.get(device.getId());
            if (existing == null) {
                create(user, operation, device, now);
            } else if (isOpen(existing, now)) {
                applyOperation(existing, operation);
                touch(existing, user.id());
                repository.save(existing);
                changes.updated(user, existing);
            }
        }
    }

    void cancel(AuthenticatedUser user, MaintenanceOperation operation, Instant now) {
        for (MaintenanceWindow window : of(operation)) {
            if (isOpen(window, now)) {
                cancel(user, window, operation.getCancellationReason(), now);
            }
        }
    }

    private void cancel(
        AuthenticatedUser user,
        MaintenanceWindow window,
        String reason,
        Instant now
    ) {
        window.setCancelledAt(now);
        window.setCancellationReason(reason);
        touch(window, user.id());
        repository.save(window);
        changes.cancelled(user, window);
    }

    void finish(AuthenticatedUser user, MaintenanceOperation operation, Instant now) {
        for (MaintenanceWindow window : of(operation)) {
            if (
                window.getCancelledAt() == null &&
                !now.isBefore(window.getStartAt()) &&
                now.isBefore(window.getEndAt())
            ) {
                window.setEndAt(now);
                touch(window, user.id());
                repository.save(window);
                changes.finished(user, window);
            }
        }
    }

    private static boolean isOpen(MaintenanceWindow window, Instant now) {
        return window.getCancelledAt() == null && !MaintenanceValues.isFinished(window, now);
    }

    private MaintenanceWindow newWindow(
        MaintenanceOperation operation,
        Device device,
        UUID userId,
        Instant now
    ) {
        MaintenanceWindow window = new MaintenanceWindow();
        window.setId(UUID.randomUUID());
        window.setAccountId(operation.getAccountId());
        window.setDeviceId(device.getId());
        window.setOperationId(operation.getId());
        applyOperation(window, operation);
        window.setCreatedBy(userId);
        window.setUpdatedBy(userId);
        window.setCreatedAt(now);
        window.setUpdatedAt(now);
        window.setVersion(MaintenancePolicy.INITIAL_REVISION);
        return window;
    }

    private void applyOperation(MaintenanceWindow window, MaintenanceOperation operation) {
        window.setTitle(operation.getTitle());
        window.setDescription(operation.getDescription());
        window.setStartAt(operation.getStartAt());
        window.setEndAt(operation.getEndAt());
        window.setSuppressAlerts(operation.isSuppressAlerts());
        window.setExcludeFromAnalytics(operation.isExcludeFromAnalytics());
        window.setExcludeFromMl(operation.isExcludeFromMl());
    }

    private void touch(MaintenanceWindow window, UUID userId) {
        window.setUpdatedBy(userId);
        window.setUpdatedAt(clock.instant());
        window.setVersion(window.getVersion() + 1);
    }
}
