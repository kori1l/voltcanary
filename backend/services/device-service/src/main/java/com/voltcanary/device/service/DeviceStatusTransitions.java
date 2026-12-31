package com.voltcanary.device.service;

import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.common.web.OrganizationAudit.Action;
import com.voltcanary.device.audit.AuditedAction;
import com.voltcanary.device.domain.Account;
import com.voltcanary.device.domain.Device;
import com.voltcanary.device.domain.InvalidRequestException;
import com.voltcanary.device.dto.DeviceResponse;
import com.voltcanary.device.event.RegistryAction;
import com.voltcanary.device.exception.NotFoundException;
import com.voltcanary.device.i18n.DeviceMessages;
import com.voltcanary.device.repository.DeviceRepository;
import com.voltcanary.device.security.AuthenticatedUser;
import java.time.Clock;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Moves a device between its states together with the runtime state of its sources. */
@Service
@RequiredArgsConstructor
public class DeviceStatusTransitions {

    private final AccountService accounts;
    private final DeviceRepository devices;
    private final SourceRuntimeLifecycle sourceRuntime;
    private final DeviceChanges changes;
    private final DeviceDescriptions descriptions;
    private final Clock clock;

    @Transactional
    public void delete(AuthenticatedUser user, UUID id) {
        transition(user, id, DeviceStatus.DECOMMISSIONED);
    }

    @Transactional
    public DeviceResponse enable(AuthenticatedUser user, UUID id) {
        return transition(user, id, DeviceStatus.ACTIVE);
    }

    @Transactional
    public DeviceResponse disable(AuthenticatedUser user, UUID id) {
        return transition(user, id, DeviceStatus.DISABLED);
    }

    @Transactional
    public DeviceResponse decommission(AuthenticatedUser user, UUID id) {
        return transition(user, id, DeviceStatus.DECOMMISSIONED);
    }

    private DeviceResponse transition(AuthenticatedUser user, UUID id, DeviceStatus targetStatus) {
        Account account = accounts.lockActiveAccount(user);
        Device device = devices
            .lockOwned(id, account.getId())
            .orElseThrow(() -> new NotFoundException(DeviceMessages.DEVICE_NOT_FOUND));
        return transitionLocked(user, device, targetStatus);
    }

    DeviceResponse transitionLocked(
        AuthenticatedUser user,
        Device device,
        DeviceStatus targetStatus
    ) {
        if (
            device.getStatus() == DeviceStatus.DECOMMISSIONED &&
            targetStatus != DeviceStatus.DECOMMISSIONED
        ) {
            throw new InvalidRequestException(
                DeviceMessages.DECOMMISSIONED_DEVICE_CANNOT_BE_ENABLED
            );
        }
        DeviceStatus previousStatus = device.getStatus();
        var previous = DeviceChanges.snapshot(device);
        device.setStatus(targetStatus);
        device.setUpdatedAt(clock.instant());
        Device saved = devices.saveAndFlush(device);
        changes.trail(user, saved, Action.DEVICE_STATUS, previous);
        if (previousStatus != targetStatus) {
            sourceRuntime.deviceChanged(saved);
        }
        changes.announce(
            user,
            saved,
            AuditedAction.DEVICE_STATUS_CHANGED,
            RegistryAction.STATUS_CHANGED
        );
        return descriptions.describe(saved);
    }
}
