package com.voltcanary.telemetry.observation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.voltcanary.common.events.telemetry.ConfiguredFields;
import com.voltcanary.common.events.telemetry.GpsMetrics;
import com.voltcanary.common.events.telemetry.TelemetryFieldConstraints;
import com.voltcanary.common.events.telemetry.TelemetryFieldType;
import com.voltcanary.common.events.telemetry.TelemetryReceivedEvent;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclObservationKnowledge;
import com.voltcanary.vcl.VclObservationProfile;
import com.voltcanary.vcl.VclReferenceResourceKind;
import com.voltcanary.vcl.VclReferenceTarget;
import com.voltcanary.vcl.VclSourceBindingProfile;
import com.voltcanary.vcl.VclSourceFieldType;
import com.voltcanary.vcl.VclSourceMappingGap;
import com.voltcanary.vcl.VclUnits;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.StreamSupport;

/** Projects explicit typed source fields without inferring conversions. */
public final class ObservationProjection {

    private static final VclUnits UNITS = VclUnits.standard();

    private ObservationProjection() {}

    public static void validateSchema(JsonNode definition) {
        validateLayout(definition);
        var ids = fieldIds(definition);
        var unsupported = unsupportedIds(definition, ids);
        validateMappings(definition, ids, unsupported);
    }

    private static void validateLayout(JsonNode definition) {
        var schemaFields = new HashSet<>(
            Set.of(
                "id",
                "schemaRevision",
                "profile",
                "configurationDigest",
                "fields",
                "fieldMappings",
                "unsupportedFields"
            )
        );
        if (VclSourceBindingProfile.sampleHoldUs(definition).isPresent()) {
            schemaFields.add(VclSourceBindingProfile.SAMPLE_HOLD);
        }
        if (VclSourceBindingProfile.intervalFields(definition).isPresent()) {
            schemaFields.add(VclSourceBindingProfile.INTERVAL_REPORT);
        }
        if (VclSourceBindingProfile.occurrenceFields(definition).isPresent()) {
            schemaFields.add(VclSourceBindingProfile.OCCURRENCE_ROUTING);
        }
        fields(definition, schemaFields);
        if (
            !VclSourceBindingProfile.VERSION.equals(definition.path("profile").asText()) ||
            !VclCanonical.isSha256Digest(definition.path("configurationDigest").textValue()) ||
            !definition.path("fields").isArray() ||
            definition.path("fields").size() > TelemetryFieldConstraints.MAX_FIELDS ||
            !definition.path("fieldMappings").isArray() ||
            definition.path("fieldMappings").size() > TelemetryFieldConstraints.MAX_FIELDS ||
            !definition.path("unsupportedFields").isArray() ||
            definition.path("unsupportedFields").size() > TelemetryFieldConstraints.MAX_FIELDS
        ) {
            invalid();
        }
    }

    private static Set<UUID> fieldIds(JsonNode definition) {
        var ids = new HashSet<UUID>();
        for (var field : definition.path("fields")) {
            VclSourceFieldType type = fieldType(field.path("type"));
            fields(
                field,
                switch (type) {
                    case TEXT -> Set.of("id", "label", "type", "nullable", "maxLength");
                    case DECIMAL -> Set.of("id", "label", "type", "nullable", "unit");
                    case REF -> Set.of("id", "label", "type", "nullable", "target");
                    case BOOLEAN, POINT, INSTANT -> Set.of("id", "label", "type", "nullable");
                }
            );
            UUID id = uuid(field.path("id"));
            if (
                !ids.add(id) ||
                !ConfiguredFields.text(
                    field.path("label").textValue(),
                    TelemetryFieldConstraints.MAX_LABEL_LENGTH
                ) ||
                field.path("label").asText().isBlank() ||
                !field.path("nullable").isBoolean() ||
                !field.path("nullable").asBoolean() ||
                (type == VclSourceFieldType.TEXT &&
                    (!field.path("maxLength").isIntegralNumber() ||
                        field.path("maxLength").asLong() !=
                            TelemetryFieldConstraints.MAX_TEXT_LENGTH))
            ) {
                invalid();
            }
            if (type == VclSourceFieldType.DECIMAL) {
                try {
                    UNITS.require(field.path("unit").textValue(), "");
                } catch (IllegalArgumentException invalidUnit) {
                    invalid();
                }
            }
            if (type == VclSourceFieldType.REF) {
                var target = field.path("target");
                fields(target, Set.of("kind", "resourceKind"));
                if (
                    !VclReferenceTarget.Kind.RESOURCE.name().equals(
                        target.path("kind").textValue()
                    ) ||
                    !VclReferenceResourceKind.SPATIAL_FEATURE.name().equals(
                        target.path("resourceKind").textValue()
                    )
                ) {
                    invalid();
                }
            }
        }
        return ids;
    }

