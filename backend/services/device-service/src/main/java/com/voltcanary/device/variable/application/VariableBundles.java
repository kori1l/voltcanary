package com.voltcanary.device.variable.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.voltcanary.common.events.device.SourceProcessingConfigEvent;
import com.voltcanary.common.events.telemetry.TelemetryFieldPolicy;
import com.voltcanary.common.events.telemetry.VariableExpression;
import com.voltcanary.device.domain.InvalidRequestException;
import com.voltcanary.device.domain.SourceRuntimeJson;
import com.voltcanary.device.i18n.DeviceMessages;
import com.voltcanary.device.variable.domain.VariableBinding;
import com.voltcanary.device.variable.port.VariableBindingAccess;
import com.voltcanary.device.variable.port.VariableBundleStore;
import com.voltcanary.device.variable.port.VariableStore;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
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
    private final Clock clock;

    /** Caller holds the source row lock in the same transaction. */
    public SourceProcessingConfigEvent rebuild(VariableBindingAccess.Source source) {
        List<VariableBinding> enabledBindings = rows
            .bindings(source.sourceId())
            .stream()
            .filter(VariableBinding::enabled)
            .toList();
        var revisions = variables.revisions(
            enabledBindings.stream().map(VariableBundles::revisionKey).collect(Collectors.toSet())
        );
        List<SourceProcessingConfigEvent.Binding> bindings = enabledBindings
            .stream()
            .map(binding ->
                new SourceProcessingConfigEvent.Binding(
                    revisions.get(revisionKey(binding)).contract(),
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
        ) {
            throw new InvalidRequestException(DeviceMessages.SOURCE_CALCULATION_BUDGET_EXCEEDED);
        }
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
            clock.instant(),
            "device-service"
        );
        store.publish(event);
        return event;
    }

    private static VariableStore.RevisionKey revisionKey(VariableBinding binding) {
        return new VariableStore.RevisionKey(binding.variableId(), binding.revision());
    }

    private int count(VariableExpression expression) {
        return expression == null ? 0 : 1 + count(expression.left()) + count(expression.right());
    }

    private Map<String, String> normalizedPaths(
        VariableBindingAccess.Source source,
        Map<String, String> paths
    ) {
        var mapping = SourceRuntimeJson.objectMap(mapper, source.mappingJson());
        if (!mapping.containsKey("telemetryPolicy")) {
            return paths;
        }
        var policy = mapper.convertValue(
            mapping.get("telemetryPolicy"),
            TelemetryFieldPolicy.class
        );
        var normalized = new LinkedHashMap<String, String>();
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
        return Map.copyOf(normalized);
    }

    private String json(Object value) {
        try {
            return mapper
                .writer()
                .with(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                .writeValueAsString(value);
        } catch (JsonProcessingException failure) {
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
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("Cannot hash processing bundle", failure);
        }
    }
}
