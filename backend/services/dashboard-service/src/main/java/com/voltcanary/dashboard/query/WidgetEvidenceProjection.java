package com.voltcanary.dashboard.query;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.common.business.dashboard.DashboardScopeMode;
import com.voltcanary.dashboard.contract.QueryTypes;
import com.voltcanary.dashboard.contract.QueryTypes.Config;
import com.voltcanary.dashboard.contract.QueryTypes.Frame;
import com.voltcanary.dashboard.domain.DashboardDefinition.Widget;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.domain.EvidenceOwner;
import com.voltcanary.dashboard.domain.WidgetEvidenceKind;
import com.voltcanary.dashboard.domain.WidgetLimits;
import com.voltcanary.dashboard.port.DashboardEvidenceReads.ScopeSnapshot;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Presentation projections retain owner counts and provenance; pages never stand in for totals. */
@Component
public class WidgetEvidenceProjection {

    private static final int WIDGET_MANIFEST_VERSION = 1;
    private static final long UNKNOWN_EVALUATED_COUNT = -1;
    private static final String PEAK_MEANING =
        "HIGHEST_RECORDED_EQUIPMENT_POWER_NOT_SIMULTANEOUS_FLEET_PEAK";
    private static final String NOTE_FORMAT = "PLAIN_TEXT";
    private static final WidgetManifests MANIFESTS = new WidgetManifests();

    private final ObjectMapper mapper;
    private final WidgetQueryDecoder decoder;
    private final MetricProjection metrics;
    private final MatrixProjection matrix;

    public WidgetEvidenceProjection(ObjectMapper mapper, WidgetQueryDecoder decoder) {
        this.mapper = mapper;
        this.decoder = decoder;
        this.metrics = new MetricProjection(mapper);
        this.matrix = new MatrixProjection(mapper);
    }

    private WidgetEvidenceKind kind(String type) {
        return MANIFESTS.find(type, WIDGET_MANIFEST_VERSION)
            .map(manifest -> manifest.resultType())
            .orElseThrow(() ->
                new DashboardFailure(
                    DashboardFailureCode.UNSUPPORTED_WIDGET,
                    "Widget manifest is unavailable"
                )
            );
    }

    public List<EvidenceOwner> owners(String type) {
        return MANIFESTS.find(type, WIDGET_MANIFEST_VERSION)
            .map(manifest -> manifest.resultType().owners())
            .orElse(List.of());
    }

    private static void requireSameScope(ScopeSnapshot scope, JsonNode source) {
        if (source.path("deniedBindingCount").asLong() > 0) {
            throw new DashboardFailure(
                DashboardFailureCode.NO_ACCESS,
                "Resource access changed during the read"
            );
        }
        if (
            source.path("evaluatedCount").asLong(UNKNOWN_EVALUATED_COUNT) != scope.devices().size()
        ) {
            throw new DashboardFailure(
                DashboardFailureCode.INVALID_READ_RESPONSE,
                "Owner evaluated a different scope"
            );
        }
        var expected = scope
            .devices()
            .stream()
            .map(device -> device.id().toString())
            .collect(Collectors.toSet());
        var actual = new HashSet<String>();
        source.path("authorizedDeviceIds").forEach(id -> actual.add(id.asText()));
        if (
            !source.path("authorizedDeviceIds").isArray() ||
            actual.size() != source.path("authorizedDeviceIds").size() ||
            !actual.equals(expected)
        ) {
            throw new DashboardFailure(
                DashboardFailureCode.INVALID_READ_RESPONSE,
                "Owner response resource IDs differ from the authorized scope"
            );
        }
    }

