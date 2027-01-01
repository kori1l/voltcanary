package com.voltcanary.device.configurable.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.common.events.telemetry.TelemetryFieldConstraints;
import com.voltcanary.common.events.telemetry.TelemetryFieldPolicy;
import com.voltcanary.common.events.telemetry.TelemetryFieldType;
import com.voltcanary.device.domain.DataSource;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclReferenceTarget;
import com.voltcanary.vcl.VclSourceBindingProfile;
import com.voltcanary.vcl.VclSourceFieldType;
import com.voltcanary.vcl.VclSourceMappingGap;
import com.voltcanary.vcl.VclUnits;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Projects only explicit stored source fields. It cannot infer a field, unit, conversion or coverage. */
public final class SourceBindingDefinition {

    private SourceBindingDefinition() {}

    public static List<TelemetryFieldPolicy.Field> fields(DataSource source) {
        var mapping = object(source.getMappingJson());
        if (!mapping.has(TelemetryFieldPolicy.CONFIGURATION_KEY)) {
            return List.of();
        }
        try {
            return PlainJson.MAPPER.treeToValue(
                mapping.path(TelemetryFieldPolicy.CONFIGURATION_KEY),
                TelemetryFieldPolicy.class
            )
                .fields()
                .stream()
                .filter(TelemetryFieldPolicy.Field::store)
                .toList();
        } catch (IOException | IllegalArgumentException failure) {
            throw new VclException("BINDING_CONFIGURATION_INVALID", "");
        }
    }

    public static String configurationDigest(DataSource source, String processingDigest) {
        var value = PlainJson.MAPPER.createObjectNode()
            .put("profile", VclSourceBindingProfile.VERSION)
            .put("sourceId", source.getId().toString())
            .put("deviceId", source.getDeviceId().toString())
            .put("externalId", source.getSourceId())
            .put("protocol", source.getProtocol().name())
            .put("sourceType", source.getSourceType().name())
            .put("processingDigest", processingDigest)
            .put("unitRegistryDigest", VclUnits.standard().digest());
        // Legacy adapter JSON is not a VCL document: its numbers have no safe-JCS-number contract.
        // Pin the stored representation as text so distinct INT64/decimal values cannot alias.
        value.put("mappingJson", source.getMappingJson());
        value.put("adapterJson", source.getAdapterConfigJson());
        return VclCanonical.sha256(VclCanonical.encode(value));
    }

    public static JsonNode project(
        DataSource source,
        long revision,
        Map<String, UUID> ids,
        String configurationDigest
    ) {
        var definition = PlainJson.MAPPER.createObjectNode()
            .put("id", source.getId().toString())
            .put("schemaRevision", revision)
            .put("profile", VclSourceBindingProfile.VERSION)
            .put("configurationDigest", configurationDigest);
        copySettings(object(source.getMappingJson()), definition);
        var fields = definition.putArray("fields");
        var mappings = definition.putArray("fieldMappings");
        var unsupported = definition.putArray("unsupportedFields");
        for (var field : fields(source)) {
            UUID id = ids.get(field.key());
            if (id == null) {
                throw new VclException("BINDING_FIELD_IDENTITY_UNAVAILABLE", "");
            }
            VclSourceFieldType type = VclSourceFieldType.project(field.type());
            boolean unitSupported = unitSupported(type, field.unit());
            var mapping = mappings
                .addObject()
                .put("fieldId", id.toString())
                .put("sourceKey", field.key())
                .put("path", field.path())
                .put("sourceType", field.type().wireValue())
                .put("sourceUnit", field.unit());
            // Legacy numbers have no pinned exact decimal conversion; retain that gap explicitly.
            if (!unitSupported || field.type() == TelemetryFieldType.NUMBER) {
                unsupported
                    .addObject()
                    .put("fieldId", id.toString())
                    .put(
                        "reason",
                        (unitSupported
                            ? VclSourceMappingGap.EXACT_NUMERIC_CONVERSION_REQUIRED
                            : VclSourceMappingGap.UNIT_MAPPING_REQUIRED
                        ).name()
                    );
                mapping.put("vclReady", false);
                continue;
            }
            mapping.put("vclReady", true);
            describe(fields.addObject(), id, type, field);
        }
        VclSourceBindingProfile.intervalFields(definition);
        VclSourceBindingProfile.occurrenceFields(definition);
        return definition;
    }

    private static void copySettings(JsonNode mappingConfig, ObjectNode definition) {
        if (VclSourceBindingProfile.sampleHoldUs(mappingConfig).isPresent()) {
            definition.set(
                VclSourceBindingProfile.SAMPLE_HOLD,
                mappingConfig.path(VclSourceBindingProfile.SAMPLE_HOLD)
            );
        }
        if (VclSourceBindingProfile.intervalReport(mappingConfig).isPresent()) {
            definition.set(
                VclSourceBindingProfile.INTERVAL_REPORT,
                mappingConfig.path(VclSourceBindingProfile.INTERVAL_REPORT)
            );
        }
        if (VclSourceBindingProfile.occurrenceRouting(mappingConfig).isPresent()) {
            definition.set(
                VclSourceBindingProfile.OCCURRENCE_ROUTING,
                mappingConfig.path(VclSourceBindingProfile.OCCURRENCE_ROUTING)
            );
        }
    }

    private static boolean unitSupported(VclSourceFieldType type, String unit) {
        if (type != VclSourceFieldType.DECIMAL) {
            return true;
        }
        try {
            VclUnits.standard().require(unit, "");
            return true;
        } catch (VclException failure) {
            return false;
        }
    }

    private static void describe(
        ObjectNode typed,
        UUID id,
        VclSourceFieldType type,
        TelemetryFieldPolicy.Field field
    ) {
        typed
            .put("id", id.toString())
            .put("label", field.label())
            .put("type", type.name())
            .put("nullable", true);
        if (type == VclSourceFieldType.TEXT) {
            typed.put("maxLength", TelemetryFieldConstraints.MAX_TEXT_LENGTH);
        }
        if (type == VclSourceFieldType.DECIMAL) {
            typed.put("unit", field.unit());
        }
        if (type == VclSourceFieldType.REF) {
            typed.set("target", VclReferenceTarget.SPATIAL_FEATURE.json());
        }
    }

    public static JsonNode capabilities() {
        return VclSourceBindingProfile.capabilities();
    }

    private static JsonNode object(String json) {
        if (json == null || json.isBlank()) {
            return PlainJson.MAPPER.createObjectNode();
        }
        try {
            var value = PlainJson.MAPPER.readTree(json);
            if (!value.isObject()) {
                throw new VclException("BINDING_CONFIGURATION_INVALID", "");
            }
            return value;
        } catch (IOException failure) {
            throw new VclException("BINDING_CONFIGURATION_INVALID", "");
        }
    }
}
