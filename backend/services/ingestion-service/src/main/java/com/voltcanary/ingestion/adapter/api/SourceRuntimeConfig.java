package com.voltcanary.ingestion.adapter.api;

import com.voltcanary.common.business.source.ConnectorProfile;
import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.ingestion.canonical.AdapterType;
import com.voltcanary.ingestion.canonical.ProtocolType;
import com.voltcanary.ingestion.canonical.TransportType;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.boot.convert.DurationStyle;

public record SourceRuntimeConfig(
    String sourceId,
    UUID dataSourceId,
    UUID accountId,
    UUID deviceId,
    AdapterType adapterType,
    ProtocolType protocol,
    TransportType transport,
    SourceStatus status,
    String mappingSchemaVersion,
    String adapterConfigSchemaVersion,
    Map<String, Object> mapping,
    Map<String, Object> adapterConfig,
    Map<String, String> credentialReferences,
    String homeRegion,
    long version
) {
    public SourceRuntimeConfig {
        sourceId = requireText(sourceId, "sourceId");
        Objects.requireNonNull(status, "status must not be null");
        mappingSchemaVersion = optionalText(mappingSchemaVersion);
        adapterConfigSchemaVersion = optionalText(adapterConfigSchemaVersion);
        homeRegion = optionalText(homeRegion);
        Objects.requireNonNull(adapterType, "adapterType must not be null");
        Objects.requireNonNull(protocol, "protocol must not be null");
        Objects.requireNonNull(transport, "transport must not be null");
        mapping = mapping == null ? Map.of() : Map.copyOf(mapping);
        adapterConfig = adapterConfig == null ? Map.of() : Map.copyOf(adapterConfig);
        var references = new HashMap<String, String>();
        if (credentialReferences != null) {
            references.putAll(credentialReferences);
        }
        switch (adapterType) {
            // Runtime events also carry the inbound token prefix. It is never an outbound grant.
            case GENERIC_HTTP_POLLING, GENERIC_MODBUS_TCP, GENERIC_OPC_UA -> references.remove(
                "ingestionToken"
            );
            default -> {
            }
        }
        credentialReferences = Map.copyOf(references);
    }

    public boolean active() {
        return status == SourceStatus.ACTIVE;
    }

    public ConnectorProfile profile() {
        return new ConnectorProfile(
            adapterConfig,
            mapping,
            credentialReferences,
            DurationStyle::detectAndParse
        );
    }

    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value.trim();
    }

    private static String optionalText(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
