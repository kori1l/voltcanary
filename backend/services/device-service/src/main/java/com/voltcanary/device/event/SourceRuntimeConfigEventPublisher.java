package com.voltcanary.device.event;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.common.events.device.SourceRuntimeConfigEvent;
import com.voltcanary.device.config.DeviceKafkaProperties;
import com.voltcanary.device.domain.DataSource;
import com.voltcanary.common.events.device.DataSourceProtocol;
import com.voltcanary.device.repository.SourceRuntimeStateRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Component
@Slf4j
public class SourceRuntimeConfigEventPublisher {

    public static final String TOPIC = "source.runtime-config.v1";
    public static final String BINDING_SCHEMA_TOPIC =
        com.voltcanary.common.events.device.SourceBindingSchemaEvent.TOPIC;
    private static final String VERSION = "v1";
    private static final String PROCESSING_GENERATION = "processingGeneration";
    private static final String PROCESSING_DIGEST = "processingDigest";
    private static final String BINDING_SCHEMA_PIN = "bindingSchemaPin";
    private static final TypeReference<Map<String, Object>> OBJECT_MAP = new TypeReference<>() {};
    private static final TypeReference<Map<String, String>> STRING_MAP = new TypeReference<>() {};

    private final DeviceOutboxService outboxService;
    private final boolean publishEnabled;
    private final ObjectMapper objectMapper;
    private final SourceRuntimeStateRepository state;
    private final com.voltcanary.device.configurable.port.SourceBindingCatalog bindings;
    private final Clock clock;

    public SourceRuntimeConfigEventPublisher(
        DeviceOutboxService outboxService,
        DeviceKafkaProperties kafkaProperties,
        ObjectMapper objectMapper,
        SourceRuntimeStateRepository state,
        com.voltcanary.device.configurable.port.SourceBindingCatalog bindings,
        Clock clock
    ) {
        this.outboxService = outboxService;
        this.publishEnabled = kafkaProperties.isPublishEnabled();
        this.objectMapper = objectMapper;
        this.state = state;
        this.bindings = bindings;
        this.clock = clock;
    }

    public void publish(UUID accountId, DataSource source) {
        bindings.record(accountId, source);
        if (!publishEnabled) {
            return;
        }
        Instant occurredAt = clock.instant();
        var runtimeStatus = runtimeStatus(accountId, source);
        var publication = bindings.publication(accountId, source.getId());
        SourceRuntimeConfigEvent event = new SourceRuntimeConfigEvent(
            UUID.randomUUID(),
            VERSION,
            source.getSourceId(),
            source.getId(),
            accountId,
            source.getDeviceId(),
            adapterType(source.getProtocol()),
            protocol(source.getProtocol()),
            transport(source.getProtocol()),
            runtimeStatus.name(),
            "v1",
            "v1",
            processingMapping(source, publication),
            objectMap(source.getAdapterConfigJson()),
            credentialReferences(source),
            source.getTokenPrefix(),
            source.getIngestionTokenHash(),
            homeRegion(source),
            source.runtimeConfigVersion(),
            occurredAt,
            null,
            "device-service"
        );
        log.info(
            "Publishing {} dataSourceId={} sourceId={} status={} version={}",
            TOPIC,
            source.getId(),
            source.getSourceId(),
            runtimeStatus,
            event.configVersion()
        );
        outboxService.enqueue(event.eventId().toString(), TOPIC, source.getId().toString(), event);
        publication.ifPresent(schema ->
            outboxService.enqueue(
                schema.eventId().toString(),
                BINDING_SCHEMA_TOPIC,
                source.getId() + ":" + schema.pin().schemaRevision(),
                new com.voltcanary.common.events.device.SourceBindingSchemaEvent(
                    schema.eventId(),
                    schema.eventVersion(),
                    schema.pin(),
                    schema.canonicalDefinition(),
                    schema.sourceActive() &&
                        runtimeStatus == SourceStatus.ACTIVE,
                    schema.occurredAt(),
                    schema.producer()
                ).envelope()
            )
        );
    }

