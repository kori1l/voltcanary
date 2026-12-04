package com.voltcanary.ingestion.source;

import com.voltcanary.common.business.source.SourceStatus;
import java.util.UUID;

public record InternalDataSourceResponse(
    UUID accountId,
    UUID deviceId,
    UUID dataSourceId,
    String externalId,
    String sourceType,
    String protocol,
    SourceStatus status,
    String tokenPrefix,
    String tokenHash,
    java.util.Map<String, Object> mapping,
    long configVersion
) {
    public InternalDataSourceResponse(
        UUID accountId,
        UUID deviceId,
        UUID dataSourceId,
        String externalId,
        String sourceType,
        String protocol,
        SourceStatus status,
        String tokenPrefix,
        String tokenHash,
        java.util.Map<String, Object> mapping
    ) {
        this(
            accountId,
            deviceId,
            dataSourceId,
            externalId,
            sourceType,
            protocol,
            status,
            tokenPrefix,
            tokenHash,
            mapping,
            0L
        );
    }

    public InternalDataSourceResponse(
        UUID accountId,
        UUID deviceId,
        UUID dataSourceId,
        String externalId,
        String sourceType,
        String protocol,
        SourceStatus status,
        String tokenPrefix,
        String tokenHash
    ) {
        this(
            accountId,
            deviceId,
            dataSourceId,
            externalId,
            sourceType,
            protocol,
            status,
            tokenPrefix,
            tokenHash,
            java.util.Map.of(),
            0L
        );
    }
}
