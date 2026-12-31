package com.voltcanary.ingestion.source;

import com.voltcanary.common.business.source.SourceStatus;
import java.util.Map;
import java.util.UUID;

public record ResolvedSource(
    UUID accountId,
    UUID deviceId,
    UUID dataSourceId,
    String externalId,
    String sourceType,
    String protocol,
    SourceStatus status,
    Map<String, Object> mapping,
    long configVersion
) {
    public ResolvedSource(
        UUID accountId,
        UUID deviceId,
        UUID dataSourceId,
        String externalId,
        String sourceType,
        String protocol,
        SourceStatus status,
        Map<String, Object> mapping
    ) {
        this(
            accountId,
            deviceId,
            dataSourceId,
            externalId,
            sourceType,
            protocol,
            status,
            mapping,
            0L
        );
    }

    public ResolvedSource(
        UUID accountId,
        UUID deviceId,
        UUID dataSourceId,
        String externalId,
        String sourceType,
        String protocol,
        SourceStatus status
    ) {
        this(accountId, deviceId, dataSourceId, externalId, sourceType, protocol, status, Map.of());
    }
}
