package com.voltcanary.device.telemetry;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.events.telemetry.TelemetryFieldPolicy;
import com.voltcanary.common.events.telemetry.TelemetryFieldType;
import com.voltcanary.device.domain.DataSource;
import com.voltcanary.device.dto.DataSourceRequest;
import com.voltcanary.device.variable.application.VariableRetentionGuard;
import com.voltcanary.vcl.VclSourceMappingReview;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class SourceRuntimeMappings {

    private static final String DEFAULT_HOME_REGION = "default";
    private static final int MAX_HOME_REGION_LENGTH = 64;

    private final ObjectMapper objectMapper;
    private final VariableRetentionGuard retention;

    public void apply(DataSource source, DataSourceRequest request) {
        var stored = objectMap(source.getMappingJson());
        var requested = new java.util.LinkedHashMap<String, Object>(
            request.mapping() == null ? Map.of() : request.mapping()
        );
        Object submitted = requested.remove(VclSourceMappingReview.REVIEWED_BOOLEAN_MAPPINGS);
        Object reviewed = stored.get(VclSourceMappingReview.REVIEWED_BOOLEAN_MAPPINGS);
        if (submitted != null && !submitted.equals(reviewed)) {
            throw new IllegalArgumentException("Reviewed mappings require confirmation");
        }
        retention.check(source.getId(), request.mapping());
        var policy = requested.containsKey(TelemetryFieldPolicy.CONFIGURATION_KEY)
            ? objectMapper.convertValue(
                  requested.get(TelemetryFieldPolicy.CONFIGURATION_KEY),
                  TelemetryFieldPolicy.class
              )
            : null;
        var mappingConfig = objectMapper.valueToTree(requested);
        com.voltcanary.vcl.VclSourceBindingProfile.sampleHoldUs(mappingConfig);
        com.voltcanary.vcl.VclSourceBindingProfile.intervalReport(mappingConfig).ifPresent(
            contract -> {
                if (
                    !retainedField(policy, contract.startKey(), TelemetryFieldType.INSTANT) ||
                    !retainedField(policy, contract.endKey(), TelemetryFieldType.INSTANT)
                ) {
                    throw new IllegalArgumentException(
                        "Interval bounds must be retained instant fields"
                    );
                }
            }
        );
        com.voltcanary.vcl.VclSourceBindingProfile.occurrenceRouting(mappingConfig).ifPresent(
            contract -> {
                if (
                    !retainedField(policy, contract.subjectKey(), TelemetryFieldType.STRING) ||
                    !retainedField(policy, contract.occurrenceKey(), TelemetryFieldType.STRING)
                ) {
                    throw new IllegalArgumentException(
                        "Occurrence routing requires retained string fields"
                    );
                }
            }
        );
        rejectRawCredentials(requested, "mapping");
        rejectRawCredentials(
            SourceCredentialConfiguration.nonSecretAdapterConfig(request),
            "adapterConfig"
        );
        if (reviewed instanceof Map<?, ?> conversions) {
            var oldPolicy = objectMapper.valueToTree(
                stored.get(TelemetryFieldPolicy.CONFIGURATION_KEY)
            );
            var newPolicy = objectMapper.valueToTree(
                requested.get(TelemetryFieldPolicy.CONFIGURATION_KEY)
            );
            for (var key : conversions.keySet()) {
                if (
                    !java.util.Objects.equals(
                        policyField(oldPolicy, key),
                        policyField(newPolicy, key)
                    )
                ) {
                    throw new IllegalArgumentException(
                        "Reviewed mapping field requires confirmation"
                    );
                }
            }
            requested.put(VclSourceMappingReview.REVIEWED_BOOLEAN_MAPPINGS, reviewed);
        }
        source.setMappingJson(toJson(requested));
        source.setAdapterConfigJson(toJson(request.adapterConfig()));
        source.setCredentialReferencesJson(toJson(request.credentialReferences()));
        source.setHomeRegion(normalizeHomeRegion(request.homeRegion()));
    }

    private static boolean retainedField(
        TelemetryFieldPolicy policy,
        String key,
        TelemetryFieldType type
    ) {
        return (
            policy != null &&
            policy
                .fields()
                .stream()
                .anyMatch(field -> key.equals(field.key()) && field.store() && type == field.type())
        );
    }

    private static com.fasterxml.jackson.databind.JsonNode policyField(
        com.fasterxml.jackson.databind.JsonNode policy,
        Object key
    ) {
        for (var field : policy.path("fields"))
            if (key.equals(field.path("key").textValue())) return field;
        return null;
    }

    public Map<String, Object> objectMap(String json) {
        return SourceRuntimeJson.objectMap(objectMapper, json);
    }

    public Map<String, String> stringMap(String json) {
        return SourceRuntimeJson.stringMap(objectMapper, json);
    }

    private String normalizeHomeRegion(String homeRegion) {
        if (homeRegion == null || homeRegion.isBlank()) {
            return DEFAULT_HOME_REGION;
        }
        String normalized = homeRegion.trim();
        if (normalized.length() > MAX_HOME_REGION_LENGTH) {
            throw new IllegalArgumentException(
                "homeRegion must be at most " + MAX_HOME_REGION_LENGTH + " characters"
            );
        }
        return normalized;
    }

    private String toJson(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Map<?, ?> map && map.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Invalid source runtime config JSON", exception);
        }
    }

    private void rejectRawCredentials(Map<String, Object> values, String field) {
        if (values == null || values.isEmpty()) {
            return;
        }
        values.forEach((key, value) -> {
            String normalized = key == null ? "" : key.toLowerCase(Locale.ROOT);
            if (
                normalized.contains("password") ||
                normalized.contains("secret") ||
                normalized.contains("token") ||
                normalized.contains("credential")
            ) {
                throw new IllegalArgumentException(field + " must not contain raw credentials");
            }
            if (value instanceof Map<?, ?> nested) {
                rejectRawCredentials(castObjectMap(nested), field);
            }
        });
    }

    private Map<String, Object> castObjectMap(Map<?, ?> nested) {
        java.util.LinkedHashMap<String, Object> result = new java.util.LinkedHashMap<>();
        nested.forEach((key, value) -> result.put(String.valueOf(key), value));
        return result;
    }
}
