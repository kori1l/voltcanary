package com.voltcanary.device.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.device.domain.Device;
import com.voltcanary.device.domain.DeviceType;
import com.voltcanary.device.domain.InvalidRequestException;
import com.voltcanary.device.dto.DeviceResponse;
import com.voltcanary.device.exception.NotFoundException;
import com.voltcanary.device.i18n.DeviceMessages;
import com.voltcanary.device.repository.DeviceTypeRepository;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Turns stored devices into answers and checks the metadata that owners send. */
@Service
@RequiredArgsConstructor
public class DeviceDescriptions {

    private final DeviceTypeRepository types;
    private final ObjectMapper mapper;

    DeviceType type(String code) {
        return types
            .findByCode(code)
            .orElseThrow(() ->
                new InvalidRequestException(DeviceMessages.DEVICE_TYPE_UNKNOWN, code)
            );
    }

    DeviceResponse describe(Device device) {
        DeviceType deviceType = types
            .findById(device.getDeviceTypeId())
            .orElseThrow(() -> new NotFoundException(DeviceMessages.DEVICE_TYPE_NOT_FOUND));
        return describe(device, deviceType);
    }

    DeviceResponse describe(Device device, DeviceType deviceType) {
        return new DeviceResponse(
            device.getId(),
            device.getLocationId(),
            device.getName(),
            deviceType.getCode(),
            device.getManufacturer(),
            device.getModel(),
            device.getStatus(),
            metadata(device.getMetadataJson())
        );
    }

    String metadataJson(Map<String, Object> metadata) {
        return toJson(safeMetadata(metadata));
    }

    private static Map<String, Object> safeMetadata(Map<String, Object> metadata) {
        if (metadata == null) {
            return Map.of();
        }
        if (
            metadata.containsKey("password") ||
            metadata.containsKey("token") ||
            metadata.containsKey("secret") ||
            metadata.containsKey("credential")
        ) {
            throw new InvalidRequestException(DeviceMessages.DEVICE_METADATA_CONTAINS_SECRETS);
        }
        return metadata;
    }

    private String toJson(Map<String, Object> metadata) {
        try {
            return mapper.writeValueAsString(metadata);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Invalid device metadata");
        }
    }

    private Map<String, Object> metadata(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return mapper.readValue(json, new TypeReference<>() {});
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Invalid persisted device metadata", exception);
        }
    }
}
