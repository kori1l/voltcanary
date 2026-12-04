package com.voltcanary.device.variable.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.voltcanary.common.events.device.SourceProcessingConfigEvent;
import com.voltcanary.device.variable.port.VariableBindingAccess;
import com.voltcanary.device.variable.port.VariableBundleStore;
import com.voltcanary.device.variable.port.VariableStore;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class VariableBundles {

    private static final String DIGEST_ALGORITHM = "SHA-256";

    private final VariableBindingAccess rows;
    private final VariableStore variables;
    private final VariableBundleStore store;
    private final ObjectMapper mapper;

    /** Caller holds the source row lock in the same transaction. */
    public SourceProcessingConfigEvent rebuild(
        com.voltcanary.device.variable.port.VariableBindingAccess.Source source
    ) {
        List<SourceProcessingConfigEvent.Binding> bindings = rows
            .bindings(source.sourceId())
            .stream()
            .filter(binding -> binding.enabled())
            .map(binding ->
                new SourceProcessingConfigEvent.Binding(
                    variables.revision(binding.variableId(), binding.revision()).contract(),
                    normalizedPaths(source, binding.inputPaths())
                )
            )
            .toList();
        long nodes = bindings
            .stream()
            .mapToInt(binding -> count(binding.contract().expression()))
            .sum();
        if (
            bindings.size() > SourceProcessingConfigEvent.MAX_BINDINGS ||
            nodes > SourceProcessingConfigEvent.MAX_EXPRESSION_NODES
        ) throw new IllegalArgumentException("Source calculation budget exceeded");
        long generation = store.desiredGeneration(source.sourceId()) + 1;
        boolean enabled = source.active() && !bindings.isEmpty();
        String digest = digest(List.of(source.sourceId(), generation, enabled, bindings));
        SourceProcessingConfigEvent event = new SourceProcessingConfigEvent(
            UUID.randomUUID(),
            SourceProcessingConfigEvent.VERSION,
            source.accountId(),
            source.deviceId(),
            source.sourceId(),
            source.externalId(),
            generation,
            digest,
            enabled,
            bindings,
            Instant.now(),
            "device-service"
        );
        store.publish(event);
        return event;
    }

    private int count(com.voltcanary.common.events.telemetry.VariableExpression expression) {
        return expression == null ? 0 : 1 + count(expression.left()) + count(expression.right());
    }

    private java.util.Map<String, String> normalizedPaths(
        com.voltcanary.device.variable.port.VariableBindingAccess.Source source,
        java.util.Map<String, String> paths
    ) {
        var mapping = com.voltcanary.device.telemetry.SourceRuntimeJson.objectMap(
            mapper,
            source.mappingJson()
        );
        if (!mapping.containsKey("telemetryPolicy")) return paths;
        var policy = mapper.convertValue(
            mapping.get("telemetryPolicy"),
            com.voltcanary.common.events.telemetry.TelemetryFieldPolicy.class
        );
        var normalized = new java.util.LinkedHashMap<String, String>();
        paths.forEach((alias, path) ->
            normalized.put(
                alias,
                policy
                    .fields()
                    .stream()
                    .filter(field -> field.path().equals(path))
                    .map(field -> field.key())
                    .findFirst()
                    .orElse(path)
            )
        );
        return java.util.Map.copyOf(normalized);
    }

    private String json(Object value) {
        try {
            return mapper
                .writer()
                .with(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                .writeValueAsString(value);
        } catch (Exception failure) {
            throw new IllegalStateException("Cannot serialize processing bundle", failure);
        }
    }

    private String digest(Object value) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance(DIGEST_ALGORITHM).digest(
                    json(value).getBytes(StandardCharsets.UTF_8)
                )
            );
        } catch (Exception failure) {
            throw new IllegalStateException("Cannot hash processing bundle", failure);
        }
    }
}
