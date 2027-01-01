package com.voltcanary.telemetry.observation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.common.events.EventEnvelope;
import com.voltcanary.common.events.telemetry.SourceBindingSchemaPin;
import com.voltcanary.common.events.telemetry.TelemetryFieldConstraints;
import com.voltcanary.common.events.telemetry.TelemetryReceivedEvent;
import com.voltcanary.common.web.JdbcDeviceFence;
import com.voltcanary.telemetry.producer.TelemetryOutboxService;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclJournalCoverage;
import com.voltcanary.vcl.VclJournalTimeProvenance;
import com.voltcanary.vcl.VclObservationProfile;
import com.voltcanary.vcl.VclParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.jdbc.DatabaseDriver;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Dense immutable event journal, independent of latest measurements and timestamp coalescing. */
@Service
@RequiredArgsConstructor
public class ObservationCapture {

    private static final int MAX_INPUT_BYTES = 1_048_576;
    private static final long CHECKPOINT_INCREMENT = 1;
    private static final int ACCEPTED_EVENT_VERSION = 1;
    private static final int FIRST_RESULT_COLUMN = 1;
    private static final String EXPECTED_INPUT_PRODUCER = "ingestion-service";
    private static final String ACCEPTED_EVENT_PRODUCER = "telemetry-service";
    private static final String ACCEPTED_EVENT_TYPE = "ObservationAccepted";
    private static final String OUTBOX_KEY_PREFIX = "observations:";

    private record StoredInput(String digest, ObservationInputStatus status) {}

    public static final String TOPIC = "telemetry.observations.accepted.v1";

    public enum Outcome {
        SKIPPED,
        PENDING,
        ACCEPTED,
        REPLAY,
        DELETED,
    }

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final ObservationSchemas schemas;
    private final ObservationCaptureProperties properties;
    private final TelemetryOutboxService outbox;
    private final JdbcDeviceFence fence;
    private final ObservationGenerations generations;

    @Transactional
    public Outcome capture(TelemetryReceivedEvent event) {
        if (
            event == null ||
            event.bindingSchemaPin() == null ||
            !properties.captures(event.bindingSchemaPin().bindingId())
        ) {
            return Outcome.SKIPPED;
        }
        try {
            return capture(event, mapper.writeValueAsString(event));
        } catch (ObservationCaptureUnavailable failure) {
            throw failure;
        } catch (RuntimeException | IOException failure) {
            throw new ObservationCaptureUnavailable(
                ObservationFailureCode.OBSERVATION_STORAGE_UNAVAILABLE,
                failure
            );
        }
    }

    @Transactional
    public Outcome retry(UUID eventId) {
        var inputs = jdbc.queryForList(
            "SELECT payload_json FROM cfg_observation_input WHERE event_id=? AND status=?",
            String.class,
            eventId,
            ObservationInputStatus.PENDING.name()
        );
        if (inputs.isEmpty()) {
            return Outcome.REPLAY;
        }
        try {
            return capture(
                mapper.readValue(inputs.getFirst(), TelemetryReceivedEvent.class),
                inputs.getFirst()
            );
        } catch (ObservationCaptureUnavailable failure) {
            throw failure;
        } catch (RuntimeException | IOException failure) {
            throw new ObservationCaptureUnavailable(
                ObservationFailureCode.OBSERVATION_STORAGE_UNAVAILABLE,
                failure
            );
        }
    }

