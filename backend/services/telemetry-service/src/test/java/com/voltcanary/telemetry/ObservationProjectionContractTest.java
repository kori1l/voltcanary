package com.voltcanary.telemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.common.events.telemetry.TelemetryReceivedEvent;
import com.voltcanary.telemetry.observation.ObservationCaptureProperties;
import com.voltcanary.telemetry.observation.ObservationCaptureUnavailable;
import com.voltcanary.telemetry.observation.ObservationFailureCode;
import com.voltcanary.telemetry.observation.ObservationProjection;
import com.voltcanary.vcl.VclCanonical;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ObservationProjectionContractTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void exactFieldsAndMissingKnowledgePreserveCanonicalWireBytes() throws Exception {
        var values = new LinkedHashMap<String, Object>();
        values.put("flag", descriptor("boolean", false));
        values.put("text", descriptor("string", ""));
        values.put("exact", descriptor("decimal", "12345678901234567890.123456789012"));
        values.put("where", descriptor("point", Map.of("longitude", 180, "latitude", -90)));
        values.put("ref", descriptor("spatial_ref", "00000000-0000-0000-0000-000000000099"));
        values.put("time", descriptor("instant", "2026-11-01T00:00:00.123456Z"));
        var at = Instant.parse("2026-11-01T00:00:00Z");
        var event = new TelemetryReceivedEvent(
            UUID.randomUUID(),
            UUID.randomUUID(),
            "source",
            at,
            Map.of("configuredFields", values),
            at
        );
        var result = ObservationProjection.project(event, definition());
        var expected = mapper.readTree(
            """
            [
              {"fieldId":"00000000-0000-0000-0000-000000000001","type":"BOOLEAN","knowledge":"KNOWN","reason":null,"value":false},
              {"fieldId":"00000000-0000-0000-0000-000000000002","type":"TEXT","knowledge":"KNOWN","reason":null,"value":""},
              {"fieldId":"00000000-0000-0000-0000-000000000003","type":"DECIMAL","unit":"1","knowledge":"KNOWN","reason":null,"value":"12345678901234567890.123456789012"},
              {"fieldId":"00000000-0000-0000-0000-000000000004","type":"POINT","knowledge":"KNOWN","reason":null,"value":{"longitude":180.0,"latitude":-90.0}},
              {"fieldId":"00000000-0000-0000-0000-000000000005","type":"REF","target":{"kind":"RESOURCE","resourceKind":"SPATIAL_FEATURE"},"knowledge":"KNOWN","reason":null,"value":"00000000-0000-0000-0000-000000000099"},
              {"fieldId":"00000000-0000-0000-0000-000000000006","type":"INSTANT","knowledge":"KNOWN","reason":null,"value":"2026-11-01T00:00:00.123456Z"},
              {"fieldId":"00000000-0000-0000-0000-000000000007","type":"INSTANT","knowledge":"UNKNOWN","reason":"MISSING_OR_NULL_INPUT","value":null}
            ]
            """
        );
        assertThat(result).isEqualTo(expected);
        assertThat(VclCanonical.sha256(VclCanonical.encode(result))).isEqualTo(
            "98388846ae2f57a8d86c48aebae2402c28cd6b84c4cf0d80e5d105f207440946"
        );
    }

    @ParameterizedTest
    @ValueSource(
        strings = { "0", "true", "null", "[]", "{}", "\"INT64\"", "\"DATE\"", "\"number\"" }
    )
    void sourceProfileRejectsOtherVclTypesAndMalformedDiscriminators(
        String input
    ) throws Exception {
        var schema = definition();
        ((ObjectNode) schema.at("/fields/0")).set("type", mapper.readTree(input));
        assertThatThrownBy(() ->
            ObservationProjection.validateSchema(schema)
        ).isInstanceOfSatisfying(ObservationCaptureUnavailable.class, failure ->
            assertThat(failure.code()).isEqualTo(ObservationFailureCode.OBSERVATION_SCHEMA_INVALID)
        );
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "0",
            "true",
            "null",
            "[]",
            "{}",
            "\"BOOLEAN\"",
            "\"coordinates\"",
            "\"number\"",
        }
    )
    void readyMappingRequiresTheActualLowercaseOwnerType(String input) throws Exception {
        var schema = definition();
        ((ObjectNode) schema.at("/fieldMappings/0")).set("sourceType", mapper.readTree(input));
        assertThatThrownBy(() ->
            ObservationProjection.validateSchema(schema)
        ).isInstanceOfSatisfying(ObservationCaptureUnavailable.class, failure ->
            assertThat(failure.code()).isEqualTo(ObservationFailureCode.OBSERVATION_SCHEMA_INVALID)
        );
    }

    @Test
    void configurableCapacityKeepsIndependentPendingAndObservationBounds() {
        var properties = new ObservationCaptureProperties();
        assertThat(properties.getPendingLimit()).isEqualTo(10_000);
        assertThat(properties.getObservationLimit()).isEqualTo(100_000);
        properties.setPendingLimit(10_000);
        properties.setObservationLimit(1_000_000);
        assertThat(properties.getObservationLimit()).isEqualTo(1_000_000);
        assertThatThrownBy(() -> properties.setPendingLimit(10_001)).isInstanceOf(
            IllegalArgumentException.class
        );
        assertThatThrownBy(() -> properties.setObservationLimit(1_000_001)).isInstanceOf(
            IllegalArgumentException.class
        );
        assertThatThrownBy(() -> properties.setPendingLimit(0)).isInstanceOf(
            IllegalArgumentException.class
        );
        assertThatThrownBy(() -> properties.setObservationLimit(0)).isInstanceOf(
            IllegalArgumentException.class
        );
    }

    private Map<String, Object> descriptor(String type, Object value) {
        return Map.of("type", type, "value", value, "unit", "1", "label", "Field", "display", true);
    }

    private ObjectNode definition() {
        var root = mapper
            .createObjectNode()
            .put("id", "00000000-0000-0000-0000-000000000100")
            .put("schemaRevision", 1)
            .put("profile", "legacy-source-schema-1")
            .put("configurationDigest", "a".repeat(64));
        var fields = root.putArray("fields");
        var mappings = root.putArray("fieldMappings");
        root.putArray("unsupportedFields");
        String[] types = { "BOOLEAN", "TEXT", "DECIMAL", "POINT", "REF", "INSTANT", "INSTANT" };
        String[] sourceTypes = {
            "boolean",
            "string",
            "decimal",
            "point",
            "spatial_ref",
            "instant",
            "instant",
        };
        String[] keys = { "flag", "text", "exact", "where", "ref", "time", "missing" };
        for (int index = 0; index < keys.length; index++) {
            String id = String.format("00000000-0000-0000-0000-%012d", index + 1);
            var field = fields
                .addObject()
                .put("id", id)
                .put("label", keys[index])
                .put("type", types[index])
                .put("nullable", true);
            switch (types[index]) {
                case "TEXT" -> field.put("maxLength", 512);
                case "DECIMAL" -> field.put("unit", "1");
                case "REF" -> field
                    .putObject("target")
                    .put("kind", "RESOURCE")
                    .put("resourceKind", "SPATIAL_FEATURE");
            }
            mappings
                .addObject()
                .put("fieldId", id)
                .put("sourceKey", keys[index])
                .put("path", keys[index])
                .put("sourceType", sourceTypes[index])
                .put("sourceUnit", "1")
                .put("vclReady", true);
        }
        return root;
    }
}
