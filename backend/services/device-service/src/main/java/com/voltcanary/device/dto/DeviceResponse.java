package com.voltcanary.device.dto;

import com.voltcanary.common.events.device.DeviceStatus;
import java.util.Map;
import java.util.UUID;

public record DeviceResponse(
    UUID id,
    UUID locationId,
    String name,
    String type,
    String manufacturer,
    String model,
    DeviceStatus status,
    Map<String, Object> metadata
) {}
