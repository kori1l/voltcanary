package com.voltcanary.ingestion.adapter.mqtt;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.ingestion.canonical.IncomingTelemetryMessage;
import com.voltcanary.ingestion.canonical.TelemetryOrigin;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class MqttPayloadMapper {

    private final ObjectMapper objectMapper;
    private final Clock clock;

    public IncomingTelemetryMessage map(String sourceId, byte[] payload) {
        return map(sourceId, null, payload);
    }

    public IncomingTelemetryMessage map(String sourceId, String topic, byte[] payload) {
        return map(sourceId, topic, payload, null);
    }

    IncomingTelemetryMessage map(
        String sourceId,
        String topic,
        byte[] payload,
        java.util.UUID accountId
    ) {
        try {
            var rawPayload = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(payload));
            JsonNode root = objectMapper
                .readerFor(JsonNode.class)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
                .readValue(rawPayload.toString());
            if (!root.path("metrics").isObject() || root.path("metrics").isEmpty()) {
                throw new IllegalArgumentException("metrics");
            }
            Instant timestamp = Instant.parse(root.path("timestamp").asText());
            Map<String, Object> metrics = objectMapper.convertValue(
                root.path("metrics"),
                new TypeReference<>() {}
            );
            return new IncomingTelemetryMessage(
                sourceId,
                null,
                accountId,
                timestamp,
                clock.instant(),
                metrics,
                TelemetryOrigin.mqtt(topic),
                null,
                false
            );
        } catch (Exception exception) {
            throw new MqttPayloadMappingException("Invalid MQTT telemetry payload", exception);
        }
    }
}
