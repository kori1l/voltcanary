package com.voltcanary.device.service;

import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.device.audit.AuditedAction;
import com.voltcanary.device.domain.Device;
import com.voltcanary.device.domain.InvalidRequestException;
import com.voltcanary.device.domain.MaintenanceOperation;
import com.voltcanary.device.domain.MaintenancePolicy;
import com.voltcanary.device.domain.MaintenanceWindow;
import com.voltcanary.device.dto.CancelMaintenanceWindowRequest;
import com.voltcanary.device.dto.MaintenanceWindowRequest;
import com.voltcanary.device.dto.MaintenanceWindowResponse;
import com.voltcanary.device.exception.NotFoundException;
import com.voltcanary.device.i18n.DeviceMessages;
import com.voltcanary.device.repository.MaintenanceOperationRepository;
import com.voltcanary.device.repository.MaintenanceWindowRepository;
import com.voltcanary.device.security.AuthenticatedUser;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Plans, changes and ends the maintenance window of one device. */
@Service
@RequiredArgsConstructor
public class MaintenanceWindowService {

    private final OwnedDevices owned;
    private final MaintenanceWindowOperationSync operationSync;
    private final MaintenanceOperationRepository operationRepository;
    private final MaintenanceWindowRepository repository;
    private final MaintenanceChanges changes;
    private final Clock clock;

    @Transactional
    public MaintenanceWindowResponse create(
        AuthenticatedUser user,
        UUID deviceId,
        MaintenanceWindowRequest request
    ) {
        return createForDevice(user, owned.find(user, deviceId), request);
    }

    MaintenanceWindowResponse createForDevice(
        AuthenticatedUser user,
        Device device,
        MaintenanceWindowRequest request
    ) {
        if (device.getStatus() == DeviceStatus.DECOMMISSIONED) {
            throw new InvalidRequestException(
                DeviceMessages.DECOMMISSIONED_DEVICE_CANNOT_BE_MAINTAINED
            );
        }
        MaintenanceValues.validateRange(request.startAt(), request.endAt());
        Instant now = clock.instant();
        MaintenanceOperation operation = new MaintenanceOperation();
        operation.setId(UUID.randomUUID());
        operation.setAccountId(device.getAccountId());
        operation.setTitle(
            MaintenanceValues.normalizeRequired(
                request.title(),
                MaintenancePolicy.MAX_TITLE_CHARACTERS,
                "title"
            )
        );
        operation.setDescription(
            MaintenanceValues.normalizeOptional(
                request.description(),
                MaintenancePolicy.MAX_DESCRIPTION_CHARACTERS,
                "description"
            )
        );
        operation.setStartAt(request.startAt());
        operation.setEndAt(request.endAt());
        operation.setSuppressAlerts(MaintenanceValues.defaultTrue(request.suppressAlerts()));
        operation.setExcludeFromAnalytics(
            MaintenanceValues.defaultTrue(request.excludeFromAnalytics())
        );
        operation.setExcludeFromMl(MaintenanceValues.defaultTrue(request.excludeFromMl()));
        operation.setCreatedBy(user.id());
        operation.setUpdatedBy(user.id());
        operation.setCreatedAt(now);
        operation.setUpdatedAt(now);
        operation.setVersion(MaintenancePolicy.INITIAL_REVISION);
        MaintenanceOperation savedOperation = operationRepository.save(operation);

        MaintenanceWindow window = new MaintenanceWindow();
        window.setId(UUID.randomUUID());
        window.setAccountId(device.getAccountId());
        window.setDeviceId(device.getId());
        window.setOperationId(savedOperation.getId());
        applyRequest(window, request);
        window.setCreatedBy(user.id());
        window.setUpdatedBy(user.id());
        window.setCreatedAt(now);
        window.setUpdatedAt(now);
        window.setVersion(MaintenancePolicy.INITIAL_REVISION);
        MaintenanceWindow saved = repository.save(window);
        changes.operation(user, AuditedAction.MAINTENANCE_OPERATION_CREATED, savedOperation);
        changes.created(user, saved);
        return respond(saved);
    }

    @Transactional
    public MaintenanceWindowResponse update(
        AuthenticatedUser user,
        UUID deviceId,
        UUID windowId,
        MaintenanceWindowRequest request
    ) {
        return updateForDevice(user, owned.find(user, deviceId), windowId, request);
    }

