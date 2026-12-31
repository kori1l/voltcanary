package com.voltcanary.telemetry.observation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.events.device.SourceBindingSchemaEvent;
import com.voltcanary.common.events.telemetry.SourceBindingSchemaPin;
import com.voltcanary.vcl.VclParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** Explicit envelope on the new topic. A schema arrival cannot assert current ACL or capture completeness. */
@Component
@RequiredArgsConstructor
public class ObservationSchemaConsumer {

    private static final int MAX_CORRELATION_ID_LENGTH = 160;
    private final ObservationSchemas schemas;
    private final ObservationCaptureProperties properties;
    private final ObjectMapper mapper;
    private final VclParser parser = new VclParser();

    @KafkaListener(
        topics = SourceBindingSchemaEvent.TOPIC,
        groupId = "${spring.kafka.consumer.group-id}-#{@observationCaptureProperties.schemaGroup()}",
        containerFactory = "observationSchemaKafkaListenerContainerFactory",
        autoStartup = "${app.observations.consume-enabled:false}"
    )
    public void consume(String wire) {
        try {
            var root = parser.readJson(wire.getBytes(StandardCharsets.UTF_8));
            fields(
                root,
                Set.of(
                    "eventId",
                    "eventType",
                    "eventVersion",
                    "occurredAt",
                    "correlationId",
                    "producer",
                    "accountId",
                    "payload"
                )
            );
            if (
                !SourceBindingSchemaEvent.EVENT_TYPE.equals(root.path("eventType").textValue()) ||
                !root.path("eventVersion").isIntegralNumber() ||
                root.path("eventVersion").asLong() != SourceBindingSchemaEvent.ENVELOPE_VERSION ||
                !SourceBindingSchemaEvent.PRODUCER.equals(root.path("producer").textValue()) ||
                !root.path("correlationId").isTextual() ||
                root.path("correlationId").textValue().length() > MAX_CORRELATION_ID_LENGTH
            ) {
                invalid();
            }
            var payload = root.path("payload");
            fields(payload, Set.of("pin", "canonicalDefinition", "sourceActive"));
            fields(
                payload.path("pin"),
                Set.of(
                    "bindingId",
                    "accountId",
                    "deviceId",
                    "externalSourceId",
                    "schemaRevision",
                    "snapshotId",
                    "definitionDigest"
                )
            );
            if (
                !payload.path("pin").path("schemaRevision").isIntegralNumber() ||
                !payload.path("sourceActive").isBoolean() ||
                !payload.path("canonicalDefinition").isTextual()
            ) {
                invalid();
            }
            var pin = mapper.treeToValue(payload.path("pin"), SourceBindingSchemaPin.class);
            if (!pin.accountId().toString().equals(root.path("accountId").textValue())) {
                invalid();
            }
            var event = new SourceBindingSchemaEvent(
                UUID.fromString(root.path("eventId").textValue()),
                SourceBindingSchemaEvent.RECORD_VERSION,
                pin,
                payload.path("canonicalDefinition").textValue(),
                payload.path("sourceActive").asBoolean(),
                Instant.parse(root.path("occurredAt").textValue()),
                SourceBindingSchemaEvent.PRODUCER
            );
            if (properties.captures(pin.bindingId())) {
                schemas.apply(event);
            }
        } catch (ObservationCaptureUnavailable failure) {
            throw failure;
        } catch (RuntimeException | IOException failure) {
            throw new ObservationCaptureUnavailable(
                ObservationFailureCode.OBSERVATION_SCHEMA_INVALID,
                failure
            );
        }
    }

    private static void fields(JsonNode node, Set<String> expected) {
        var actual = new HashSet<String>();
        node.fieldNames().forEachRemaining(actual::add);
        if (!node.isObject() || !expected.equals(actual)) {
            invalid();
        }
    }

    private static void invalid() {
        throw new ObservationCaptureUnavailable(ObservationFailureCode.OBSERVATION_SCHEMA_INVALID);
    }
}
