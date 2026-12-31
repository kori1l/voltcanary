package com.voltcanary.device.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.voltcanary.common.business.source.SourceStatus;
import java.util.Map;
import java.util.UUID;

public record DataSourceResponse(
    UUID id,
    UUID deviceId,
    String sourceType,
    String protocol,
    String externalId,
    Map<String, Object> mapping,
    Map<String, Object> adapterConfig,
    Map<String, String> credentialReferences,
    String homeRegion,
    @JsonFormat(shape = JsonFormat.Shape.STRING) long configVersion,
    SourceStatus status
) {
    public DataSourceResponse(
        UUID id,
        UUID deviceId,
        String sourceType,
        String protocol,
        String externalId
    ) {
        this(
            id,
            deviceId,
            sourceType,
            protocol,
            externalId,
            Map.of(),
            Map.of(),
            Map.of(),
            null,
            0L,
            null
        );
    }
}
