package com.voltcanary.device.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.voltcanary.common.events.device.DeviceStatus;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record DeviceMetadataResponse(
    UUID deviceId,
    UUID accountId,
    UUID locationId,
    String type,
    DeviceStatus status
) {}
