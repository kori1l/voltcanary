package com.voltcanary.vcl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.voltcanary.common.events.telemetry.TelemetryFieldType;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.regex.Pattern;

/** Versioned implemented profile, shared by source publication and compilation consumers. */
public final class VclSourceBindingProfile {

    public static final String VERSION = "legacy-source-schema-1";
    public static final String SAMPLE_HOLD = "sampleHold";
    public static final String SAMPLE_HOLD_VERSION = "bounded-sample-hold-1";
    public static final String INTERVAL_REPORT = "intervalReport";
    public static final String OCCURRENCE_ROUTING = "occurrenceRouting";

    public static final String OCCURRENCE_ROUTING_VERSION = "direct-occurrence-1";
    public static final String INTERVAL_REPORT_VERSION = "interval-end-event-time-1";
    private static final int SAMPLE_HOLD_FIELD_COUNT = 2;
    private static final int OCCURRENCE_ROUTING_FIELD_COUNT = 3;
    private static final int INTERVAL_REPORT_FIELD_COUNT = 4;
    private static final int MAX_INTERVAL_SPAN_DAYS = 32;
    private static final long MAX_INTERVAL_SPAN_US = Duration.ofDays(
        MAX_INTERVAL_SPAN_DAYS
    ).dividedBy(ChronoUnit.MICROS.getDuration());
    private static final Pattern SAMPLE_HOLD_DURATION = Pattern.compile("[1-9][0-9]{0,17}");
    private static final Pattern INTERVAL_SPAN_DURATION = Pattern.compile("[1-9][0-9]{0,12}");
    private static final Pattern SOURCE_KEY = Pattern.compile("[A-Za-z][A-Za-z0-9_.]{0,63}");

    private VclSourceBindingProfile() {}

    public static JsonNode capabilities() {
        var value = JsonNodeFactory.instance
            .objectNode()
            .put("profile", VERSION)
            .put("normalizedObservationsReady", false)
            .put("transitionCoverage", VclJournalCoverage.UNKNOWN.name())
            .put("deletionCoverage", VclJournalCoverage.UNKNOWN.name())
            .put("negativeEvidenceReady", false)
            .put("eventTimeProvenance", VclJournalTimeProvenance.UNQUALIFIED.name());
        value.putNull("maximumGapUs");
        value.putNull("inputGeneration");
        return value;
    }

    public static OptionalLong sampleHoldUs(JsonNode ownerDefinition) {
        if (!ownerDefinition.has(SAMPLE_HOLD)) {
            return OptionalLong.empty();
        }
        var contract = ownerDefinition.path(SAMPLE_HOLD);
        String duration = contract.path("maxHoldUs").textValue();
        if (
            !contract.isObject() ||
            contract.size() != SAMPLE_HOLD_FIELD_COUNT ||
            !SAMPLE_HOLD_VERSION.equals(contract.path("version").textValue()) ||
            duration == null ||
            !SAMPLE_HOLD_DURATION.matcher(duration).matches()
        ) {
            throw new IllegalArgumentException("Invalid bounded sample hold");
        }
        return OptionalLong.of(Long.parseLong(duration));
    }

    public record IntervalReport(String startKey, String endKey, long maxSpanUs) {}

    public record IntervalFields(UUID start, UUID end, long maxSpanUs) {}

    public record OccurrenceRouting(String subjectKey, String occurrenceKey) {}

    public record OccurrenceFields(UUID subject, UUID occurrence) {}

    public static Optional<OccurrenceRouting> occurrenceRouting(JsonNode configuration) {
        if (!configuration.has(OCCURRENCE_ROUTING)) {
            return Optional.empty();
        }
        var contract = configuration.path(OCCURRENCE_ROUTING);
        String subject = contract.path("subjectKey").textValue();
        String occurrence = contract.path("occurrenceKey").textValue();
        if (
            !contract.isObject() ||
            contract.size() != OCCURRENCE_ROUTING_FIELD_COUNT ||
            !OCCURRENCE_ROUTING_VERSION.equals(contract.path("version").textValue()) ||
            !sourceKey(subject) ||
            !sourceKey(occurrence) ||
            subject.equals(occurrence)
        ) {
            throw new IllegalArgumentException("Invalid direct occurrence routing");
        }
        return Optional.of(new OccurrenceRouting(subject, occurrence));
    }

    public static Optional<OccurrenceFields> occurrenceFields(JsonNode definition) {
        return occurrenceRouting(definition).map(contract ->
            new OccurrenceFields(
                retainedField(
                    definition,
                    contract.subjectKey(),
                    TelemetryFieldType.STRING,
                    VclSourceFieldType.TEXT
                ),
                retainedField(
                    definition,
                    contract.occurrenceKey(),
                    TelemetryFieldType.STRING,
                    VclSourceFieldType.TEXT
                )
            )
        );
    }

    public static Optional<IntervalReport> intervalReport(JsonNode configuration) {
        if (!configuration.has(INTERVAL_REPORT)) {
            return Optional.empty();
        }
        var contract = configuration.path(INTERVAL_REPORT);
        String start = contract.path("startKey").textValue();
        String end = contract.path("endKey").textValue();
        String duration = contract.path("maxSpanUs").textValue();
        if (
            !contract.isObject() ||
            contract.size() != INTERVAL_REPORT_FIELD_COUNT ||
            !INTERVAL_REPORT_VERSION.equals(contract.path("version").textValue()) ||
            !sourceKey(start) ||
            !sourceKey(end) ||
            start.equals(end) ||
            duration == null ||
            !INTERVAL_SPAN_DURATION.matcher(duration).matches()
        ) {
            throw new IllegalArgumentException("Invalid interval report contract");
        }
        long span = Long.parseLong(duration);
        if (span > MAX_INTERVAL_SPAN_US) {
            throw new IllegalArgumentException("Invalid interval report duration");
        }
        return Optional.of(new IntervalReport(start, end, span));
    }

    public static Optional<IntervalFields> intervalFields(JsonNode definition) {
        return intervalReport(definition).map(contract ->
            new IntervalFields(
                retainedField(
                    definition,
                    contract.startKey(),
                    TelemetryFieldType.INSTANT,
                    VclSourceFieldType.INSTANT
                ),
                retainedField(
                    definition,
                    contract.endKey(),
                    TelemetryFieldType.INSTANT,
                    VclSourceFieldType.INSTANT
                ),
                contract.maxSpanUs()
            )
        );
    }

    private static boolean sourceKey(String key) {
        return key != null && SOURCE_KEY.matcher(key).matches();
    }

    private static UUID retainedField(
        JsonNode definition,
        String key,
        TelemetryFieldType sourceType,
        VclSourceFieldType type
    ) {
        for (var mapping : definition.path("fieldMappings")) {
            if (
                !key.equals(mapping.path("sourceKey").textValue()) ||
                !mapping.path("vclReady").asBoolean() ||
                !sourceType.wireValue().equals(mapping.path("sourceType").textValue())
            ) {
                continue;
            }
            String id = mapping.path("fieldId").textValue();
            for (var field : definition.path("fields")) {
                if (
                    id != null &&
                    id.equals(field.path("id").textValue()) &&
                    type.name().equals(field.path("type").textValue())
                ) {
                    return UUID.fromString(id);
                }
            }
        }
        throw new IllegalArgumentException(
            "Contract key must reference a retained " + type + " field"
        );
    }
}
