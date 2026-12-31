package com.voltcanary.telemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.events.telemetry.TelemetryFieldType;
import com.voltcanary.telemetry.domain.TelemetryReading;
import com.voltcanary.telemetry.repository.TelemetryReadingRepository;
import com.voltcanary.telemetry.service.TelemetryFieldReads;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TelemetryFieldValueContractTest {

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void exactConfiguredDecimalSurvivesActualOwnerReadWithoutDoubleConversion() throws Exception {
        String decimal = "12345678901234567890.123456789012";
        var metrics = Map.of(
            "configuredFields",
            Map.of(
                "exact",
                Map.of(
                    "type",
                    "decimal",
                    "value",
                    decimal,
                    "label",
                    "Exact",
                    "unit",
                    "kWh",
                    "display",
                    true
                )
            )
        );
        var device = UUID.randomUUID();
        var at = Instant.parse("2026-10-01T00:00:00Z");
        var repository = mock(TelemetryReadingRepository.class);
        when(repository.findTop100ByDeviceIdOrderByRecordedAtDesc(device)).thenReturn(
            List.of(
                new TelemetryReading(
                    UUID.randomUUID(),
                    device,
                    "source",
                    at,
                    at,
                    mapper.writeValueAsString(metrics)
                )
            )
        );
        var field = new TelemetryFieldReads(repository, mapper).latest(device, "source").getFirst();
        assertThat(field.type()).isEqualTo(TelemetryFieldType.DECIMAL);
        assertThat(field.value()).isEqualTo(decimal);
        var wire = mapper.valueToTree(field);
        assertThat(wire.path("type").asText()).isEqualTo("decimal");
        assertThat(wire.path("value").isTextual()).isTrue();
        assertThat(wire.path("value").asText()).isEqualTo(decimal);
    }

    @ParameterizedTest
    @ValueSource(
        strings = { "number", "boolean", "string", "decimal", "point", "spatial_ref", "instant" }
    )
    void declaredFieldVocabularyRetainsAllSevenWireTypes(String wire) throws Exception {
        var field = mapper.readValue(
            "{\"type\":\"" + wire + "\"}",
            TelemetryFieldReads.Field.class
        );
        assertThat(mapper.valueToTree(field).path("type").asText()).isEqualTo(wire);
    }

    @ParameterizedTest
    @ValueSource(strings = { "0", "true", "null", "\"0\"", "\"NUMBER\"", "\"coordinates\"" })
    void ordinalsAndCapabilityOnlyTypesDoNotBecomeOwnerFieldTypes(String value) {
        assertThatThrownBy(() ->
            mapper.readValue("{\"type\":" + value + "}", TelemetryFieldReads.Field.class)
        ).isInstanceOf(JsonMappingException.class);
    }
}
