package com.voltcanary.device.service;

import com.voltcanary.common.security.ResourceAction;
import com.voltcanary.device.domain.Device;
import com.voltcanary.device.dto.CancelMaintenanceWindowRequest;
import com.voltcanary.device.dto.MaintenanceWindowRequest;
import com.voltcanary.device.dto.MaintenanceWindowResponse;
import com.voltcanary.device.repository.DeviceRepository;
import com.voltcanary.device.security.AuthenticatedUser;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Changes maintenance of a device through a workspace grant instead of ownership. */
@Service
@RequiredArgsConstructor
public class WorkspaceMaintenance {

    private final BusinessResourceAuthorization access;
    private final DeviceRepository devices;
    private final MaintenanceWindowService windows;

    @Transactional
    public MaintenanceWindowResponse create(
        AuthenticatedUser user,
        UUID workspace,
        UUID account,
        UUID deviceId,
        MaintenanceWindowRequest request
    ) {
        return windows.createForDevice(
            user,
            scopedDevice(user, workspace, account, deviceId, ResourceAction.MAINTENANCE_WRITE),
            request
        );
    }

    @Transactional
    public MaintenanceWindowResponse cancel(
        AuthenticatedUser user,
        UUID workspace,
        UUID account,
        UUID deviceId,
        UUID id,
        CancelMaintenanceWindowRequest request
    ) {
        return windows.cancelForDevice(
            user,
            scopedDevice(user, workspace, account, deviceId, ResourceAction.MAINTENANCE_WRITE),
            id,
            request
        );
    }

    @Transactional
    public MaintenanceWindowResponse update(
        AuthenticatedUser user,
        UUID workspace,
        UUID account,
        UUID deviceId,
        UUID id,
        MaintenanceWindowRequest request
    ) {
        return windows.updateForDevice(
            user,
            scopedDevice(user, workspace, account, deviceId, ResourceAction.MAINTENANCE_WRITE),
            id,
            request
        );
    }

    @Transactional
    public MaintenanceWindowResponse finish(
        AuthenticatedUser user,
        UUID workspace,
        UUID account,
        UUID deviceId,
        UUID id
    ) {
        return windows.finishForDevice(
            user,
            scopedDevice(user, workspace, account, deviceId, ResourceAction.MAINTENANCE_WRITE),
            id
        );
    }

    private Device scopedDevice(
        AuthenticatedUser user,
        UUID workspace,
        UUID account,
        UUID deviceId,
        ResourceAction action
    ) {
        access.device(user, account, workspace, action, deviceId);
        return devices.findByIdAndAccountId(deviceId, account).orElseThrow();
    }
}
