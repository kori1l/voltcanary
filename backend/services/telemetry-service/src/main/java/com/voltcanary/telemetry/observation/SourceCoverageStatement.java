package com.voltcanary.telemetry.observation;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.common.events.telemetry.SourcePosition;
import com.voltcanary.vcl.VclObservationReadiness;
import com.voltcanary.vcl.VclParser;
import com.voltcanary.vcl.VclSourceEventTimeBasis;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.UUID;

/** Exact wire form of a completeness statement: which journal it describes and what it claims. */
public record SourceCoverageStatement(
    VclObservationReadiness.Pin pin,
    SourceCoverageAttestations.Proof proof
) {
    private static final int MAX_BYTES = 8_192;
    private static final int BASE_FIELD_COUNT = 7;
    private static final int EXTENDED_FIELD_COUNT = 8;
    private static final String EVENT_TIME_BASIS = "eventTimeBasis";

    /** @throws IllegalArgumentException when a field is missing, unknown or malformed */
    public static SourceCoverageStatement parse(byte[] body) {
        if (body.length > MAX_BYTES) {
            throw new IllegalArgumentException("Statement is too long");
        }
        JsonNode json = new VclParser().readJson(body);
        boolean extended =
            json.size() == EXTENDED_FIELD_COUNT && json.path(EVENT_TIME_BASIS).isTextual();
        boolean base = json.size() == BASE_FIELD_COUNT && !json.has(EVENT_TIME_BASIS);
        if (!json.isObject() || !(base || extended)) {
            throw new IllegalArgumentException("Statement fields differ from the contract");
        }
        try {
            return new SourceCoverageStatement(
                VclObservationReadiness.parsePin(
                    json.path("pin").toString().getBytes(StandardCharsets.UTF_8)
                ),
                proof(json, extended)
            );
        } catch (DateTimeException invalid) {
            throw new IllegalArgumentException("Statement interval is malformed", invalid);
        }
    }

    private static SourceCoverageAttestations.Proof proof(JsonNode json, boolean extended) {
        return new SourceCoverageAttestations.Proof(
            UUID.fromString(json.path("proofId").asText()),
            UUID.fromString(json.path("inputGeneration").asText()),
            new SourcePosition(
                UUID.fromString(json.path("producerEpoch").asText()),
                json.path("throughSequence").textValue()
            ),
            Instant.parse(json.path("from").asText()),
            Instant.parse(json.path("until").asText()),
            extended
                ? VclSourceEventTimeBasis.fromWire(json.path(EVENT_TIME_BASIS).textValue())
                : null
        );
    }
}
