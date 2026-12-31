package com.voltcanary.ingestion.source;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.ingestion.canonical.IncomingTelemetryMessage;
import com.voltcanary.ingestion.canonical.ProtocolType;
import com.voltcanary.ingestion.failure.IngestionFailure;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class SourceResolver {

    private final SourceRegistryCache cache;
    private final SourceTokenValidator tokenValidator;
    private final SourceRegistryLookup registry;

    public ResolvedSource resolve(IncomingTelemetryMessage message) {
        if (message.sourceToken() == null || message.sourceToken().isBlank()) {
            if (message.protocol() == ProtocolType.MQTT) {
                return resolveMqtt(message);
            }
            return resolveDevMode(message);
        }

        String tokenPrefix = tokenValidator.prefix(message.sourceToken());
        InternalDataSourceResponse source = cache
            .getByTokenPrefix(tokenPrefix)
            .or(() -> recover(tokenPrefix, true))
            .orElseThrow(() ->
                new ApplicationFailure(
                    IngestionFailure.SOURCE_TOKEN_INVALID,
                    "Invalid source token"
                )
            );
        if (!tokenValidator.matches(message.sourceToken(), source.tokenHash())) {
            throw new ApplicationFailure(
                IngestionFailure.SOURCE_TOKEN_INVALID,
                "Invalid source token"
            );
        }
        if (source.status() != SourceStatus.ACTIVE) {
            throw new ApplicationFailure(
                IngestionFailure.SOURCE_INACTIVE,
                "Data source is not active"
            );
        }
        if (message.sourceId() != null && !message.sourceId().equals(source.externalId())) {
            throw new ApplicationFailure(
                IngestionFailure.SOURCE_IDENTITY_MISMATCH,
                "Source token does not belong to submitted sourceId"
            );
        }
        if (message.deviceId() != null && !message.deviceId().equals(source.deviceId())) {
            throw new ApplicationFailure(
                IngestionFailure.SOURCE_IDENTITY_MISMATCH,
                "Source token does not belong to submitted deviceId"
            );
        }
        if (
            message.protocol() == ProtocolType.REST &&
            !ProtocolType.REST.name().equalsIgnoreCase(source.protocol())
        ) {
            throw new ApplicationFailure(
                IngestionFailure.SOURCE_PROTOCOL_MISMATCH,
                "Data source protocol does not allow REST ingestion"
            );
        }
        return resolved(source);
    }

    private ResolvedSource resolveDevMode(IncomingTelemetryMessage message) {
        UUID deviceId = message.deviceId();
        if (deviceId == null) {
            throw new ApplicationFailure(
                IngestionFailure.SOURCE_TOKEN_REQUIRED,
                "Source token is required"
            );
        }
        InternalDataSourceResponse source = cache
            .getByExternalId(message.sourceId())
            .or(() -> recover(message.sourceId(), false))
            .orElseThrow(() ->
                new ApplicationFailure(
                    IngestionFailure.SOURCE_UNKNOWN,
                    "Unknown device data source"
                )
            );
        if (!deviceId.equals(source.deviceId())) {
            throw new ApplicationFailure(
                IngestionFailure.SOURCE_UNKNOWN,
                "Unknown device data source"
            );
        }
        if (source.status() != SourceStatus.ACTIVE) {
            throw new ApplicationFailure(
                IngestionFailure.SOURCE_INACTIVE,
                "Data source is not active"
            );
        }
        return resolved(source);
    }

    private ResolvedSource resolveMqtt(IncomingTelemetryMessage message) {
        InternalDataSourceResponse source = cache
            .getByExternalId(message.sourceId())
            .or(() -> recover(message.sourceId(), false))
            .orElseThrow(() ->
                new ApplicationFailure(
                    IngestionFailure.SOURCE_UNKNOWN,
                    "Unknown device data source"
                )
            );
        if (source.status() != SourceStatus.ACTIVE) {
            throw new ApplicationFailure(
                IngestionFailure.SOURCE_INACTIVE,
                "Data source is not active"
            );
        }
        if (message.accountId() != null && !message.accountId().equals(source.accountId())) {
            throw new ApplicationFailure(
                IngestionFailure.SOURCE_IDENTITY_MISMATCH,
                "Data source belongs to another account"
            );
        }
        if (!ProtocolType.MQTT.name().equalsIgnoreCase(source.protocol())) {
            throw new ApplicationFailure(
                IngestionFailure.SOURCE_PROTOCOL_MISMATCH,
                "Data source protocol does not allow MQTT ingestion"
            );
        }
        return resolved(source);
    }

    private java.util.Optional<InternalDataSourceResponse> recover(
        String identity,
        boolean tokenPrefix
    ) {
        var source = tokenPrefix ? registry.tokenPrefix(identity) : registry.externalId(identity);
        source.ifPresent(item -> cache.put(item, item.configVersion()));
        return tokenPrefix ? cache.getByTokenPrefix(identity) : cache.getByExternalId(identity);
    }

    private ResolvedSource resolved(InternalDataSourceResponse source) {
        return new ResolvedSource(
            source.accountId(),
            source.deviceId(),
            source.dataSourceId(),
            source.externalId(),
            source.sourceType(),
            source.protocol(),
            source.status(),
            source.mapping(),
            source.configVersion()
        );
    }
}
