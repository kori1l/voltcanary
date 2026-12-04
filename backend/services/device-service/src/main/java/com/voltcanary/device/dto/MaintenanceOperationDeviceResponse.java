package com.voltcanary.device.dto;

import com.voltcanary.common.events.device.MaintenanceStatus;
import java.util.UUID;

public record MaintenanceOperationDeviceResponse(
    UUID deviceId,
    String deviceName,
    String deviceType,
    UUID locationId,
    String locationName,
    UUID windowId,
    MaintenanceStatus status
) {}