    /** Fields without a VCL type, each with its reason. */
    private static Set<UUID> unsupportedIds(JsonNode definition, Set<UUID> ids) {
        var unsupported = new HashSet<UUID>();
        for (var field : definition.path("unsupportedFields")) {
            fields(field, Set.of("fieldId", "reason"));
            UUID id = uuid(field.path("fieldId"));
            try {
                VclSourceMappingGap.fromWire(field.path("reason").textValue());
            } catch (IllegalArgumentException invalidGap) {
                invalid();
            }
            if (!unsupported.add(id) || ids.contains(id)) {
                invalid();
            }
        }
        return unsupported;
    }

    /** Every field, supported or not, has exactly one mapping. */
    private static void validateMappings(
        JsonNode definition,
        Set<UUID> ids,
        Set<UUID> unsupported
    ) {
        var keys = new HashSet<String>();
        var mapped = new HashSet<UUID>();
        var allMappings = new HashSet<UUID>();
        for (var mapping : definition.path("fieldMappings")) {
            fields(
                mapping,
                Set.of("fieldId", "sourceKey", "path", "sourceType", "sourceUnit", "vclReady")
            );
            UUID id = uuid(mapping.path("fieldId"));
            String key = mapping.path("sourceKey").asText();
            TelemetryFieldType sourceType = sourceType(mapping.path("sourceType"));
            if (
                !allMappings.add(id) ||
                !mapping.path("vclReady").isBoolean() ||
                !keys.add(key) ||
                !TelemetryFieldConstraints.FIELD_KEY.matcher(key).matches() ||
                !TelemetryFieldConstraints.FIELD_PATH.matcher(
                    mapping.path("path").asText()
                ).matches() ||
                !ConfiguredFields.text(
                    mapping.path("sourceUnit").textValue(),
                    TelemetryFieldConstraints.MAX_UNIT_LENGTH
                )
            ) {
                invalid();
            }
            if (!mapping.path("vclReady").asBoolean()) {
                if (
                    !unsupported.contains(id) ||
                    (sourceType != TelemetryFieldType.NUMBER &&
                        sourceType != TelemetryFieldType.DECIMAL)
                ) {
                    invalid();
                }
                continue;
            }
            if (!ids.contains(id) || !mapped.add(id)) {
                invalid();
            }
            validateMappedType(field(definition, id), mapping, sourceType);
        }
        var expectedMappings = new HashSet<>(ids);
        expectedMappings.addAll(unsupported);
        if (!ids.equals(mapped) || !expectedMappings.equals(allMappings)) {
            invalid();
        }
    }

    private static void validateMappedType(
        JsonNode field,
        JsonNode mapping,
        TelemetryFieldType sourceType
    ) {
        TelemetryFieldType expected = fieldType(field.path("type")).sourceType();
        if (sourceType != expected) {
            invalid();
        }
        if (
            expected == TelemetryFieldType.DECIMAL &&
            !field.path("unit").equals(mapping.path("sourceUnit"))
        ) {
            invalid();
        }
        if (
            Set.of(
                TelemetryFieldType.POINT,
                TelemetryFieldType.SPATIAL_REF,
                TelemetryFieldType.INSTANT
            ).contains(expected) &&
            !TelemetryFieldConstraints.DIMENSIONLESS_UNIT.equals(
                mapping.path("sourceUnit").textValue()
            )
        ) {
            invalid();
        }
    }

    private static JsonNode field(JsonNode definition, UUID id) {
        return StreamSupport.stream(definition.path("fields").spliterator(), false)
            .filter(value -> value.path("id").asText().equals(id.toString()))
            .findFirst()
            .orElseThrow();
    }

    public static JsonNode project(TelemetryReceivedEvent event, JsonNode definition) {
        validateSchema(definition);
        var configured = ConfiguredFields.values(event.metrics());
        var values = JsonNodeFactory.instance.arrayNode();
        var occurrence = VclSourceBindingProfile.occurrenceFields(definition)
            .map(contract ->
                Set.of(contract.subject().toString(), contract.occurrence().toString())
            )
            .orElseGet(Set::of);
        for (var field : definition.path("fields")) {
            String id = field.path("id").asText();
            var mapping = StreamSupport.stream(
                definition.path("fieldMappings").spliterator(),
                false
            )
                .filter(value -> value.path("fieldId").asText().equals(id))
                .findFirst()
                .orElseThrow();
            var descriptor = configured.get(mapping.path("sourceKey").asText());
            Object value = descriptor == null ? null : descriptor.get(ConfiguredFields.VALUE);
            VclSourceFieldType type = fieldType(field.path("type"));
            var output = values.addObject().put("fieldId", id).put("type", type.name());
            if (type == VclSourceFieldType.DECIMAL) {
                output.put("unit", field.path("unit").textValue());
            }
            if (type == VclSourceFieldType.REF) {
                output.set("target", field.path("target"));
            }
            if (
                value == null ||
                (occurrence.contains(id) && value instanceof String text && text.isBlank())
            ) {
                output
                    .put("knowledge", VclObservationKnowledge.UNKNOWN.name())
                    .put("reason", VclObservationProfile.MISSING_INPUT_REASON)
                    .putNull("value");
            } else {
                requireDeclaredType(field, mapping, descriptor);
                output.put("knowledge", VclObservationKnowledge.KNOWN.name()).putNull("reason");
                switch (type) {
                    case BOOLEAN -> output.put("value", (Boolean) value);
                    case POINT -> {
                        var point = ConfiguredFields.canonicalPoint(value);
                        output
                            .putObject("value")
                            .put(GpsMetrics.LONGITUDE_KEY, point.get(GpsMetrics.LONGITUDE_KEY))
                            .put(GpsMetrics.LATITUDE_KEY, point.get(GpsMetrics.LATITUDE_KEY));
                    }
                    case TEXT, DECIMAL, REF, INSTANT -> output.put("value", (String) value);
                }
            }
        }
        VclSourceBindingProfile.intervalFields(definition).ifPresent(contract ->
            requireInterval(values, contract, event.timestamp())
        );
        return values;
    }

