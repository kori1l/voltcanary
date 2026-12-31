package com.voltcanary.dashboard.query;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.dashboard.contract.ComparisonReason;
import com.voltcanary.dashboard.contract.QueryTypes;
import com.voltcanary.dashboard.contract.QueryTypes.Config;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.port.DashboardEvidenceReads.ScopeSnapshot;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;

/** Values, series and summaries of registered numeric metrics. */
@RequiredArgsConstructor
final class MetricProjection {

    private static final int SINGLE_DEVICE_REQUIRED = 1;
    private static final String CELSIUS = "C";
    private static final String SERIES_MEANING = "OBSERVED_BINS_WITH_EXTREMA_NO_INTERPOLATION";
    private static final String SUMMARY_COVERAGE_MEANING =
        "DEVICES_WITH_ACCEPTED_SAMPLES_NOT_ALL_REGISTERED_DEVICES";

    private final ObjectMapper mapper;

    void latest(ObjectNode result, Config config, ScopeSnapshot scope, JsonNode source) {
        if (scope.devices().size() != SINGLE_DEVICE_REQUIRED || config.metric() == null) {
            throw new DashboardFailure(
                DashboardFailureCode.VALIDATION_ERROR,
                "Latest value requires one device and a metric"
            );
        }
        JsonNode found = null;
        for (JsonNode sample : source.path("latest")) {
            if (config.metric().equals(sample.path("metric").asText())) {
                found = sample;
            }
        }
        if (found != null) {
            unit(config, found.path("unit").asText());
            result.set("value", found);
        } else {
            result.putNull("value");
        }
    }

    void series(ObjectNode result, Config config, JsonNode source) {
        String commonUnit = null;
        for (JsonNode series : source.path("series")) {
            for (JsonNode bucket : series.path("buckets")) {
                String current = bucket.path("unit").asText();
                unit(config, current);
                if (commonUnit != null && !commonUnit.equals(current)) {
                    throw new DashboardFailure(
                        DashboardFailureCode.VALIDATION_ERROR,
                        "Series have incompatible canonical units"
                    );
                }
                commonUnit = current;
            }
        }
        result.set("series", source.path("series"));
        result
            .put(
                "reducer",
                config.reducer() == null ? QueryTypes.Reducer.RAW.name() : config.reducer().name()
            )
            .put("displayMeaning", SERIES_MEANING);
    }

    void summary(ObjectNode result, Config config, JsonNode source) {
        if (config.metric() == null) {
            throw new DashboardFailure(
                DashboardFailureCode.VALIDATION_ERROR,
                "Summary requires a metric"
            );
        }
        JsonNode current = onlyRow(
            config,
            source.path("summaries"),
            "Mixed units cannot be reduced together",
            row -> unit(config, row.path("unit").asText())
        );
        JsonNode baseline = onlyRow(
            config,
            source.path("baselineSummaries"),
            "Mixed baseline units",
            row -> {}
        );
        result.set("summary", current == null ? mapper.nullNode() : current);
        result.set("baseline", baseline == null ? mapper.nullNode() : baseline);
        String field = switch (
            config.reducer() == null ? QueryTypes.Reducer.MEAN : config.reducer()
        ) {
            case MIN -> "minimum";
            case MAX -> "maximum";
            case P95 -> "p95";
            default -> "mean";
        };
        QueryTypes.Comparison comparison = QueryTypes.Comparison.of(
            number(current, field),
            number(baseline, field)
        );
        if (
            current != null &&
            baseline != null &&
            !current.path("unit").equals(baseline.path("unit"))
        ) {
            comparison = new QueryTypes.Comparison(null, null, ComparisonReason.INCOMPATIBLE_UNITS);
        } else if (current != null && CELSIUS.equals(current.path("unit").asText())) {
            comparison = new QueryTypes.Comparison(
                comparison.difference(),
                null,
                ComparisonReason.NON_RATIO_UNIT
            );
        }
        result.set("comparison", mapper.valueToTree(comparison));
        result.put("reducer", field).put("coverageMeaning", SUMMARY_COVERAGE_MEANING);
    }

    private static JsonNode onlyRow(
        Config config,
        JsonNode rows,
        String ambiguous,
        Consumer<JsonNode> accepted
    ) {
        JsonNode found = null;
        for (JsonNode row : rows) {
            if (config.metric().equals(row.path("metric").asText())) {
                if (found != null) {
                    throw new DashboardFailure(DashboardFailureCode.VALIDATION_ERROR, ambiguous);
                }
                accepted.accept(row);
                found = row;
            }
        }
        return found;
    }

    private Double number(JsonNode row, String field) {
        return row != null && row.path(field).isNumber() ? row.get(field).asDouble() : null;
    }

    private void unit(Config config, String unit) {
        if (config.unit() != null && !config.unit().equals(unit)) {
            throw new DashboardFailure(
                DashboardFailureCode.VALIDATION_ERROR,
                "Source unit differs from the selected canonical unit"
            );
        }
    }
}
