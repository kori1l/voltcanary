package com.voltcanary.device.service;

import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.device.domain.DataSource;
import com.voltcanary.device.domain.Device;
import com.voltcanary.device.event.DeviceRegistryEventPublisher;
import com.voltcanary.device.event.RegistryAction;
import com.voltcanary.device.event.RegistryResource;
import com.voltcanary.device.repository.DataSourceRepository;
import com.voltcanary.device.repository.DeviceRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AccountDeletionCleanupService {

    private final DeviceRepository deviceRepository;
    private final DataSourceRepository dataSourceRepository;
    private final DeviceRegistryEventPublisher eventPublisher;
    private final com.voltcanary.device.configurable.application.NativeAccountResourceArchive nativeData;

    public void cleanupDeletedAccount(UUID accountId, Instant cleanupTime) {
        nativeData.archive(accountId);
        List<Device> devices = deviceRepository.lockForLifecycleByAccount(accountId);
        if (devices.isEmpty()) {
            return;
        }

        List<UUID> deviceIds = devices.stream().map(Device::getId).toList();
        List<DataSource> dataSources = dataSourceRepository
            .lockForRuntimeByDeviceIds(deviceIds)
            .stream()
            .filter(dataSource -> revokeDataSource(accountId, dataSource, cleanupTime))
            .toList();
        dataSourceRepository.saveAll(dataSources);

        List<Device> changedDevices = devices
            .stream()
            .filter(device -> decommissionDevice(device, cleanupTime))
            .toList();
        deviceRepository.saveAll(changedDevices);
    }

    private boolean revokeDataSource(UUID accountId, DataSource dataSource, Instant cleanupTime) {
        boolean changed =
            dataSource.isEnabled() ||
            dataSource.getStatus() != SourceStatus.REVOKED ||
            dataSource.getTokenRevokedAt() == null;
        if (!changed) {
            return false;
        }
        dataSource.setEnabled(false);
        dataSource.setStatus(SourceStatus.REVOKED);
        if (dataSource.getTokenRevokedAt() == null) {
            dataSource.setTokenRevokedAt(cleanupTime);
        }
        dataSource.advanceRuntimeVersion(cleanupTime);
        eventPublisher.publish(
            RegistryResource.DATA_SOURCE,
            RegistryAction.ACCOUNT_DELETED_REVOKED,
            accountId,
            dataSource.getDeviceId(),
            dataSource.getId(),
            dataSource.getStatus().name()
        );
        return true;
    }

    private boolean decommissionDevice(Device device, Instant cleanupTime) {
        if (device.getStatus() == DeviceStatus.DECOMMISSIONED) {
            return false;
        }
        device.setStatus(DeviceStatus.DECOMMISSIONED);
        device.setUpdatedAt(cleanupTime);
        eventPublisher.publish(
            RegistryResource.DEVICE,
            RegistryAction.ACCOUNT_DELETED_DECOMMISSIONED,
            device.getAccountId(),
            device.getId(),
            device.getId(),
            device.getStatus().name()
        );
        return true;
    }
}
