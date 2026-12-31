package com.voltcanary.device.service;

import com.voltcanary.common.events.device.MaintenanceStatus;
import com.voltcanary.device.domain.Device;
import com.voltcanary.device.domain.MaintenanceStatusFilter;
import com.voltcanary.device.domain.MaintenanceWindow;
import com.voltcanary.device.dto.MaintenanceWindowResponse;
import com.voltcanary.device.exception.NotFoundException;
import com.voltcanary.device.i18n.DeviceMessages;
import com.voltcanary.device.repository.MaintenanceQueries;
import com.voltcanary.device.repository.MaintenanceWindowRepository;
import com.voltcanary.device.security.AuthenticatedUser;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Reads maintenance windows for owners and for other services. */
@Service
@RequiredArgsConstructor
public class MaintenanceWindowReads {

    private final MaintenanceQueries queries;
    private final OwnedDevices owned;
    private final MaintenanceWindowRepository repository;
    private final Clock clock;

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public List<MaintenanceWindowResponse> list(
        AuthenticatedUser user,
        UUID deviceId,
        Instant from,
        Instant to,
        MaintenanceStatusFilter status,
        Integer limit,
        Integer offset
    ) {
        Device device = owned.find(user, deviceId);
        MaintenanceValues.validateQueryRange(from, to);
        MaintenanceStatus normalizedStatus = status == null ? null : status.selected();
        return queries
            .windows(
                MaintenanceWindowFilters.matching(
                    device.getAccountId(),
                    device.getId(),
                    from,
                    to,
                    true
                ),
                normalizedStatus,
                MaintenanceValues.normalizedOffset(offset),
                MaintenanceValues.normalizedLimit(limit)
            )
            .stream()
            .map(this::respond)
            .toList();
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public MaintenanceWindowResponse get(AuthenticatedUser user, UUID deviceId, UUID windowId) {
        Device device = owned.find(user, deviceId);
        return respond(loadOwned(device, windowId));
    }

    @Transactional(readOnly = true)
    public List<MaintenanceWindowResponse> listInternal(
        UUID deviceId,
        Instant from,
        Instant to,
        boolean includeCancelled
    ) {
        MaintenanceValues.validateQueryRange(from, to);
        return repository
            .findAll(
                MaintenanceWindowFilters.matching(null, deviceId, from, to, includeCancelled),
                Sort.by(Sort.Direction.ASC, "startAt")
            )
            .stream()
            .map(this::respond)
            .toList();
    }

    @Transactional(readOnly = true)
    public List<MaintenanceWindowResponse> changes(Instant updatedAfter, Integer limit) {
        return changes(updatedAfter, null, limit);
    }

    @Transactional(readOnly = true)
    public List<MaintenanceWindowResponse> changes(
        Instant updatedAfter,
        UUID afterId,
        Integer limit
    ) {
        Instant checkpoint = updatedAfter == null ? Instant.EPOCH : updatedAfter;
        return repository
            .findChangesAfter(
                checkpoint,
                afterId,
                PageRequest.of(0, MaintenanceValues.normalizedLimit(limit))
            )
            .stream()
            .map(this::respond)
            .toList();
    }

    private MaintenanceWindow loadOwned(Device device, UUID windowId) {
        return repository
            .findByIdAndDeviceIdAndAccountId(windowId, device.getId(), device.getAccountId())
            .orElseThrow(() -> new NotFoundException(DeviceMessages.MAINTENANCE_WINDOW_NOT_FOUND));
    }

    private MaintenanceWindowResponse respond(MaintenanceWindow window) {
        return MaintenanceWindowViews.toResponse(window, clock.instant());
    }
}