    private SourceStatus runtimeStatus(
        UUID accountId,
        DataSource source
    ) {
        return state
            .ownerStatuses(source.getDeviceId(), accountId)
            .map(owner -> source.runtimeStatus(owner.account(), owner.device()))
            .orElse(SourceStatus.DISABLED);
    }

    public boolean requiresRuntimeRepair(UUID accountId, DataSource source) {
        if (!publishEnabled) return false;
        return state
            .latestPublication(TOPIC, source.getId().toString())
            .map(this::publishedStatus)
            .filter(runtimeStatus(accountId, source).name()::equals)
            .isEmpty();
    }

    private String publishedStatus(String payload) {
        try {
            return objectMapper.readTree(payload).path("status").asText();
        } catch (JsonProcessingException invalid) {
            throw new IllegalStateException("Invalid stored source runtime publication");
        }
    }

    private Map<String, String> credentialReferences(DataSource source) {
        Map<String, String> configuredReferences = stringMap(source.getCredentialReferencesJson());
        if (source.getCredentialsRef() == null || source.getCredentialsRef().isBlank()) {
            return configuredReferences;
        }
        java.util.LinkedHashMap<String, String> references = new java.util.LinkedHashMap<>(
            configuredReferences
        );
        references.putIfAbsent("ingestionToken", source.getCredentialsRef());
        return Map.copyOf(references);
    }

    public Map<String, Object> processingMapping(DataSource source) {
        var publication = state
            .accountOf(source.getDeviceId())
            .flatMap(account -> bindings.publication(account, source.getId()));
        return processingMapping(source, publication);
    }

    private Map<String, Object> processingMapping(
        DataSource source,
        java.util.Optional<com.voltcanary.common.events.device.SourceBindingSchemaEvent> publication
    ) {
        var mapping = new java.util.LinkedHashMap<String, Object>(
            objectMap(source.getMappingJson())
        );
        mapping.remove(PROCESSING_GENERATION);
        mapping.remove(PROCESSING_DIGEST);
        mapping.remove(BINDING_SCHEMA_PIN);
        publication.ifPresent(schema ->
            mapping.put(BINDING_SCHEMA_PIN, objectMapper.convertValue(schema.pin(), OBJECT_MAP))
        );
        state
            .newestBundle(source.getId())
            .ifPresent(bundle -> {
                mapping.put(PROCESSING_GENERATION, bundle.generation());
                mapping.put(PROCESSING_DIGEST, bundle.digest());
            });
        return Map.copyOf(mapping);
    }

    private String homeRegion(DataSource source) {
        if (source.getHomeRegion() == null || source.getHomeRegion().isBlank()) {
            return "default";
        }
        return source.getHomeRegion().trim();
    }

    private Map<String, Object> objectMap(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, OBJECT_MAP);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Invalid source runtime config JSON", exception);
        }
    }

    private Map<String, String> stringMap(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, STRING_MAP);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Invalid source credential references JSON", exception);
        }
    }

    private String adapterType(DataSourceProtocol protocol) {
        return switch (protocol) {
            case MQTT -> "GENERIC_MQTT";
            case CSV -> "CSV_IMPORT";
            case HTTP_POLLING -> "GENERIC_HTTP_POLLING";
            case MODBUS_TCP -> "GENERIC_MODBUS_TCP";
            case OPC_UA -> "GENERIC_OPC_UA";
            case WEBHOOK -> "WEBHOOK";
            case VENDOR_API, HOME_ASSISTANT -> "VENDOR";
            default -> "GENERIC_HTTP_PUSH";
        };
    }

    private String protocol(DataSourceProtocol protocol) {
        return switch (protocol) {
            case HTTP_POLLING, VENDOR_API, HOME_ASSISTANT -> "HTTP";
            case MODBUS_TCP -> "MODBUS_TCP";
            case OPC_UA -> "OPC_UA";
            default -> protocol.name();
        };
    }

    private String transport(DataSourceProtocol protocol) {
        return switch (protocol) {
            case MQTT -> "MQTT";
            case CSV -> "FILE";
            case MODBUS_TCP, OPC_UA -> "TCP";
            default -> "HTTP";
        };
    }
}
