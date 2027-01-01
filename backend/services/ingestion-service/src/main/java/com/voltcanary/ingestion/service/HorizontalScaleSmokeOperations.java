package com.voltcanary.ingestion.service;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.events.device.SourceRuntimeConfigEvent;
import com.voltcanary.ingestion.connector.ConnectorLeaseManager;
import com.voltcanary.ingestion.connector.ConnectorRuntimeProperties;
import com.voltcanary.ingestion.connector.ConnectorRuntimeState;
import com.voltcanary.ingestion.connector.ConnectorSupervisor;
import com.voltcanary.ingestion.failure.IngestionFailure;
import com.voltcanary.ingestion.producer.SmokeRuntimeConfigPublisher;
import com.voltcanary.ingestion.source.SourceRegistryCache;
import com.voltcanary.ingestion.source.SourceRuntimeConfigConsumer;
import com.voltcanary.ingestion.source.SourceRuntimeConfigStore;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(
    prefix = "app.ingestion.horizontal-scale-smoke",
    name = "enabled",
    havingValue = "true"
)
@RequiredArgsConstructor
@Slf4j
public class HorizontalScaleSmokeOperations {

    private static final int MAX_READINESS_SOURCES = 20_000;
    private static final int MAX_REPORTED_IDS = 100;

    private final SmokeRuntimeConfigPublisher publisher;
    private final SourceRegistryCache cache;
    private final SourceRuntimeConfigStore configStore;
    private final ConnectorSupervisor supervisor;
    private final ConnectorLeaseManager leaseManager;
    private final ConnectorRuntimeProperties properties;
    private final Clock clock;

    public Map<String, Object> publishSourceRuntimeConfig(SmokeSourceRuntimeConfigRequest request) {
        SourceRuntimeConfigEvent event = request.toEvent(clock.instant());
        publisher.publish(event);
        return Map.of(
            "status",
            "published",
            "topic",
            SourceRuntimeConfigConsumer.TOPIC,
            "dataSourceId",
            event.dataSourceId(),
            "sourceId",
            event.sourceId(),
            "configVersion",
            event.configVersion()
        );
    }

    public Map<String, Object> sourceState(UUID dataSourceId) {
        var source = cache.getByDataSourceId(dataSourceId);
        var config = configStore.get(dataSourceId);
        ConnectorRuntimeState connectorState = supervisor.state(dataSourceId);
        return Map.of(
            "instanceId",
            properties.getInstanceId(),
            "knownSource",
            source.isPresent(),
            "knownRuntimeConfig",
            config.isPresent(),
            "sourceId",
            source.map(value -> value.externalId()).orElse(""),
            "connectorState",
            connectorState.name(),
            "ownsConnectorLease",
            ownsConnectorLease(dataSourceId),
            "configVersion",
            config.map(value -> value.version()).orElse(0L)
        );
    }

    public SourceReadinessResponse sourceReadiness(SourceReadinessRequest request) {
        List<UUID> ids =
            request == null || request.dataSourceIds() == null
                ? List.of()
                : request.dataSourceIds().stream().distinct().toList();
        Map<UUID, String> expectedTokenPrefixes =
            request == null || request.expectedTokenPrefixes() == null
                ? Map.of()
                : request.expectedTokenPrefixes();
        if (ids.size() > MAX_READINESS_SOURCES) {
            throw new ApplicationFailure(
                IngestionFailure.TOO_MANY_READINESS_SOURCES,
                "At most " + MAX_READINESS_SOURCES + " dataSourceIds are allowed"
            );
        }
        List<UUID> missingSources = ids
            .stream()
            .filter(id -> cache.getByDataSourceId(id).isEmpty())
            .toList();
        List<UUID> missingRuntimeConfigs = ids
            .stream()
            .filter(id -> configStore.get(id).isEmpty())
            .toList();
        List<UUID> tokenPrefixMismatches = ids
            .stream()
            .filter(expectedTokenPrefixes::containsKey)
            .filter(id ->
                cache
                    .getByDataSourceId(id)
                    .map(source -> !expectedTokenPrefixes.get(id).equals(source.tokenPrefix()))
                    .orElse(false)
            )
            .toList();
        return new SourceReadinessResponse(
            properties.getInstanceId(),
            ids.size(),
            ids.size() - missingSources.size(),
            ids.size() - missingRuntimeConfigs.size(),
            expectedTokenPrefixes.size(),
            expectedTokenPrefixes.size() - tokenPrefixMismatches.size(),
            missingSources.isEmpty() &&
                missingRuntimeConfigs.isEmpty() &&
                tokenPrefixMismatches.isEmpty(),
            missingSources.stream().limit(MAX_REPORTED_IDS).toList(),
            missingRuntimeConfigs.stream().limit(MAX_REPORTED_IDS).toList(),
            tokenPrefixMismatches.stream().limit(MAX_REPORTED_IDS).toList()
        );
    }

    private boolean ownsConnectorLease(UUID dataSourceId) {
        try {
            return leaseManager.current(dataSourceId).isPresent();
        } catch (DataAccessException unavailable) {
            log.warn(
                "connectorLeaseReadFailed dataSourceId={} reason={}",
                dataSourceId,
                unavailable.getClass().getSimpleName()
            );
            return false;
        }
    }

    public record SmokeSourceRuntimeConfigRequest(
        String sourceId,
        UUID dataSourceId,
        UUID accountId,
        UUID deviceId,
        String adapterType,
        String protocol,
        String transport,
        String status,
        String mappingSchemaVersion,
        String adapterConfigSchemaVersion,
        Map<String, Object> mapping,
        Map<String, Object> adapterConfig,
        Map<String, String> credentialReferences,
        String tokenPrefix,
        String tokenHash,
        String homeRegion,
        long configVersion,
        String correlationId
    ) {
        SourceRuntimeConfigEvent toEvent(Instant publishedAt) {
            return new SourceRuntimeConfigEvent(
                UUID.randomUUID(),
                "v1",
                sourceId,
                dataSourceId,
                accountId,
                deviceId,
                adapterType,
                protocol,
                transport,
                status,
                mappingSchemaVersion,
                adapterConfigSchemaVersion,
                mapping,
                adapterConfig,
                credentialReferences,
                tokenPrefix,
                tokenHash,
                homeRegion,
                configVersion,
                publishedAt,
                correlationId,
                "horizontal-scale-smoke"
            );
        }
    }

    public record SourceReadinessRequest(
        List<UUID> dataSourceIds,
        Map<UUID, String> expectedTokenPrefixes
    ) {}

    public record SourceReadinessResponse(
        String instanceId,
        int requestedCount,
        int knownSourceCount,
        int knownRuntimeConfigCount,
        int expectedTokenPrefixCount,
        int matchingTokenPrefixCount,
        boolean ready,
        List<UUID> missingSourceIds,
        List<UUID> missingRuntimeConfigIds,
        List<UUID> tokenPrefixMismatchIds
    ) {}
}