    public ObjectNode project(
        Widget widget,
        Config config,
        Frame frame,
        ScopeSnapshot scope,
        Map<EvidenceOwner, JsonNode> evidence
    ) {
        for (JsonNode source : evidence.values()) {
            requireSameScope(scope, source);
        }
        var kind = kind(widget.type());
        String resultType = kind.name();
        ObjectNode result = mapper
            .createObjectNode()
            .put("resultType", resultType)
            .put("widgetType", widget.type())
            .put("singleAccount", true)
            .put(
                "scopeOverride",
                decoder.scope(widget.binding()).mode() == DashboardScopeMode.FIXED
            );
        result.set("devices", mapper.valueToTree(scope.devices()));
        result.set("locations", mapper.valueToTree(scope.locations()));
        // Every domain keeps its time basis, query timestamp, count and exclusion metadata.
        ObjectNode sources = result.putObject("sources");
        evidence.forEach((owner, source) -> {
            ObjectNode qualified = source.deepCopy();
            if (kind == WidgetEvidenceKind.RISK || kind == WidgetEvidenceKind.PREDICTION) {
                qualified.remove(List.of("risks", "predictions"));
            }
            sources.set(owner.wireValue(), qualified);
        });
        if (kind.registeredMetric()) {
            registered(config, evidence.get(EvidenceOwner.TELEMETRY));
        }
        switch (kind) {
            case POSITIONS -> {
                result.set("positions", evidence.get(EvidenceOwner.POSITIONS).path("positions"));
                sources.remove(EvidenceOwner.POSITIONS.wireValue());
            }
            case COUNT, QUALITY -> FreshnessProjection.write(
                result,
                config,
                frame,
                scope,
                evidence.get(EvidenceOwner.TELEMETRY)
            );
            case VALUE -> metrics.latest(
                result,
                config,
                scope,
                evidence.get(EvidenceOwner.TELEMETRY)
            );
            case SERIES -> metrics.series(result, config, evidence.get(EvidenceOwner.TELEMETRY));
            case SUMMARY -> metrics.summary(result, config, evidence.get(EvidenceOwner.TELEMETRY));
            case ENERGY, ENERGY_RANKING -> energy(result, evidence.get(EvidenceOwner.ENERGY));
            case COST -> cost(result, evidence.get(EvidenceOwner.COST));
            case OPERATIONS -> result.set(
                "operations",
                evidence.get(EvidenceOwner.OPERATIONS).path("operations")
            );
            case RISK -> RecordPageProjection.risks(
                result,
                widget,
                config,
                scope,
                evidence.get(EvidenceOwner.ANALYTICS)
            );
            case PREDICTION -> RecordPageProjection.predictions(
                result,
                config,
                evidence.get(EvidenceOwner.ANALYTICS)
            );
            case MATRIX -> matrix.write(result, config, frame, scope, evidence);
            case NOTE -> note(result, widget);
            default -> {
            }
        }
        return result;
    }

    private static void cost(ObjectNode result, JsonNode source) {
        result.set("estimate", source.path("estimate"));
        result.set("comparison", source.path("comparison"));
        result.set("baseline", source.path("baseline"));
    }

    private void energy(ObjectNode result, JsonNode source) {
        JsonNode period = source.path("period");
        if (!period.isObject()) {
            throw new DashboardFailure(
                DashboardFailureCode.INVALID_READ_RESPONSE,
                "Energy owner period is missing"
            );
        }
        result.set("energy", period);
        Double current = energyNumber(period, "energyKWh");
        JsonNode previous = source.path("baseline");
        Double baseline = energyNumber(previous, "energyKWh");
        result.set("comparison", mapper.valueToTree(QueryTypes.Comparison.of(current, baseline)));
        result.set("baselineEnergy", previous);
        result.put("peakMeaning", PEAK_MEANING);
        result.put("scopeWarning", source.path("scopeWarning").asText());
    }

    private Double energyNumber(JsonNode period, String key) {
        if (!period.hasNonNull(key)) {
            return null;
        }
        JsonNode value = period.path(key);
        if (!value.isNumber() || !Double.isFinite(value.asDouble()) || value.asDouble() < 0) {
            throw new DashboardFailure(
                DashboardFailureCode.INVALID_READ_RESPONSE,
                "Energy evidence must be finite nonnegative recorded values"
            );
        }
        return value.asDouble();
    }

    private void note(ObjectNode result, Widget widget) {
        String text = widget.payload() == null ? "" : widget.payload().path("text").asText();
        if (text.length() > WidgetLimits.MAX_NOTE_CHARACTERS) {
            throw new DashboardFailure(
                DashboardFailureCode.LIMIT_EXCEEDED,
                "Notes are limited to " + WidgetLimits.MAX_NOTE_CHARACTERS + " characters"
            );
        }
        result.put("text", text).put("format", NOTE_FORMAT);
        result.set(
            "navigation",
            widget.navigation() == null ? mapper.nullNode() : widget.navigation()
        );
    }

    public void registered(Config config, JsonNode source) {
        Set<String> keys = new HashSet<>();
        source.path("registeredMetrics").forEach(metric -> keys.add(metric.path("key").asText()));
        if (
            (config.metric() != null && !keys.contains(config.metric())) ||
            config
                .series()
                .stream()
                .anyMatch(series -> !keys.contains(series.metric()))
        ) {
            throw new DashboardFailure(
                DashboardFailureCode.VALIDATION_ERROR,
                "Metric key is not registered by the telemetry owner"
            );
        }
        if (config.unit() != null) {
            for (JsonNode metric : source.path("registeredMetrics")) {
                if (
                    (metric.path("key").asText().equals(config.metric()) ||
                        config
                            .series()
                            .stream()
                            .anyMatch(series ->
                                series.metric().equals(metric.path("key").asText())
                            )) &&
                    !config.unit().equals(metric.path("unit").asText())
                ) {
                    throw new DashboardFailure(
                        DashboardFailureCode.VALIDATION_ERROR,
                        "Selected unit differs from the registered canonical unit"
                    );
                }
            }
        }
    }
}
