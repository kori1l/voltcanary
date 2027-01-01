package com.voltcanary.device.service;

import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.device.audit.AuditedAction;
import com.voltcanary.device.domain.Account;
import com.voltcanary.device.domain.Device;
import com.voltcanary.device.domain.InvalidRequestException;
import com.voltcanary.device.domain.MaintenanceOperation;
import com.voltcanary.device.domain.MaintenancePolicy;
import com.voltcanary.device.dto.CancelMaintenanceWindowRequest;
import com.voltcanary.device.dto.MaintenanceOperationRequest;
import com.voltcanary.device.dto.MaintenanceOperationResponse;
import com.voltcanary.device.exception.NotFoundException;
import com.voltcanary.device.i18n.DeviceMessages;
import com.voltcanary.device.repository.MaintenanceOperationRepository;
import com.voltcanary.device.repository.MaintenanceQueries;
import com.voltcanary.device.security.AuthenticatedUser;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class MaintenanceOperationService {

    private final MaintenanceQueries queries;
    private final MaintenanceOperationViews views;
    private final AccountService accountService;
    private final OwnedDevices owned;
    private final MaintenanceOperationRepository operationRepository;
    private final OperationWindows windows;
    private final MaintenanceChanges changes;
    private final Clock clock;

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public List<MaintenanceOperationResponse> list(
        AuthenticatedUser user,
        MaintenanceOperationQuery query
    ) {
        Account account = accountService.currentAccount(user);
        MaintenanceValues.validateQueryRange(query.from(), query.to());
        var operations = queries.operations(
            MaintenanceOperationFilters.matching(
                account.getId(),
                query.from(),
                query.to(),
                query.status() == null ? null : query.status().selected(),
                query.includeCancelled(),
                MaintenanceValues.normalizeDeviceIds(query.deviceIds()),
                query.locationId(),
                clock.instant()
            ),
            MaintenanceValues.normalizedOffset(query.offset()),
            MaintenanceValues.normalizedLimit(query.limit())
        );
        var children = views.devices(operations);
        return operations
            .stream()
            .map(operation ->
                views.toResponse(operation, children.getOrDefault(operation.getId(), List.of()))
            )
            .toList();
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public MaintenanceOperationResponse get(AuthenticatedUser user, UUID operationId) {
        Account account = accountService.currentAccount(user);
        return views.toResponse(loadOwned(account.getId(), operationId));
    }

    @Transactional
    public MaintenanceOperationResponse create(
        AuthenticatedUser user,
        MaintenanceOperationRequest request
    ) {
        Account account = accountService.currentAccount(user);
        MaintenanceValues.validateRange(request.startAt(), request.endAt());
        List<Device> devices = loadOwnedDevices(user, request.deviceIds());
        Instant now = clock.instant();
        MaintenanceOperation operation = new MaintenanceOperation();
        operation.setId(UUID.randomUUID());
        operation.setAccountId(account.getId());
        applyRequest(operation, request);
        operation.setCreatedBy(user.id());
        operation.setUpdatedBy(user.id());
        operation.setCreatedAt(now);
        operation.setUpdatedAt(now);
        operation.setVersion(MaintenancePolicy.INITIAL_REVISION);
        MaintenanceOperation savedOperation = operationRepository.save(operation);

        windows.create(user, savedOperation, devices, now);
        changes.operation(user, AuditedAction.MAINTENANCE_OPERATION_CREATED, savedOperation);
        return views.toResponse(savedOperation);
    }

    @Transactional
    public MaintenanceOperationResponse update(
        AuthenticatedUser user,
        UUID operationId,
        MaintenanceOperationRequest request
    ) {
        Account account = accountService.currentAccount(user);
        MaintenanceOperation operation = loadOwned(account.getId(), operationId);
        if (operation.getCancelledAt() != null) {
            throw new InvalidRequestException(DeviceMessages.CANCELLED_OPERATION_CANNOT_BE_UPDATED);
        }
        if (MaintenanceValues.isFinished(operation, clock.instant())) {
            throw new InvalidRequestException(DeviceMessages.FINISHED_OPERATION_CANNOT_BE_UPDATED);
        }
        MaintenanceValues.validateRange(request.startAt(), request.endAt());
        List<Device> requestedDevices = loadOwnedDevices(user, request.deviceIds());
        var planned = windows.of(operation);

        applyRequest(operation, request);
        touch(operation, user.id());
        MaintenanceOperation savedOperation = operationRepository.save(operation);
        Instant now = clock.instant();

        windows.replan(user, savedOperation, requestedDevices, planned, now);
        changes.operation(user, AuditedAction.MAINTENANCE_OPERATION_UPDATED, savedOperation);
        return views.toResponse(savedOperation);
    }

    @Transactional
    public MaintenanceOperationResponse cancel(
        AuthenticatedUser user,
        UUID operationId,
        CancelMaintenanceWindowRequest request
    ) {
        Account account = accountService.currentAccount(user);
        MaintenanceOperation operation = loadOwned(account.getId(), operationId);
        if (operation.getCancelledAt() == null) {
            Instant now = clock.instant();
            operation.setCancelledAt(now);
            operation.setCancellationReason(
                MaintenanceValues.normalizeOptional(
                    request == null ? null : request.reason(),
                    MaintenancePolicy.MAX_CANCELLATION_REASON_CHARACTERS,
                    "reason"
                )
            );
            touch(operation, user.id());
            operationRepository.save(operation);
            windows.cancel(user, operation, now);
            changes.operation(user, AuditedAction.MAINTENANCE_OPERATION_CANCELLED, operation);
        }
        return views.toResponse(operation);
    }

    @Transactional
    public MaintenanceOperationResponse finishNow(AuthenticatedUser user, UUID operationId) {
        Account account = accountService.currentAccount(user);
        MaintenanceOperation operation = loadOwned(account.getId(), operationId);
        Instant now = clock.instant();
        if (operation.getCancelledAt() != null) {
            throw new InvalidRequestException(
                DeviceMessages.CANCELLED_OPERATION_CANNOT_BE_FINISHED
            );
        }
        if (now.isBefore(operation.getStartAt())) {
            throw new InvalidRequestException(DeviceMessages.OPERATION_CANNOT_FINISH_BEFORE_START);
        }
        if (now.isBefore(operation.getEndAt())) {
            operation.setEndAt(now);
            touch(operation, user.id());
            operationRepository.save(operation);
        }
        windows.finish(user, operation, now);
        changes.operation(user, AuditedAction.MAINTENANCE_OPERATION_FINISHED_NOW, operation);
        return views.toResponse(operation);
    }

    private List<Device> loadOwnedDevices(AuthenticatedUser user, List<UUID> deviceIds) {
        List<UUID> uniqueIds = MaintenanceValues.normalizeDeviceIds(deviceIds);
        if (uniqueIds.isEmpty()) {
            throw new InvalidRequestException(DeviceMessages.DEVICE_SELECTION_REQUIRED);
        }
        List<Device> devices = new ArrayList<>();
        for (UUID deviceId : uniqueIds) {
            Device device = owned.find(user, deviceId);
            if (device.getStatus() == DeviceStatus.DECOMMISSIONED) {
                throw new InvalidRequestException(
                    DeviceMessages.DECOMMISSIONED_DEVICE_CANNOT_BE_MAINTAINED
                );
            }
            devices.add(device);
        }
        return devices;
    }

    private MaintenanceOperation loadOwned(UUID accountId, UUID operationId) {
        return operationRepository
            .findByIdAndAccountId(operationId, accountId)
            .orElseThrow(() ->
                new NotFoundException(DeviceMessages.MAINTENANCE_OPERATION_NOT_FOUND)
            );
    }

    private void applyRequest(MaintenanceOperation operation, MaintenanceOperationRequest request) {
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
    }

    private void touch(MaintenanceOperation operation, UUID userId) {
        operation.setUpdatedBy(userId);
        operation.setUpdatedAt(clock.instant());
        operation.setVersion(operation.getVersion() + 1);
    }
}