    private Outcome capture(TelemetryReceivedEvent event, String wire) {
        var pin = event.bindingSchemaPin();
        if (pin == null || !properties.captures(pin.bindingId())) {
            return Outcome.SKIPPED;
        }
        requireInput(event, pin, wire);
        if (!fence.writable(event.deviceId())) {
            return Outcome.DELETED;
        }
        String inputDigest = VclCanonical.sha256(wire);
        var existing = jdbc.query(
            "SELECT input_digest,status FROM cfg_observation_input WHERE event_id=?",
            (row, index) ->
                new StoredInput(
                    row.getString("input_digest"),
                    ObservationInputStatus.valueOf(row.getString("status"))
                ),
            event.eventId()
        );
        if (!existing.isEmpty()) {
            if (!inputDigest.equals(existing.getFirst().digest())) {
                throw new ObservationCaptureUnavailable(
                    ObservationFailureCode.OBSERVATION_EVENT_CONFLICT
                );
            }
            if (existing.getFirst().status() == ObservationInputStatus.ACCEPTED) {
                return Outcome.REPLAY;
            }
        }
        var schema = schemas.find(pin);
        if (schema.isEmpty()) {
            if (!existing.isEmpty()) {
                return Outcome.PENDING;
            }
            requirePendingCapacity(pin);
            insertInput(event, inputDigest, ObservationInputStatus.PENDING, wire);
            return Outcome.PENDING;
        }
        var fields = ObservationProjection.project(event, schema.get());
        Long head = jdbc.queryForObject(
            "SELECT head_checkpoint FROM cfg_observation_stream WHERE binding_id=? FOR UPDATE",
            Long.class,
            pin.bindingId()
        );
        if (head >= properties.getObservationLimit()) {
            throw new ObservationCaptureUnavailable(
                ObservationFailureCode.OBSERVATION_CAPACITY_REACHED
            );
        }
        long checkpoint = Math.addExact(head, CHECKPOINT_INCREMENT);
        var recordedAt = now();
        var generation = generations.begin(pin, head, recordedAt);
        var value = observation(event, fields, generation.id(), recordedAt, checkpoint);
        // Values retain pinned source types; legacy numeric-to-exact conversion is never inferred.
        String canonical = VclCanonical.encode(value);
        if (existing.isEmpty()) {
            insertInput(event, inputDigest, ObservationInputStatus.ACCEPTED, null);
        } else {
            jdbc.update(
                "UPDATE cfg_observation_input SET status=?,payload_json=NULL WHERE event_id=?",
                ObservationInputStatus.ACCEPTED.name(),
                event.eventId()
            );
        }
        append(event, generation.id(), checkpoint, recordedAt, canonical);
        var envelope = new EventEnvelope<>(
            event.eventId(),
            ACCEPTED_EVENT_TYPE,
            ACCEPTED_EVENT_VERSION,
            event.timestamp(),
            event.correlationId() == null ? event.eventId().toString() : event.correlationId(),
            ACCEPTED_EVENT_PRODUCER,
            event.accountId(),
            value
        );
        outbox.enqueue(
            OUTBOX_KEY_PREFIX + event.eventId(),
            TOPIC,
            pin.bindingId().toString(),
            envelope
        );
        return Outcome.ACCEPTED;
    }

    private void requireInput(
        TelemetryReceivedEvent event,
        SourceBindingSchemaPin pin,
        String wire
    ) {
        if (
            event.eventId() == null ||
            !pin.accountId().equals(event.accountId()) ||
            !pin.deviceId().equals(event.deviceId()) ||
            !pin.externalSourceId().equals(event.sourceId()) ||
            event.timestamp() == null ||
            event.receivedAt() == null ||
            !event.timestamp().equals(event.occurredAt()) ||
            !EXPECTED_INPUT_PRODUCER.equals(event.producer()) ||
            wire.getBytes(StandardCharsets.UTF_8).length > MAX_INPUT_BYTES ||
            event.timestamp().getNano() % TelemetryFieldConstraints.NANOSECONDS_PER_MICROSECOND != 0
        ) {
            throw new ObservationCaptureUnavailable(
                ObservationFailureCode.OBSERVATION_INPUT_INVALID
            );
        }
    }