    MaintenanceWindowResponse updateForDevice(
        AuthenticatedUser user,
        Device device,
        UUID windowId,
        MaintenanceWindowRequest request
    ) {
        MaintenanceWindow window = loadOwned(device, windowId);
        if (window.getCancelledAt() != null) {
            throw new InvalidRequestException(DeviceMessages.CANCELLED_WINDOW_CANNOT_BE_UPDATED);
        }
        if (MaintenanceValues.isFinished(window, clock.instant())) {
            throw new InvalidRequestException(DeviceMessages.FINISHED_WINDOW_CANNOT_BE_UPDATED);
        }
        MaintenanceValues.validateRange(request.startAt(), request.endAt());
        applyRequest(window, request);
        touch(window, user.id());
        MaintenanceWindow saved = repository.save(window);
        operationSync.synchronize(saved, user.id(), null);
        changes.updated(user, saved);
        return respond(saved);
    }

    @Transactional
    public MaintenanceWindowResponse cancel(
        AuthenticatedUser user,
        UUID deviceId,
        UUID windowId,
        CancelMaintenanceWindowRequest request
    ) {
        return cancelForDevice(user, owned.find(user, deviceId), windowId, request);
    }

    MaintenanceWindowResponse cancelForDevice(
        AuthenticatedUser user,
        Device device,
        UUID windowId,
        CancelMaintenanceWindowRequest request
    ) {
        MaintenanceWindow window = loadOwned(device, windowId);
        if (window.getCancelledAt() == null) {
            window.setCancelledAt(clock.instant());
            window.setCancellationReason(
                MaintenanceValues.normalizeOptional(
                    request == null ? null : request.reason(),
                    MaintenancePolicy.MAX_CANCELLATION_REASON_CHARACTERS,
                    "reason"
                )
            );
            touch(window, user.id());
            repository.save(window);
            operationSync.synchronize(window, user.id(), window.getCancellationReason());
            changes.cancelled(user, window);
        }
        return respond(window);
    }

    @Transactional
    public MaintenanceWindowResponse finishNow(
        AuthenticatedUser user,
        UUID deviceId,
        UUID windowId
    ) {
        return finishForDevice(user, owned.find(user, deviceId), windowId);
    }

    MaintenanceWindowResponse finishForDevice(
        AuthenticatedUser user,
        Device device,
        UUID windowId
    ) {
        MaintenanceWindow window = loadOwned(device, windowId);
        Instant now = clock.instant();
        if (window.getCancelledAt() != null) {
            throw new InvalidRequestException(DeviceMessages.CANCELLED_WINDOW_CANNOT_BE_FINISHED);
        }
        if (now.isBefore(window.getStartAt())) {
            throw new InvalidRequestException(DeviceMessages.WINDOW_CANNOT_FINISH_BEFORE_START);
        }
        if (now.isBefore(window.getEndAt())) {
            window.setEndAt(now);
            touch(window, user.id());
            repository.save(window);
            operationSync.synchronize(window, user.id(), null);
            changes.finished(user, window);
        }
        return respond(window);
    }

    private MaintenanceWindow loadOwned(Device device, UUID windowId) {
        return repository
            .findByIdAndDeviceIdAndAccountId(windowId, device.getId(), device.getAccountId())
            .orElseThrow(() -> new NotFoundException(DeviceMessages.MAINTENANCE_WINDOW_NOT_FOUND));
    }

    private MaintenanceWindowResponse respond(MaintenanceWindow window) {
        return MaintenanceWindowViews.toResponse(window, clock.instant());
    }

    private void applyRequest(MaintenanceWindow window, MaintenanceWindowRequest request) {
        window.setTitle(
            MaintenanceValues.normalizeRequired(
                request.title(),
                MaintenancePolicy.MAX_TITLE_CHARACTERS,
                "title"
            )
        );
        window.setDescription(
            MaintenanceValues.normalizeOptional(
                request.description(),
                MaintenancePolicy.MAX_DESCRIPTION_CHARACTERS,
                "description"
            )
        );
        window.setStartAt(request.startAt());
        window.setEndAt(request.endAt());
        window.setSuppressAlerts(MaintenanceValues.defaultTrue(request.suppressAlerts()));
        window.setExcludeFromAnalytics(
            MaintenanceValues.defaultTrue(request.excludeFromAnalytics())
        );
        window.setExcludeFromMl(MaintenanceValues.defaultTrue(request.excludeFromMl()));
    }

    private void touch(MaintenanceWindow window, UUID userId) {
        window.setUpdatedBy(userId);
        window.setUpdatedAt(clock.instant());
        window.setVersion(window.getVersion() + 1);
    }
}
