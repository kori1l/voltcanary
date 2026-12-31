package com.voltcanary.dashboard.query;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.dashboard.domain.EvidenceOwner;
import com.voltcanary.dashboard.domain.WidgetType;
import com.voltcanary.dashboard.query.WidgetQueryPreparation.Prepared;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.StreamSupport;

/** When the newest reading of a panel was recorded, and whether the panel has a reading at all. */
final class PanelObservation {

    private PanelObservation() {}

    static Instant measuredAt(
        WidgetType type,
        JsonNode data,
        Map<EvidenceOwner, JsonNode> evidence
    ) {
        if (type.showsPositions()) {
            if (data.path("positions").has("fleet")) {
                return StreamSupport.stream(
                    data.path("positions").path("fleet").spliterator(),
                    false
                )
                    .map(item -> parseTime(item.path("position").path("recordedAt")))
                    .filter(Objects::nonNull)
                    .max(Instant::compareTo)
                    .orElse(null);
            }
            return parseTime(
                data.path("positions").path("latest").path("position").path("recordedAt")
            );
        }
        if (type == WidgetType.METRIC_SUMMARY) {
            return parseTime(data.path("summary").path("measuredAt"));
        }
        if (type == WidgetType.LATEST_VALUE) {
            return parseTime(data.path("value").path("measuredAt"));
        }
        if (type == WidgetType.TIME_SERIES) {
            Instant latest = null;
            for (JsonNode series : data.path("series")) {
                for (JsonNode bucket : series.path("buckets")) {
                    Instant at = parseTime(bucket.path("lastAt"));
                    if (at != null && (latest == null || at.isAfter(latest))) {
                        latest = at;
                    }
                }
            }
            return latest;
        }
        Instant latest = null;
        for (JsonNode source : evidence.values()) {
            for (String key : List.of("latest", "summaries", "risks", "predictions")) {
                for (JsonNode row : source.path(key)) {
                    if (row.hasNonNull("measuredAt")) {
                        Instant at = Instant.parse(row.get("measuredAt").asText());
                        if (latest == null || at.isAfter(latest)) {
                            latest = at;
                        }
                    }
                }
            }
        }
        return latest;
    }

    private static Instant parseTime(JsonNode value) {
        return value.isTextual() ? Instant.parse(value.asText()) : null;
    }

    static boolean noData(Prepared panel, JsonNode data, Map<EvidenceOwner, JsonNode> evidence) {
        if (panel.widget().kind() == WidgetType.CONTEXT_NOTE) {
            return false;
        }
        if (panel.scope().devices().isEmpty()) {
            return true;
        }
        return switch (panel.widget().kind()) {
            case VEHICLE_TIMELINE -> data.path("positions")
                .path("history")
                .path("points")
                .isEmpty();
            case VEHICLE_MAP, VEHICLE_VALUE -> data.path("positions").has("fleet")
                ? StreamSupport.stream(
                      data.path("positions").path("fleet").spliterator(),
                      false
                  ).noneMatch(item -> item.hasNonNull("position"))
                : !data.path("positions").path("latest").hasNonNull("position");
            case LATEST_VALUE -> data.path("value").isNull();
            case METRIC_SUMMARY -> data.path("summary").isNull();
            case ENERGY_PERIOD -> !data.path("energy").hasNonNull("energyKWh");
            case PEAK_AND_RANKING -> data.path("energy").path("energyRanking").isEmpty() &&
                data.path("energy").path("peakRanking").isEmpty();
            case TIME_SERIES -> !data.path("series").isArray() ||
                data.path("series").isEmpty() ||
                StreamSupport.stream(data.path("series").spliterator(), false).allMatch(series ->
                    series.path("buckets").isEmpty()
                );
            case RISK_LIST, PREDICTION_EVIDENCE -> data.path("total").asInt() == 0;
            case INCIDENT_LIST -> evidence.get(EvidenceOwner.INCIDENTS).path("total").asLong(-1) ==
                0;
            case MAINTENANCE_AGENDA -> evidence
                .get(EvidenceOwner.MAINTENANCE)
                .path("total")
                .asLong(-1) == 0;
            default -> false;
        };
    }
}
