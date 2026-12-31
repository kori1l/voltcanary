package com.voltcanary.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.ingestion.adapter.mqtt.MqttPayloadMapper;
import com.voltcanary.ingestion.adapter.mqtt.MqttPayloadMappingException;
import com.voltcanary.ingestion.canonical.ProtocolType;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MqttPayloadMapperTest {

    @ParameterizedTest
    @ValueSource(strings = { "null", "{}", "{\"power\":1,\"power\":2}", "{\"power\":1}} {" })
    void rejectsAmbiguousOrMissingMetrics(String metrics) {
        var mapper = new MqttPayloadMapper(new ObjectMapper(), Clock.systemUTC());
        var payload = """
        {"timestamp":"2026-05-19T12:30:00Z","metrics":%s}
        """.formatted(metrics);
        assertThatThrownBy(() ->
            mapper.map("fixture", payload.getBytes(StandardCharsets.UTF_8))
        ).isInstanceOf(MqttPayloadMappingException.class);
    }

    @Test
    void mapsPayloadToIncomingMessage() {
        String payload = """
        {
          "timestamp": "2026-05-19T12:30:00Z",
          "metrics": {
            "activePowerW": 120.5,
            "voltageV": 230.2
          }
        }
        """;

        var message = new MqttPayloadMapper(new ObjectMapper(), Clock.systemUTC()).map(
            "sim-fridge-001",
            payload.getBytes(StandardCharsets.UTF_8)
        );

        assertThat(message.sourceId()).isEqualTo("sim-fridge-001");
        assertThat(message.origin().protocol()).isEqualTo(ProtocolType.MQTT);
        assertThat(message.metrics()).containsEntry("activePowerW", 120.5);
    }
}
