package com.voltcanary.telemetry.observation;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.common.events.telemetry.SourceBindingSchemaPin;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclObservationPage;
import com.voltcanary.vcl.VclObservationRead;
import com.voltcanary.vcl.VclObservationReadiness;
import com.voltcanary.vcl.VclObservationTruncationReason;
import com.voltcanary.vcl.VclParser;
import com.voltcanary.vcl.VclSourceFieldType;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Read-only fixed-generation journal prefixes; never supplies upstream completeness or execution authority. */
@Service
@RequiredArgsConstructor
public class ObservationReads {

    private static final int QUERY_TIMEOUT_SECONDS = 2;
    private static final int FIRST_QUERY_PARAMETER = 1;
    private static final long CHECKPOINT_INCREMENT = 1;
    private static final int RANGE_TRUNCATION_PROBE_ROWS = 1;
    private static final int ROW_BYTES = 131072;
    private static final int PAGE_ROW_BYTES = 240000;
    private final JdbcTemplate jdbc;
    private final ObservationReadiness readiness;
    private final ObservationSchemas schemas;
    private final VclParser parser = new VclParser();

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public VclObservationPage read(VclObservationRead request) {
        var current = readiness.read(request.pin());
        if (!current.journalReady()) fail(ObservationFailureCode.SOURCE_CAPTURE_UNAVAILABLE);
        long after = VclObservationReadiness.checkpoint(request.afterCheckpoint());
        long through = VclObservationReadiness.checkpoint(request.throughCheckpoint());
        if (
            !request.inputGeneration().equals(current.inputGeneration()) ||
            after < VclObservationReadiness.checkpoint(current.generationStartCheckpoint()) ||
            through > VclObservationReadiness.checkpoint(current.headCheckpoint())
        ) fail(ObservationFailureCode.OBSERVATION_READ_CONFLICT);
        var pin = request.pin();
        var schemaPin = new SourceBindingSchemaPin(
            pin.bindingId(),
            pin.accountId(),
            pin.deviceId(),
            pin.externalSourceId(),
            pin.schemaRevision(),
            pin.snapshotId(),
            pin.definitionDigest()
        );
        var definition = schemas
            .find(schemaPin)
            .orElseThrow(() ->
                new ObservationCaptureUnavailable(ObservationFailureCode.SOURCE_CAPTURE_UNAVAILABLE)
            );
        var types = new HashMap<String, VclSourceFieldType>();
        boolean ranged = request.eventFrom() != null;
        definition
            .path("fields")
            .forEach(field -> types.put(field.path("id").asText(), fieldType(field.path("type"))));
        var page = jdbc.execute(
            (org.springframework.jdbc.core.ConnectionCallback<VclObservationPage>) connection -> {
                var values = new ArrayList<JsonNode>();
                int bytes = 0;
                boolean byteLimit = false;
                boolean rowLimit = false;
                long checkpoint = after;
                try (
                    var query = connection.prepareStatement(
                        """
                        SELECT o.event_id,o.checkpoint,o.schema_revision,o.snapshot_id,o.occurred_at,o.recorded_at,o.canonical_digest,
                        CASE WHEN OCTET_LENGTH(o.canonical_observation)<=? THEN o.canonical_observation ELSE NULL END AS payload,
                        i.status,i.binding_id,i.account_id,i.device_id,i.input_digest,
                        i.payload_json IS NULL AS receipt_payload_cleared
                        FROM cfg_observation o LEFT JOIN cfg_observation_input i ON i.event_id=o.event_id
                        WHERE o.binding_id=? AND o.input_generation=? AND o.checkpoint>? AND o.checkpoint<=?
                        """ +
                            (ranged ? " AND o.occurred_at>=? AND o.occurred_at<?" : "") +
                            " ORDER BY o.checkpoint LIMIT ?"
                    )
                ) {
                    query.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
                    query.setFetchSize(request.limit());
                    int parameter = FIRST_QUERY_PARAMETER;
                    query.setInt(parameter++, ROW_BYTES);
                    query.setObject(parameter++, pin.bindingId());
                    query.setObject(parameter++, request.inputGeneration());
                    query.setLong(parameter++, after);
                    query.setLong(parameter++, through);
                    if (ranged) {
                        query.setObject(
                            parameter++,
                            Instant.parse(request.eventFrom()).atOffset(java.time.ZoneOffset.UTC)
                        );
                        query.setObject(
                            parameter++,
                            Instant.parse(request.eventUntil()).atOffset(java.time.ZoneOffset.UTC)
                        );
                    }
                    query.setInt(
                        parameter,
                        request.limit() + (ranged ? RANGE_TRUNCATION_PROBE_ROWS : 0)
                    );
                    try (var rows = query.executeQuery()) {
                        while (rows.next()) {
                            if (values.size() == request.limit()) {
                                rowLimit = true;
                                break;
                            }
                            if (
                                rows.getLong("schema_revision") != pin.schemaRevision() ||
                                !pin.snapshotId().equals(rows.getObject("snapshot_id", UUID.class))
                            ) fail(ObservationFailureCode.OBSERVATION_READ_CONFLICT);
                            long next = rows.getLong("checkpoint");
                            if (
                                next <= checkpoint ||
                                next > through ||
                                (!ranged && next != checkpoint + CHECKPOINT_INCREMENT) ||
                                ObservationInputStatus.ACCEPTED !=
                                    inputStatus(rows.getString("status")) ||
                                !pin.bindingId().equals(rows.getObject("binding_id", UUID.class)) ||
                                !pin.accountId().equals(rows.getObject("account_id", UUID.class)) ||
                                !pin.deviceId().equals(rows.getObject("device_id", UUID.class))
                            ) fail(ObservationFailureCode.OBSERVATION_JOURNAL_CORRUPT);
                            String inputDigest = rows.getString("input_digest");
                            if (
                                !rows.getBoolean("receipt_payload_cleared") ||
                                inputDigest == null ||
                                !VclCanonical.isSha256Digest(inputDigest)
                            ) {
                                fail(ObservationFailureCode.OBSERVATION_JOURNAL_CORRUPT);
                            }
                            String payload = rows.getString("payload");
                            if (rows.getString("canonical_digest") == null) fail(
                                ObservationFailureCode.OBSERVATION_INTEGRITY_UNAVAILABLE
                            );
                            if (payload == null) fail(
                                ObservationFailureCode.OBSERVATION_JOURNAL_CORRUPT
                            );
                            if (
                                !VclCanonical.sha256(payload).equals(
                                    rows.getString("canonical_digest")
                                )
                            ) fail(ObservationFailureCode.OBSERVATION_JOURNAL_CORRUPT);
                            var value = parser.readJson(payload.getBytes(StandardCharsets.UTF_8));
                            if (
                                !payload.equals(VclCanonical.encode(value)) ||
                                !rows
                                    .getObject("event_id", UUID.class)
                                    .toString()
                                    .equals(value.path("inputEventId").asText()) ||
                                !Long.toString(rows.getLong("checkpoint")).equals(
                                    value.path("checkpoint").asText()
                                ) ||
                                !rows
                                    .getObject("occurred_at", OffsetDateTime.class)
                                    .toInstant()
                                    .equals(Instant.parse(value.path("eventTime").asText())) ||
                                !rows
                                    .getObject("recorded_at", OffsetDateTime.class)
                                    .toInstant()
                                    .equals(Instant.parse(value.path("recordedAt").asText()))
                            ) fail(ObservationFailureCode.OBSERVATION_JOURNAL_CORRUPT);
                            var found = new HashMap<String, VclSourceFieldType>();
                            value.path("fields").forEach(field -> {
                                if (
                                    found.putIfAbsent(
                                        field.path("fieldId").asText(),
                                        fieldType(field.path("type"))
                                    ) != null
                                ) fail(ObservationFailureCode.OBSERVATION_JOURNAL_CORRUPT);
                            });
                            if (!found.equals(types)) fail(
                                ObservationFailureCode.OBSERVATION_JOURNAL_CORRUPT
                            );
                            int length = payload.getBytes(StandardCharsets.UTF_8).length;
                            if (bytes + length > PAGE_ROW_BYTES) {
                                byteLimit = true;
                                break;
                            }
                            values.add(value);
                            bytes += length;
                            checkpoint = next;
                        }
                    }
                }
                if (ranged) return VclObservationPage.ranged(
                    request,
                    values,
                    byteLimit || rowLimit,
                    byteLimit
                        ? VclObservationTruncationReason.PAGE_BYTES
                        : VclObservationTruncationReason.PAGE_ROWS
                );
                if (checkpoint < through && !byteLimit && values.size() < request.limit()) fail(
                    ObservationFailureCode.OBSERVATION_JOURNAL_CORRUPT
                );
                return VclObservationPage.of(
                    request,
                    values,
                    byteLimit
                        ? VclObservationTruncationReason.PAGE_BYTES
                        : VclObservationTruncationReason.PAGE_ROWS
                );
            }
        );
        if (page == null) fail(ObservationFailureCode.OBSERVATION_JOURNAL_CORRUPT);
        page.requireSchema(definition);
        page.bytes();
        return page;
    }

    private static VclSourceFieldType fieldType(JsonNode value) {
        try {
            return VclSourceFieldType.fromWire(value.textValue());
        } catch (IllegalArgumentException invalid) {
            throw new ObservationCaptureUnavailable(
                ObservationFailureCode.OBSERVATION_JOURNAL_CORRUPT
            );
        }
    }

    private static ObservationInputStatus inputStatus(String value) {
        try {
            return ObservationInputStatus.valueOf(value);
        } catch (IllegalArgumentException | NullPointerException invalid) {
            throw new ObservationCaptureUnavailable(
                ObservationFailureCode.OBSERVATION_JOURNAL_CORRUPT
            );
        }
    }

    private static void fail(ObservationFailureCode code) {
        throw new ObservationCaptureUnavailable(code);
    }
}
