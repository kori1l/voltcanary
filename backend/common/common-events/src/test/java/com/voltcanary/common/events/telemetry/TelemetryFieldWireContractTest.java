package com.voltcanary.common.events.telemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TelemetryFieldWireContractTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void policySelectsExactValuesAndWritesOnlyTextualWireDiscriminators() throws Exception {
        var policy = mapper.readValue(
            """
            {"fields":[
              {"path":"exact","key":"exact","label":"Exact","type":"decimal","unit":"kWh","store":true,"display":true},
              {"path":"where","key":"where","label":"Position","type":"point","unit":"1","store":true,"display":true},
              {"path":"when","key":"when","label":"Time","type":"instant","unit":"1","store":true,"display":true},
              {"path":"enabled","key":"enabled","label":"Enabled","type":"boolean","unit":"","store":true,"display":true}
            ]}
            """,
            TelemetryFieldPolicy.class
        );
        var selected = policy.select(
            Map.of(
                "exact",
                "12345678901234567890.123456789012",
                "where",
                Map.of("longitude", 180, "latitude", -90),
                "when",
                "2026-10-01T00:00:00.123456Z",
                "enabled",
                false
            )
        );
        var fields = ConfiguredFields.values(selected);
        assertThat(fields.get("exact").get("value")).isEqualTo("12345678901234567890.123456789012");
        assertThat(fields.get("exact").get("type")).isEqualTo("decimal");
        assertThat(fields.get("where").get("value")).isEqualTo(
            Map.of("longitude", 180.0, "latitude", -90.0)
        );
        assertThat(fields.get("enabled").get("value")).isEqualTo(false);
        assertThat(
            mapper
                .readTree(mapper.writeValueAsString(policy))
                .path("fields")
                .get(0)
                .path("type")
                .textValue()
        ).isEqualTo("decimal");
        assertThatThrownBy(() ->
            policy.select(Map.of("exact", new BigDecimal("0.1")))
        ).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
            policy.select(
                Map.of(
                    "where",
                    Map.of("longitude", new BigDecimal("180.000000000000000001"), "latitude", 0)
                )
            )
        ).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
            policy.select(Map.of("when", "2026-10-01T00:00:00.123456001Z"))
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "0",
            "true",
            "null",
            "[]",
            "{}",
            "\"NUMBER\"",
            "\"coordinates\"",
            "\"domain-facts\"",
        }
    )
    void policyRejectsMalformedAndOtherDomainTypes(String value) {
        String json =
            "{\"fields\":[{\"path\":\"sensor\",\"key\":\"sensor\",\"label\":\"Sensor\",\"unit\":\"1\",\"type\":" +
            value +
            "}]}";
        assertThatThrownBy(() -> mapper.readValue(json, TelemetryFieldPolicy.class)).isInstanceOf(
            JsonMappingException.class
        );
    }

    @Test
    void valueValidationRetainsWireShapePrecisionUnitsAndNumericBounds() {
        assertThat(valid("number", 1e12, "W")).isTrue();
        assertThat(valid("number", Math.nextUp(1e12), "W")).isFalse();
        assertThat(valid("number", Double.NaN, "W")).isFalse();
        assertThat(valid("number", 0, "boolean")).isFalse();
        assertThat(valid("boolean", false, "")).isTrue();
        assertThat(valid("boolean", "false", "")).isFalse();
        assertThat(valid("decimal", "1.25", "kWh")).isTrue();
        assertThat(valid("decimal", "1.250", "kWh")).isFalse();
        assertThat(valid("decimal", "0.1234567890123", "kWh")).isFalse();
        assertThat(valid("decimal", "123456789012345678901234567890123456789", "kWh")).isFalse();
        assertThat(valid("string", "x".repeat(512), "")).isTrue();
        assertThat(valid("string", "x".repeat(513), "")).isFalse();
        assertThat(valid("string", "line\nbreak", "")).isFalse();
        assertThat(valid("point", Map.of("longitude", 180, "latitude", -90), "1")).isTrue();
        assertThat(valid("point", Map.of("longitude", 180, "latitude", -90), "m")).isFalse();
        assertThat(valid("spatial_ref", "00000000-0000-0000-0000-000000000001", "1")).isTrue();
        assertThat(valid("instant", "2026-10-01T00:00:00Z", "1")).isTrue();
        assertThat(valid("instant", "2026-10-01T00:00:00.000Z", "1")).isFalse();
        assertThat(valid(TelemetryFieldType.NUMBER, 0, "W")).isFalse();
        assertThat(valid("coordinates", Map.of("longitude", 0, "latitude", 0), "1")).isFalse();
    }

    private static boolean valid(Object type, Object value, String unit) {
        return ConfiguredFields.valid(
            Map.of(
                "configuredFields",
                Map.of(
                    "sensor",
                    Map.of(
                        "type",
                        type,
                        "value",
                        value,
                        "unit",
                        unit,
                        "label",
                        "Sensor",
                        "display",
                        true
                    )
                )
            )
        );
    }
}
