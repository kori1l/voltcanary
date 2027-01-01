package com.voltcanary.dashboard.query;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.dashboard.contract.QueryTypes.Config;
import com.voltcanary.dashboard.domain.DashboardDefinition.Widget;
import com.voltcanary.dashboard.domain.DeviceRiskLevel;
import com.voltcanary.dashboard.domain.StoredPredictionStatus;
import com.voltcanary.dashboard.port.DashboardEvidenceReads.ScopeSnapshot;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;

/** One page of recorded risks or predictions; the totals always cover all records. */
final class RecordPageProjection {

    private static final double MIN_CONFIDENCE = 0;
    private static final double MAX_CONFIDENCE = 1;
    private static final String HIGH_OR_UNKNOWN_RISK_FILTER = "HIGH_OR_UNKNOWN";
    private static final String STORED_EVIDENCE_MEANING = "STORED_EVIDENCE_NOT_NEW_INFERENCE";
    private static final String UNAVAILABLE_CONFIDENCE = "UNAVAILABLE_PREDICTION_STATUS";

    private RecordPageProjection() {}

    static void risks(
        ObjectNode result,
        Widget widget,
        Config config,
        ScopeSnapshot scope,
        JsonNode source
    ) {
        page(
            result,
            sorted(
                taskRisks(widget, scope, source).path("risks"),
                Comparator.comparingDouble(row ->
                    row.path("score").asDouble(Double.NEGATIVE_INFINITY)
                )
            ),
            config,
            UnaryOperator.identity()
        );
    }

    static void predictions(ObjectNode result, Config config, JsonNode source) {
        page(
            result,
            sorted(
                source.path("predictions"),
                Comparator.comparing(row -> row.path("measuredAt").asText())
            ),
            config,
            RecordPageProjection::qualifiedConfidence
        );
    }

    /** Every level of the enum is one that the operator should look at. */
    private static boolean needsAttention(JsonNode level) {
        return Arrays.stream(DeviceRiskLevel.values()).anyMatch(value -> value.matches(level));
    }

    private static JsonNode taskRisks(Widget widget, ScopeSnapshot scope, JsonNode source) {
        if (
            widget.presentation() == null ||
            !HIGH_OR_UNKNOWN_RISK_FILTER.equals(widget.presentation().path("riskFilter").asText())
        ) {
            return source;
        }
        ObjectNode selected = source.deepCopy();
        ArrayNode rows = selected.putArray("risks");
        Set<String> known = new HashSet<>();
        source.path("risks").forEach(row -> {
            known.add(row.path("deviceId").asText());
            if (needsAttention(row.path("level")) || !row.path("score").isNumber()) {
                rows.add(row);
            }
        });
        scope
            .devices()
            .stream()
            .filter(device -> !known.contains(device.id().toString()))
            .forEach(device ->
                rows
                    .addObject()
                    .put("deviceId", device.id().toString())
                    .put("level", DeviceRiskLevel.UNKNOWN.name())
                    .putNull("score")
                    .putNull("measuredAt")
                    .put("explanation", "No stored risk record; unknown is not healthy")
            );
        return selected;
    }

    private static void page(
        ObjectNode result,
        List<JsonNode> sorted,
        Config config,
        UnaryOperator<ObjectNode> visible
    ) {
        ArrayNode rows = result.putArray("rows");
        for (
            int i = config.offset();
            i < Math.min(sorted.size(), config.offset() + config.rows());
            i++
        ) {
            rows.add(visible.apply(sorted.get(i).deepCopy()));
        }
        result
            .put("total", sorted.size())
            .put("hasNext", config.offset() + rows.size() < sorted.size())
            .put("meaning", STORED_EVIDENCE_MEANING);
    }

    /** Without a usable status the number of the owner is not a confidence. */
    private static ObjectNode qualifiedConfidence(ObjectNode row) {
        JsonNode confidence = row.path("confidence");
        if (
            !StoredPredictionStatus.hasConfidence(row.path("predictionStatus")) ||
            !confidence.isNumber() ||
            confidence.asDouble() < MIN_CONFIDENCE ||
            confidence.asDouble() > MAX_CONFIDENCE
        ) {
            row.putNull("confidence");
            row.put("confidenceState", UNAVAILABLE_CONFIDENCE);
        }
        return row;
    }

    private static List<JsonNode> sorted(JsonNode records, Comparator<JsonNode> first) {
        List<JsonNode> sorted = new ArrayList<>();
        records.forEach(sorted::add);
        sorted.sort(first.reversed().thenComparing(row -> row.path("deviceId").asText()));
        return sorted;
    }
}
