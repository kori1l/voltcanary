package com.voltcanary.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import com.voltcanary.ingestion.adapter.mqtt.MqttTopicResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MqttTopicResolverTest {

    private final MqttTopicResolver resolver = new MqttTopicResolver();

    @Test
    void extractsSourceId() {
        assertThat(resolver.sourceId("voltcanary/sources/sim-fridge-001/telemetry")).contains(
            "sim-fridge-001"
        );
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "voltcanary/devices/sim-fridge-001/telemetry",
            "voltcanary/sources/sim-fridge-001/telemetry/",
            "voltcanary/sources/ sim-fridge-001/telemetry",
            "voltcanary/sources/sim-fridge-001 /telemetry",
            "voltcanary/sources/+/telemetry",
            "voltcanary/sources//telemetry",
        }
    )
    void rejectsUnsupportedTopic(String topic) {
        assertThat(resolver.sourceId(topic)).isEmpty();
    }
}
