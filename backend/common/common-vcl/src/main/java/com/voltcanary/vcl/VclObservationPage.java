package com.voltcanary.vcl;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.common.events.telemetry.ConfiguredFields;
import com.voltcanary.common.events.telemetry.TelemetryFieldConstraints;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** A bounded exact captured prefix, not upstream completeness, an absence proof or evaluator readiness. */
public record VclObservationPage(
    String profile,
    VclObservationRead request,
    String nextCheckpoint,
    boolean hasMore,
    VclObservationTruncationReason truncationReason,
    List<JsonNode> observations,
    VclJournalCoverage upstreamCoverage,
    VclJournalTimeProvenance eventTimeProvenance,
    boolean negativeEvidenceReady,
    boolean ruleExecutionReady
) {
    public static final String PROFILE = "accepted-observation-page-1";
    public static final int MAX_BYTES = 262144;
    private static final int MAX_FIELD_TEXT_CODE_POINTS = 512;
    private static final long CHECKPOINT_INCREMENT = 1;
    private static final VclParser PARSER = new VclParser();
    private static final VclUnits UNITS = VclUnits.standard();

    public VclObservationPage {
        if (
            !PROFILE.equals(profile) ||
            request == null ||
            observations == null ||
            observations.size() > request.limit() ||
            upstreamCoverage != VclJournalCoverage.UNKNOWN ||
            eventTimeProvenance != VclJournalTimeProvenance.UNQUALIFIED ||
            negativeEvidenceReady ||
            ruleExecutionReady
        ) {
            invalid();
        }
        observations = observations
            .stream()
            .map(JsonNode::deepCopy)
            .map(value -> (JsonNode) value)
            .toList();
        long checkpoint = VclObservationReadiness.checkpoint(request.afterCheckpoint());
        long through = VclObservationReadiness.checkpoint(request.throughCheckpoint());
        boolean ranged = request.eventFrom() != null;
        Instant from = ranged ? Instant.parse(request.eventFrom()) : null;
        Instant until = ranged ? Instant.parse(request.eventUntil()) : null;
        var ids = new HashSet<UUID>();
        for (var value : observations) {
            validateObservation(value, request);
            long next = VclObservationReadiness.checkpoint(value.path("checkpoint").textValue());
            if (
                !ids.add(uuid(value.path("inputEventId"))) ||
                next <= checkpoint ||
                next > through ||
                (!ranged && next != checkpoint + CHECKPOINT_INCREMENT)
            ) {
                invalid();
            }
            if (ranged) {
                var at = Instant.parse(value.path("eventTime").textValue());
                if (at.isBefore(from) || !at.isBefore(until)) {
                    invalid();
                }
            }
            checkpoint = next;
        }
        if (
            checkpoint != VclObservationReadiness.checkpoint(nextCheckpoint) ||
            (!ranged && hasMore != checkpoint < through) ||
            (hasMore && checkpoint >= through) ||
            (hasMore && observations.isEmpty()) ||
            (!hasMore && truncationReason != null) ||
            (hasMore && truncationReason == null) ||
            (hasMore &&
                truncationReason == VclObservationTruncationReason.PAGE_ROWS &&
                observations.size() != request.limit())
        ) {
            invalid();
        }
    }

    public static VclObservationPage of(
        VclObservationRead request,
        List<JsonNode> rows,
        VclObservationTruncationReason reason
    ) {
        String next = rows.isEmpty()
            ? request.afterCheckpoint()
            : rows.getLast().path("checkpoint").textValue();
        boolean more =
            VclObservationReadiness.checkpoint(next) <
            VclObservationReadiness.checkpoint(request.throughCheckpoint());
        return new VclObservationPage(
            PROFILE,
            request,
            next,
            more,
            more ? reason : null,
            rows,
            VclJournalCoverage.UNKNOWN,
            VclJournalTimeProvenance.UNQUALIFIED,
            false,
            false
        );
    }

    public static VclObservationPage ranged(
        VclObservationRead request,
        List<JsonNode> rows,
        boolean more,
        VclObservationTruncationReason reason
    ) {
        if (request.eventFrom() == null) {
            invalid();
        }
        String next = rows.isEmpty()
            ? request.afterCheckpoint()
            : rows.getLast().path("checkpoint").textValue();
        return new VclObservationPage(
            PROFILE,
            request,
            next,
            more,
            more ? reason : null,
            rows,
            VclJournalCoverage.UNKNOWN,
            VclJournalTimeProvenance.UNQUALIFIED,
            false,
            false
        );
    }

    @Override
    public List<JsonNode> observations() {
        return observations
            .stream()
            .map(JsonNode::deepCopy)
            .map(value -> (JsonNode) value)
            .toList();
    }

    @Override
    public String toString() {
        return "ObservationPage[rows=" + observations.size() + "]";
    }

    /** Cross-check values against the separately authenticated source schema, not just self-described row types. */
    public void requireSchema(JsonNode definition) {
        var expected = new HashMap<String, String>();
        for (var field : definition.path("fields")) {
            if (expected.putIfAbsent(field.path("id").asText(), fieldIdentity(field)) != null) {
                invalid();
            }
        }
        for (var observation : observations) {
            var actual = new HashMap<String, String>();
            observation
                .path("fields")
                .forEach(field -> actual.put(field.path("fieldId").asText(), fieldIdentity(field)));
            if (!expected.equals(actual)) {
                invalid();
            }
        }
    }

    private static String fieldIdentity(JsonNode field) {
        VclSourceFieldType type = fieldType(field.path("type"));
        return switch (type) {
            case DECIMAL -> type.name() + ":" + field.path("unit").textValue();
            case REF -> type.name() + ":" + VclCanonical.encode(field.path("target"));
            case BOOLEAN, TEXT, POINT, INSTANT -> type.name();
        };
    }

    public byte[] bytes() {
        byte[] bytes = VclCanonical.encode(VclJson.PLAIN.valueToTree(this)).getBytes(
            StandardCharsets.UTF_8
        );
        if (bytes.length > MAX_BYTES) {
            invalid();
        }
        return bytes;
    }

    public static VclObservationPage parse(byte[] bytes) {
        try {
            if (bytes == null || bytes.length > MAX_BYTES) {
                invalid();
            }
            var value = PARSER.readJson(bytes);
            fields(
                value,
                Set.of(
                    "profile",
                    "request",
                    "nextCheckpoint",
                    "hasMore",
                    "truncationReason",
                    "observations",
                    "upstreamCoverage",
                    "eventTimeProvenance",
                    "negativeEvidenceReady",
                    "ruleExecutionReady"
                )
            );
            if (
                !value.path("hasMore").isBoolean() ||
                !value.path("negativeEvidenceReady").isBoolean() ||
                !value.path("ruleExecutionReady").isBoolean() ||
                !value.path("nextCheckpoint").isTextual() ||
                !value.path("observations").isArray() ||
                (!value.path("truncationReason").isNull() &&
                    !value.path("truncationReason").isTextual())
            ) {
                invalid();
            }
            var rows = new ArrayList<JsonNode>();
            value.path("observations").forEach(rows::add);
            return new VclObservationPage(
                value.path("profile").textValue(),
                VclObservationRead.parse(
                    VclCanonical.encode(value.path("request")).getBytes(StandardCharsets.UTF_8)
                ),
                value.path("nextCheckpoint").textValue(),
                value.path("hasMore").booleanValue(),
                value.path("truncationReason").isNull()
                    ? null
                    : VclObservationTruncationReason.fromWire(
                          value.path("truncationReason").textValue()
                      ),
                rows,
                readJournalCoverage(value.path("upstreamCoverage")),
                readTimeProvenance(value.path("eventTimeProvenance")),
                value.path("negativeEvidenceReady").booleanValue(),
                value.path("ruleExecutionReady").booleanValue()
            );
        } catch (RuntimeException failure) {
            throw new VclException("OWNER_SNAPSHOT_INVALID", "");
        }
    }

    private static void validateObservation(JsonNode value, VclObservationRead request) {
        readJournalCoverage(value.path("upstreamCoverage"));
        readTimeProvenance(value.path("eventTimeProvenance"));
        fields(
            value,
            Set.of(
                "profile",
                "inputEventId",
                "inputGeneration",
                "eventTime",
                "receivedAt",
                "recordedAt",
                "checkpoint",
                "upstreamCoverage",
                "eventTimeProvenance",
                "negativeEvidenceReady",
                "ruleExecutionReady",
                "bindingSchemaPin",
                "fields"
            )
        );
        if (
            !VclObservationProfile.VERSION.equals(value.path("profile").textValue()) ||
            !request.inputGeneration().equals(uuid(value.path("inputGeneration"))) ||
            !request
                .pin()
                .equals(
                    VclObservationReadiness.parsePin(
                        VclCanonical.encode(value.path("bindingSchemaPin")).getBytes(
                            StandardCharsets.UTF_8
                        )
                    )
                ) ||
            !value.path("checkpoint").isTextual() ||
            !value.path("negativeEvidenceReady").isBoolean() ||
            value.path("negativeEvidenceReady").booleanValue() ||
            !value.path("ruleExecutionReady").isBoolean() ||
            value.path("ruleExecutionReady").booleanValue() ||
            !value.path("fields").isArray() ||
            value.path("fields").size() > TelemetryFieldConstraints.MAX_FIELDS
        ) {
            invalid();
        }
        instant(value.path("eventTime"), true);
        instant(value.path("recordedAt"), true);
        instant(value.path("receivedAt"), false);
        var ids = new HashSet<UUID>();
        for (var field : value.path("fields")) {
            VclSourceFieldType type = fieldType(field.path("type"));
            boolean decimal = type == VclSourceFieldType.DECIMAL;
            fields(
                field,
                switch (type) {
                    case DECIMAL -> Set.of(
                        "fieldId",
                        "type",
                        "knowledge",
                        "reason",
                        "value",
                        "unit"
                    );
                    case REF -> Set.of("fieldId", "type", "knowledge", "reason", "value", "target");
                    case BOOLEAN, TEXT, POINT, INSTANT -> Set.of(
                        "fieldId",
                        "type",
                        "knowledge",
                        "reason",
                        "value"
                    );
                }
            );
            if (!ids.add(uuid(field.path("fieldId")))) {
                invalid();
            }
            if (decimal) {
                UNITS.require(field.path("unit").textValue(), "");
            }
            if (type == VclSourceFieldType.REF) {
                var target = field.path("target");
                fields(target, Set.of("kind", "resourceKind"));
                try {
                    if (
                        !VclReferenceTarget.SPATIAL_FEATURE.equals(VclReferenceTarget.from(target))
                    ) {
                        invalid();
                    }
                } catch (IllegalArgumentException invalidTarget) {
                    invalid();
                }
            }
            VclObservationKnowledge knowledge = knowledge(field.path("knowledge"));
            if (knowledge == VclObservationKnowledge.UNKNOWN) {
                if (
                    !field.path("value").isNull() ||
                    !VclObservationProfile.MISSING_INPUT_REASON.equals(
                        field.path("reason").textValue()
                    )
                ) {
                    invalid();
                }
            } else {
                if (!field.path("reason").isNull()) {
                    invalid();
                }
                validateKnownValue(field, type);
            }
        }
    }

    private static void validateKnownValue(JsonNode field, VclSourceFieldType type) {
        switch (type) {
            case BOOLEAN -> {
                if (!field.path("value").isBoolean()) {
                    invalid();
                }
            }
            case DECIMAL -> {
                String text = field.path("value").textValue();
                if (!ConfiguredFields.canonicalDecimal(text).equals(text)) {
                    invalid();
                }
            }
            case POINT -> {
                var point = field.path("value");
                fields(point, Set.of("longitude", "latitude"));
                var longitude = point.path("longitude");
                var latitude = point.path("latitude");
                if (
                    !longitude.isNumber() ||
                    !latitude.isNumber() ||
                    longitude
                        .decimalValue()
                        .abs()
                        .compareTo(
                            BigDecimal.valueOf(TelemetryFieldConstraints.MAX_LONGITUDE_DEGREES)
                        ) > 0 ||
                    latitude
                        .decimalValue()
                        .abs()
                        .compareTo(
                            BigDecimal.valueOf(TelemetryFieldConstraints.MAX_LATITUDE_DEGREES)
                        ) > 0
                ) {
                    invalid();
                }
            }
            case REF -> uuid(field.path("value"));
            case INSTANT -> ConfiguredFields.canonicalInstant(field.path("value").textValue());
            case TEXT -> {
                String text = field.path("value").textValue();
                if (
                    text == null ||
                    text.codePointCount(0, text.length()) > MAX_FIELD_TEXT_CODE_POINTS ||
                    !StandardCharsets.UTF_8.newEncoder().canEncode(text)
                ) {
                    invalid();
                }
            }
        }
    }

    private static VclJournalCoverage readJournalCoverage(JsonNode value) {
        try {
            return switch (VclJournalCoverage.fromWire(value.textValue())) {
                case UNKNOWN -> VclJournalCoverage.UNKNOWN;
            };
        } catch (IllegalArgumentException invalid) {
            throw new VclException("OWNER_SNAPSHOT_INVALID", "");
        }
    }

    private static VclJournalTimeProvenance readTimeProvenance(JsonNode value) {
        try {
            return switch (VclJournalTimeProvenance.fromWire(value.textValue())) {
                case UNQUALIFIED -> VclJournalTimeProvenance.UNQUALIFIED;
            };
        } catch (IllegalArgumentException invalid) {
            throw new VclException("OWNER_SNAPSHOT_INVALID", "");
        }
    }

    private static VclSourceFieldType fieldType(JsonNode node) {
        try {
            return VclSourceFieldType.fromWire(node.textValue());
        } catch (IllegalArgumentException invalidType) {
            throw new VclException("OWNER_SNAPSHOT_INVALID", "");
        }
    }

    private static VclObservationKnowledge knowledge(JsonNode node) {
        try {
            return VclObservationKnowledge.fromWire(node.textValue());
        } catch (IllegalArgumentException invalidKnowledge) {
            throw new VclException("OWNER_SNAPSHOT_INVALID", "");
        }
    }

    private static void instant(JsonNode value, boolean microseconds) {
        if (!value.isTextual()) {
            invalid();
        }
        Instant instant = Instant.parse(value.textValue());
        int year = instant.atOffset(ZoneOffset.UTC).getYear();
        if (
            !instant.toString().equals(value.textValue()) ||
            year < TelemetryFieldConstraints.MIN_INSTANT_YEAR ||
            year > TelemetryFieldConstraints.MAX_INSTANT_YEAR ||
            (microseconds &&
                instant.getNano() % TelemetryFieldConstraints.NANOSECONDS_PER_MICROSECOND != 0)
        ) {
            invalid();
        }
    }

    private static UUID uuid(JsonNode value) {
        if (!value.isTextual()) {
            invalid();
        }
        UUID id = UUID.fromString(value.textValue());
        if (!id.toString().equals(value.textValue())) {
            invalid();
        }
        return id;
    }

    private static void fields(JsonNode value, Set<String> expected) {
        var actual = new HashSet<String>();
        value.fieldNames().forEachRemaining(actual::add);
        if (!value.isObject() || !actual.equals(expected)) {
            invalid();
        }
    }

    private static void invalid() {
        throw new VclException("OWNER_SNAPSHOT_INVALID", "");
    }
}
