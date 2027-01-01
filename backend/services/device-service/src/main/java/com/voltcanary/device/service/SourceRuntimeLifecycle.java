package com.voltcanary.device.service;

import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.device.domain.Device;
import com.voltcanary.device.event.SourceRuntimeConfigEventPublisher;
import com.voltcanary.device.repository.DataSourceRepository;
import com.voltcanary.device.repository.DeviceRepository;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Owner transitions and source cache revisions commit in the same transaction. */
@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class SourceRuntimeLifecycle {

    private final DeviceRepository devices;
    private final DataSourceRepository sources;
    private final SourceRuntimeConfigEventPublisher events;
    private final com.voltcanary.device.repository.AccountRepository accounts;
    private final Clock clock;

    @Transactional(propagation = Propagation.REQUIRED)
    public void repairAccount(UUID accountId) {
        accounts
            .lockById(accountId)
            .ifPresent(account -> repairInactive(accountId, account.getStatus()));
    }

    public void accountChanged(UUID accountId) {
        refresh(
            accountId,
            devices.lockForLifecycleByAccount(accountId).stream().map(Device::getId).toList(),
            false
        );
    }

    public void deviceChanged(Device device) {
        refresh(device.getAccountId(), List.of(device.getId()), false);
    }

    public void repairInactive(
        UUID accountId,
        com.voltcanary.common.events.identity.AccountStatus accountStatus
    ) {
        refresh(
            accountId,
            devices
                .lockForLifecycleByAccount(accountId)
                .stream()
                .filter(
                    device ->
                        accountStatus !=
                            com.voltcanary.common.events.identity.AccountStatus.ACTIVE ||
                        device.getStatus() !=
                            com.voltcanary.common.events.device.DeviceStatus.ACTIVE
                )
                .map(Device::getId)
                .toList(),
            true
        );
    }

    private void refresh(UUID accountId, List<UUID> deviceIds, boolean repairOnly) {
        if (deviceIds.isEmpty()) return;
        var changed = sources
            .lockForRuntimeByDeviceIds(deviceIds)
            .stream()
            .filter(source -> !repairOnly || events.requiresRuntimeRepair(accountId, source))
            .toList();
        changed.forEach(source -> source.advanceRuntimeVersion(clock.instant()));
        sources.saveAllAndFlush(changed);
        changed.forEach(source -> events.publish(accountId, source));
    }
}