    private static void requireDeclaredType(
        JsonNode field,
        JsonNode mapping,
        Map<String, Object> descriptor
    ) {
        VclSourceFieldType type = fieldType(field.path("type"));
        Object value = descriptor.get(ConfiguredFields.VALUE);
        if (
            sourceType(mapping.path("sourceType")) !=
                TelemetryFieldType.fromWire((String) descriptor.get(ConfiguredFields.TYPE)) ||
            (type == VclSourceFieldType.BOOLEAN && !(value instanceof Boolean)) ||
            (type == VclSourceFieldType.TEXT &&
                (!(value instanceof String text) ||
                    !ConfiguredFields.text(text, TelemetryFieldConstraints.MAX_TEXT_LENGTH))) ||
            (type == VclSourceFieldType.DECIMAL &&
                !field.path("unit").textValue().equals(descriptor.get(ConfiguredFields.UNIT)))
        ) {
            throw new ObservationCaptureUnavailable(
                ObservationFailureCode.OBSERVATION_VALUE_INVALID
            );
        }
    }

    /** The reported interval ends at the event and stays within the span of its contract. */
    private static void requireInterval(
        JsonNode values,
        VclSourceBindingProfile.IntervalFields contract,
        Instant timestamp
    ) {
        var start = intervalBound(values, contract.start());
        var end = intervalBound(values, contract.end());
        if (
            start == null ||
            end == null ||
            !start.isBefore(end) ||
            !end.equals(timestamp) ||
            Duration.between(start, end).compareTo(
                Duration.of(contract.maxSpanUs(), ChronoUnit.MICROS)
            ) > 0
        ) {
            throw new ObservationCaptureUnavailable(
                ObservationFailureCode.OBSERVATION_INTERVAL_REPORT_INVALID
            );
        }
    }

    private static Instant intervalBound(JsonNode values, UUID field) {
        for (var value : values) {
            if (
                field.toString().equals(value.path("fieldId").textValue()) &&
                VclObservationKnowledge.fromWire(value.path("knowledge").textValue()) ==
                    VclObservationKnowledge.KNOWN
            ) {
                return Instant.parse(value.path("value").textValue());
            }
        }
        return null;
    }

    private static VclSourceFieldType fieldType(JsonNode node) {
        try {
            return VclSourceFieldType.fromWire(node.textValue());
        } catch (IllegalArgumentException invalidType) {
            throw new ObservationCaptureUnavailable(
                ObservationFailureCode.OBSERVATION_SCHEMA_INVALID
            );
        }
    }

    private static TelemetryFieldType sourceType(JsonNode node) {
        try {
            return TelemetryFieldType.fromWire(node.textValue());
        } catch (IllegalArgumentException invalidType) {
            throw new ObservationCaptureUnavailable(
                ObservationFailureCode.OBSERVATION_SCHEMA_INVALID
            );
        }
    }

    private static UUID uuid(JsonNode node) {
        try {
            var id = UUID.fromString(node.textValue());
            if (!id.toString().equals(node.textValue())) {
                invalid();
            }
            return id;
        } catch (IllegalArgumentException | NullPointerException failure) {
            throw new ObservationCaptureUnavailable(
                ObservationFailureCode.OBSERVATION_SCHEMA_INVALID
            );
        }
    }

    private static void fields(JsonNode node, Set<String> expected) {
        var actual = new HashSet<String>();
        node.fieldNames().forEachRemaining(actual::add);
        if (!node.isObject() || !actual.equals(expected)) {
            invalid();
        }
    }

    private static void invalid() {
        throw new ObservationCaptureUnavailable(ObservationFailureCode.OBSERVATION_SCHEMA_INVALID);
    }
}
