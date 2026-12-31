package com.voltcanary.vcl;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.common.events.JsonIntegerRange;
import com.voltcanary.common.events.telemetry.SourceBindingSchemaPin;
import com.voltcanary.common.events.telemetry.TelemetryFieldConstraints;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/** Local journal state only. This closed profile cannot attest upstream completeness or evaluator readiness. */
public record VclObservationReadiness(
    Pin pin,
    String profile,
    VclJournalState state,
    UUID inputGeneration,
    String generationStartCheckpoint,
    String headCheckpoint,
    Instant generationStartedAt,
    boolean journalReady,
    boolean negativeEvidenceReady,
    boolean ruleExecutionReady,
    VclJournalCoverage transitionCoverage,
    VclJournalCoverage deletionCoverage,
    VclJournalTimeProvenance eventTimeProvenance,
    Long maximumGapUs
) {
    public record Pin(
        UUID bindingId,
        UUID accountId,
        UUID deviceId,
        String externalSourceId,
        long schemaRevision,
        UUID snapshotId,
        String definitionDigest
    ) {
        public Pin {
            Objects.requireNonNull(bindingId);
            Objects.requireNonNull(accountId);
            Objects.requireNonNull(deviceId);
            Objects.requireNonNull(snapshotId);
            if (
                externalSourceId == null ||
                externalSourceId.isBlank() ||
                externalSourceId.length() > SourceBindingSchemaPin.MAX_EXTERNAL_SOURCE_ID_LENGTH ||
                schemaRevision < SourceBindingSchemaPin.MIN_SCHEMA_REVISION ||
                schemaRevision > JsonIntegerRange.MAX_SAFE_INTEGER ||
                definitionDigest == null ||
                !VclCanonical.isSha256Digest(definitionDigest)
            ) {
                throw new IllegalArgumentException();
            }
        }
    }

    private static final int MAX_CHECKPOINT_DIGITS = Long.toString(Long.MAX_VALUE).length();
    private static final Pattern CHECKPOINT_TEXT = Pattern.compile(
        "0|[1-9][0-9]{0," + (MAX_CHECKPOINT_DIGITS - 1) + "}"
    );
    private static final VclParser PARSER = new VclParser();

    public VclObservationReadiness {
        Objects.requireNonNull(pin);
        if (
            !VclObservationProfile.VERSION.equals(profile) ||
            state == null ||
            journalReady != (state == VclJournalState.READY) ||
            negativeEvidenceReady ||
            ruleExecutionReady ||
            maximumGapUs != null ||
            transitionCoverage != VclJournalCoverage.UNKNOWN ||
            deletionCoverage != VclJournalCoverage.UNKNOWN ||
            eventTimeProvenance != VclJournalTimeProvenance.UNQUALIFIED
        ) {
            throw new IllegalArgumentException();
        }
        boolean absent =
            inputGeneration == null &&
            generationStartCheckpoint == null &&
            headCheckpoint == null &&
            generationStartedAt == null;
        if (absent) {
            if (journalReady) {
                throw new IllegalArgumentException();
            }
        } else {
            if (
                inputGeneration == null ||
                inputGeneration.equals(pin.snapshotId()) ||
                inputGeneration.equals(pin.bindingId()) ||
                generationStartedAt == null ||
                checkpoint(generationStartCheckpoint) > checkpoint(headCheckpoint) ||
                generationStartedAt.getNano() %
                    TelemetryFieldConstraints.NANOSECONDS_PER_MICROSECOND !=
                    0 ||
                generationStartedAt.atOffset(ZoneOffset.UTC).getYear() <
                    TelemetryFieldConstraints.MIN_INSTANT_YEAR ||
                generationStartedAt.atOffset(ZoneOffset.UTC).getYear() >
                    TelemetryFieldConstraints.MAX_INSTANT_YEAR ||
                Set.of(VclJournalState.DISABLED, VclJournalState.SCHEMA_PENDING).contains(state) ||
                (journalReady &&
                    checkpoint(generationStartCheckpoint) == checkpoint(headCheckpoint))
            ) {
                throw new IllegalArgumentException();
            }
        }
    }

    public static VclObservationReadiness absent(Pin pin, VclJournalState state) {
        return new VclObservationReadiness(
            pin,
            VclObservationProfile.VERSION,
            state,
            null,
            null,
            null,
            null,
            false,
            false,
            false,
            VclJournalCoverage.UNKNOWN,
            VclJournalCoverage.UNKNOWN,
            VclJournalTimeProvenance.UNQUALIFIED,
            null
        );
    }

    public static Pin parsePin(byte[] bytes) {
        try {
            return pin(PARSER.readJson(bytes));
        } catch (RuntimeException failure) {
            throw new VclException("OWNER_SNAPSHOT_INVALID", "");
        }
    }

    public static VclObservationReadiness parse(byte[] bytes) {
        try {
            var value = PARSER.readJson(bytes);
            fields(
                value,
                Set.of(
                    "pin",
                    "profile",
                    "state",
                    "inputGeneration",
                    "generationStartCheckpoint",
                    "headCheckpoint",
                    "generationStartedAt",
                    "journalReady",
                    "negativeEvidenceReady",
                    "ruleExecutionReady",
                    "transitionCoverage",
                    "deletionCoverage",
                    "eventTimeProvenance",
                    "maximumGapUs"
                )
            );
            if (
                !value.path("journalReady").isBoolean() ||
                !value.path("negativeEvidenceReady").isBoolean() ||
                !value.path("ruleExecutionReady").isBoolean() ||
                !value.path("maximumGapUs").isNull()
            ) {
                throw new IllegalArgumentException();
            }
            String started = nullable(value.path("generationStartedAt"));
            Instant at = started == null ? null : Instant.parse(started);
            if (at != null && !at.toString().equals(started)) {
                throw new IllegalArgumentException();
            }
            return new VclObservationReadiness(
                pin(value.path("pin")),
                value.path("profile").textValue(),
                VclJournalState.fromWire(value.path("state").textValue()),
                value.path("inputGeneration").isNull() ? null : uuid(value.path("inputGeneration")),
                nullable(value.path("generationStartCheckpoint")),
                nullable(value.path("headCheckpoint")),
                at,
                value.path("journalReady").booleanValue(),
                value.path("negativeEvidenceReady").booleanValue(),
                value.path("ruleExecutionReady").booleanValue(),
                VclJournalCoverage.fromWire(value.path("transitionCoverage").textValue()),
                VclJournalCoverage.fromWire(value.path("deletionCoverage").textValue()),
                VclJournalTimeProvenance.fromWire(value.path("eventTimeProvenance").textValue()),
                null
            );
        } catch (RuntimeException failure) {
            throw new VclException("OWNER_SNAPSHOT_INVALID", "");
        }
    }

    private static Pin pin(JsonNode value) {
        fields(
            value,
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
            !value.path("schemaRevision").isIntegralNumber() ||
            !value.path("schemaRevision").canConvertToLong()
        ) {
            throw new IllegalArgumentException();
        }
        return new Pin(
            uuid(value.path("bindingId")),
            uuid(value.path("accountId")),
            uuid(value.path("deviceId")),
            value.path("externalSourceId").textValue(),
            value.path("schemaRevision").longValue(),
            uuid(value.path("snapshotId")),
            value.path("definitionDigest").textValue()
        );
    }

    public static long checkpoint(String value) {
        if (value == null || !CHECKPOINT_TEXT.matcher(value).matches()) {
            throw new IllegalArgumentException();
        }
        return Long.parseLong(value);
    }

    private static String nullable(JsonNode value) {
        if (value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            throw new IllegalArgumentException();
        }
        return value.textValue();
    }

    private static UUID uuid(JsonNode value) {
        if (!value.isTextual()) {
            throw new IllegalArgumentException();
        }
        UUID id = UUID.fromString(value.textValue());
        if (!id.toString().equals(value.textValue())) {
            throw new IllegalArgumentException();
        }
        return id;
    }

    private static void fields(JsonNode node, Set<String> expected) {
        var actual = new HashSet<String>();
        node.fieldNames().forEachRemaining(actual::add);
        if (!node.isObject() || !actual.equals(expected)) {
            throw new IllegalArgumentException();
        }
    }

    @Override
    public String toString() {
        return "VclObservationReadiness[bindingId=" + pin.bindingId() + ", state=" + state + "]";
    }
}
