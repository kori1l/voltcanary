package com.voltcanary.vcl;

import com.voltcanary.common.events.telemetry.SourcePosition;
import com.voltcanary.common.events.telemetry.TelemetryFieldConstraints;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/** Exact coverage evidence from the telemetry owner. UNKNOWN carries no usable interval. */
public record VclSourceCoverage(
    UUID proofId,
    UUID inputGeneration,
    UUID snapshotId,
    VclSourceCoverageStatus coverage,
    VclCaptureCoverageReason reason,
    String requiredCheckpoint,
    Evidence evidence,
    @com.fasterxml.jackson.annotation.JsonInclude(
        com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL
    )
    @com.fasterxml.jackson.annotation.JsonFormat(
        shape = com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING
    )
    Instant acceptedAt
) {
    public VclSourceCoverage(
        UUID proofId,
        UUID inputGeneration,
        UUID snapshotId,
        VclSourceCoverageStatus coverage,
        VclCaptureCoverageReason reason,
        String requiredCheckpoint,
        Evidence evidence
    ) {
        this(
            proofId,
            inputGeneration,
            snapshotId,
            coverage,
            reason,
            requiredCheckpoint,
            evidence,
            null
        );
    }

    private static final VclParser PARSER = new VclParser();
    public static final int MIN_COMPOSITE_PARTS = 2;
    public static final int MAX_COMPOSITE_PARTS = 64;
    public static final Duration MAX_ATTESTATION_INTERVAL = Duration.ofHours(24);
    private static final int BASE_RESULT_FIELD_COUNT = 7;
    private static final int EXTENDED_RESULT_FIELD_COUNT = 8;
    private static final int BASE_EVIDENCE_FIELD_COUNT = 5;
    private static final int OPTIONAL_FIELD_COUNT = 1;
    private static final int POSITION_FIELD_COUNT = 2;

    public VclSourceCoverage {
        java.util.Objects.requireNonNull(coverage, "Coverage status is required");
        if ((coverage == VclSourceCoverageStatus.UNKNOWN) != (reason != null)) {
            throw new IllegalArgumentException("Coverage reason does not match status");
        }
    }

    public record Position(UUID epoch, String sequence) {}

    public record Evidence(
        UUID proofId,
        UUID inputGeneration,
        Position position,
        @com.fasterxml.jackson.annotation.JsonFormat(
            shape = com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING
        )
        Instant from,
        @com.fasterxml.jackson.annotation.JsonFormat(
            shape = com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING
        )
        Instant until,
        @com.fasterxml.jackson.annotation.JsonInclude(
            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL
        )
        VclSourceEventTimeBasis eventTimeBasis,
        @com.fasterxml.jackson.annotation.JsonInclude(
            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY
        )
        java.util.List<UUID> parts
    ) {
        public Evidence {
            parts = parts == null ? java.util.List.of() : java.util.List.copyOf(parts);
        }

        public Evidence(
            UUID proofId,
            UUID inputGeneration,
            Position position,
            Instant from,
            Instant until
        ) {
            this(proofId, inputGeneration, position, from, until, null, java.util.List.of());
        }
    }

    public boolean qualifiesEventTime() {
        return (
            coverage == VclSourceCoverageStatus.COVERED &&
            acceptedAt != null &&
            evidence != null &&
            evidence.eventTimeBasis() == VclSourceEventTimeBasis.SOURCE_EVENT_TIME_V1
        );
    }

    public String eventTimeDigest() {
        if (!qualifiesEventTime()) throw new VclException("SOURCE_COVERAGE_PROOF_INVALID", "");
        return VclCanonical.sha256(
            String.join(
                "\n",
                VclSourceEventTimeBasis.SOURCE_EVENT_TIME_V1.name(),
                proofId.toString(),
                snapshotId.toString(),
                inputGeneration.toString(),
                requiredCheckpoint,
                acceptedAt.toString(),
                evidence.position().epoch().toString(),
                evidence.position().sequence(),
                evidence.from().toString(),
                evidence.until().toString(),
                String.join(",", evidence.parts().stream().map(UUID::toString).toList())
            )
        );
    }

    public static VclSourceCoverage parse(byte[] bytes) {
        try {
            var json = PARSER.readJson(bytes);
            require(
                json.isObject() &&
                    ((json.size() == BASE_RESULT_FIELD_COUNT && !json.has("acceptedAt")) ||
                        (json.size() == EXTENDED_RESULT_FIELD_COUNT && json.has("acceptedAt")))
            );
            UUID proofId = uuid(json.path("proofId").textValue());
            UUID snapshotId = uuid(json.path("snapshotId").textValue());
            VclSourceCoverageStatus coverage = VclSourceCoverageStatus.fromWire(
                json.path("coverage").textValue()
            );
            if (coverage == VclSourceCoverageStatus.UNKNOWN) {
                VclSourceCoverageReason reason = VclSourceCoverageReason.fromWire(
                    json.path("reason").textValue()
                );
                require(
                    !json.has("acceptedAt") &&
                        reason != null &&
                        json.path("inputGeneration").isNull() &&
                        json.path("requiredCheckpoint").isNull() &&
                        json.path("evidence").isNull()
                );
                return new VclSourceCoverage(
                    proofId,
                    null,
                    snapshotId,
                    VclSourceCoverageStatus.UNKNOWN,
                    VclCaptureCoverageReason.fromOwner(reason),
                    null,
                    null
                );
            }
            require(coverage == VclSourceCoverageStatus.COVERED && json.path("reason").isNull());
            UUID generation = uuid(json.path("inputGeneration").textValue());
            String checkpoint = json.path("requiredCheckpoint").textValue();
            require(VclObservationReadiness.checkpoint(checkpoint) > 0);
            var evidence = json.path("evidence");
            require(
                evidence.isObject() &&
                    evidence.size() ==
                        BASE_EVIDENCE_FIELD_COUNT +
                            (evidence.has("eventTimeBasis") ? OPTIONAL_FIELD_COUNT : 0) +
                            (evidence.has("parts") ? OPTIONAL_FIELD_COUNT : 0) &&
                    proofId.equals(uuid(evidence.path("proofId").textValue())) &&
                    generation.equals(uuid(evidence.path("inputGeneration").textValue()))
            );
            var position = evidence.path("position");
            String sequence = position.path("sequence").textValue();
            require(
                position.isObject() &&
                    position.size() == POSITION_FIELD_COUNT &&
                    sequence != null &&
                    SourcePosition.validSequence(sequence)
            );
            Instant from = Instant.parse(evidence.path("from").textValue());
            Instant until = Instant.parse(evidence.path("until").textValue());
            var parts = new java.util.ArrayList<UUID>();
            if (evidence.has("parts")) {
                var array = evidence.path("parts");
                require(
                    array.isArray() &&
                        array.size() >= MIN_COMPOSITE_PARTS &&
                        array.size() <= MAX_COMPOSITE_PARTS
                );
                for (var item : array) parts.add(uuid(item.textValue()));
                require(!parts.contains(proofId) && Set.copyOf(parts).size() == parts.size());
            }
            require(
                from.isBefore(until) &&
                    from.getNano() % TelemetryFieldConstraints.NANOSECONDS_PER_MICROSECOND == 0 &&
                    until.getNano() % TelemetryFieldConstraints.NANOSECONDS_PER_MICROSECOND == 0 &&
                    java.time.Duration.between(from, until).compareTo(
                        parts.isEmpty() ? MAX_ATTESTATION_INTERVAL : VclCoverageSearch.MAX_INTERVAL
                    ) <= 0
            );
            Instant acceptedAt = json.has("acceptedAt")
                ? Instant.parse(json.path("acceptedAt").textValue())
                : null;
            require(
                acceptedAt == null ||
                    (!acceptedAt.isBefore(until) &&
                        acceptedAt.getNano() %
                            TelemetryFieldConstraints.NANOSECONDS_PER_MICROSECOND ==
                            0 &&
                        acceptedAt.toString().equals(json.path("acceptedAt").textValue()))
            );
            VclSourceEventTimeBasis basis = evidence.has("eventTimeBasis")
                ? VclSourceEventTimeBasis.fromWire(evidence.path("eventTimeBasis").textValue())
                : null;
            require(
                !evidence.has("eventTimeBasis") ||
                    (acceptedAt != null && basis == VclSourceEventTimeBasis.SOURCE_EVENT_TIME_V1)
            );
            require(parts.isEmpty() || basis == VclSourceEventTimeBasis.SOURCE_EVENT_TIME_V1);
            return new VclSourceCoverage(
                proofId,
                generation,
                snapshotId,
                VclSourceCoverageStatus.COVERED,
                null,
                checkpoint,
                new Evidence(
                    proofId,
                    generation,
                    new Position(uuid(position.path("epoch").textValue()), sequence),
                    from,
                    until,
                    basis,
                    parts
                ),
                acceptedAt
            );
        } catch (RuntimeException failure) {
            throw new VclException("OWNER_SNAPSHOT_INVALID", "");
        }
    }

    private static UUID uuid(String text) {
        UUID value = UUID.fromString(text);
        require(value.toString().equals(text));
        return value;
    }

    private static void require(boolean condition) {
        if (!condition) throw new IllegalArgumentException();
    }
}