    /** Device fences serialize a source's count; the limit is deliberately per binding. */
    private void requirePendingCapacity(SourceBindingSchemaPin pin) {
        if (
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM cfg_observation_input WHERE binding_id=? AND status=?",
                Integer.class,
                pin.bindingId(),
                ObservationInputStatus.PENDING.name()
            ) >= properties.getPendingLimit()
        ) {
            throw new ObservationCaptureUnavailable(
                ObservationFailureCode.OBSERVATION_PENDING_QUOTA
            );
        }
    }

    private ObjectNode observation(
        TelemetryReceivedEvent event,
        JsonNode fields,
        UUID generation,
        Instant recordedAt,
        long checkpoint
    ) {
        var value = mapper
            .createObjectNode()
            .put("profile", VclObservationProfile.VERSION)
            .put("inputEventId", event.eventId().toString())
            .put("inputGeneration", generation.toString())
            .put("eventTime", event.timestamp().toString())
            .put("receivedAt", event.receivedAt().toString())
            .put("recordedAt", recordedAt.toString())
            .put("checkpoint", Long.toString(checkpoint))
            .put("upstreamCoverage", VclJournalCoverage.UNKNOWN.name())
            .put("eventTimeProvenance", VclJournalTimeProvenance.UNQUALIFIED.name())
            .put("negativeEvidenceReady", false)
            .put("ruleExecutionReady", false);
        value.set("bindingSchemaPin", mapper.valueToTree(event.bindingSchemaPin()));
        value.set("fields", fields);
        try {
            new VclParser().readJson(mapper.writeValueAsBytes(value));
        } catch (IOException | RuntimeException invalid) {
            throw new ObservationCaptureUnavailable(
                ObservationFailureCode.OBSERVATION_VALUE_INVALID,
                invalid
            );
        }
        return value;
    }

    /** Writes the journal row and moves the head that the caller has locked. */
    private void append(
        TelemetryReceivedEvent event,
        UUID generation,
        long checkpoint,
        Instant recordedAt,
        String canonical
    ) {
        var pin = event.bindingSchemaPin();
        var position = event.sourcePosition();
        if (position != null) {
            SourcePositionProgress.record(
                jdbc,
                pin.bindingId(),
                generation,
                pin.snapshotId(),
                position
            );
        }
        jdbc.update(
            """
            INSERT INTO cfg_observation(event_id,binding_id,checkpoint,schema_revision,snapshot_id,occurred_at,recorded_at,
                canonical_observation,input_generation,canonical_digest,producer_epoch,producer_sequence)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?)
            """,
            event.eventId(),
            pin.bindingId(),
            checkpoint,
            pin.schemaRevision(),
            pin.snapshotId(),
            Timestamp.from(event.timestamp()),
            Timestamp.from(recordedAt),
            canonical,
            generation,
            VclCanonical.sha256(canonical),
            position == null ? null : position.epoch(),
            position == null ? null : position.ordinal()
        );
        jdbc.update(
            "UPDATE cfg_observation_stream SET head_checkpoint=? WHERE binding_id=?",
            checkpoint,
            pin.bindingId()
        );
    }

    private void insertInput(
        TelemetryReceivedEvent event,
        String digest,
        ObservationInputStatus status,
        String payload
    ) {
        var now = Timestamp.from(now());
        jdbc.update(
            "INSERT INTO cfg_observation_input(event_id,binding_id,account_id,device_id,input_digest,status,payload_json,created_at,retry_after) VALUES(?,?,?,?,?,?,?,?,?)",
            event.eventId(),
            event.bindingSchemaPin().bindingId(),
            event.accountId(),
            event.deviceId(),
            digest,
            status.name(),
            payload,
            now,
            now
        );
    }

    private Instant now() {
        return jdbc.execute(
            (ConnectionCallback<Instant>) connection -> {
                boolean h2 =
                    DatabaseDriver.fromProductName(
                        connection.getMetaData().getDatabaseProductName()
                    ) == DatabaseDriver.H2;
                try (
                    var statement = connection.createStatement();
                    var rows = statement.executeQuery(
                        h2
                            ? "SELECT EXECUTING_STATEMENT_START FROM INFORMATION_SCHEMA.SESSIONS WHERE SESSION_ID=SESSION_ID()"
                            : "SELECT clock_timestamp()"
                    )
                ) {
                    rows.next();
                    return rows
                        .getObject(FIRST_RESULT_COLUMN, OffsetDateTime.class)
                        .toInstant()
                        .truncatedTo(ChronoUnit.MICROS);
                }
            }
        );
    }
}
