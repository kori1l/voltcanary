package com.voltcanary.common.events.device;

import com.voltcanary.common.events.EventEnvelope;
import com.voltcanary.common.events.telemetry.SourceBindingSchemaPin;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Sanitized source journal publication; no adapter credentials, raw configuration or runtime readiness. */
public record SourceBindingSchemaEvent(
    UUID eventId,
    String eventVersion,
    SourceBindingSchemaPin pin,
    String canonicalDefinition,
    boolean sourceActive,
    Instant occurredAt,
    String producer
) {
    public static final String TOPIC = "source.binding-schema.v1";
    public static final String EVENT_TYPE = "SourceBindingSchemaPublished";
    public static final int ENVELOPE_VERSION = 1;
    public static final String RECORD_VERSION = "v1";
    public static final String PRODUCER = "device-service";
    private static final int MAX_DEFINITION_CHARACTERS = 262_144;

    public SourceBindingSchemaEvent {
        Objects.requireNonNull(eventId);
        Objects.requireNonNull(pin);
        Objects.requireNonNull(occurredAt);
        if (
            !RECORD_VERSION.equals(eventVersion) ||
            !PRODUCER.equals(producer) ||
            canonicalDefinition == null ||
            canonicalDefinition.length() > MAX_DEFINITION_CHARACTERS
        ) {
            throw new IllegalArgumentException("Invalid binding schema publication");
        }
    }

    public record Payload(
        SourceBindingSchemaPin pin,
        String canonicalDefinition,
        boolean sourceActive
    ) {}

    /** New topic wire shape uses the shared explicit envelope; existing raw/runtime topics stay compatible. */
    public EventEnvelope<Payload> envelope() {
        return new EventEnvelope<>(
            eventId,
            EVENT_TYPE,
            ENVELOPE_VERSION,
            occurredAt,
            eventId.toString(),
            producer,
            pin.accountId(),
            new Payload(pin, canonicalDefinition, sourceActive)
        );
    }

    @Override
    public String toString() {
        return "SourceBindingSchemaEvent[eventId=" + eventId + ", pin=" + pin + "]";
    }
}
