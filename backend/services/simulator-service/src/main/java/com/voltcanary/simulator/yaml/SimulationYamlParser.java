package com.voltcanary.simulator.yaml;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import com.voltcanary.simulator.domain.SimulationAnomalyType;
import com.voltcanary.simulator.domain.SimulationProfile;
import com.voltcanary.simulator.domain.SimulationProtocol;
import java.time.DateTimeException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class SimulationYamlParser {

    private final YAMLMapper mapper = new YAMLMapper();

    public JsonNode tree(String yaml) {
        try {
            return mapper.readTree(yaml);
        } catch (Exception exception) {
            throw new IllegalArgumentException(
                "Invalid YAML syntax: " + exception.getMessage(),
                exception
            );
        }
    }

    /** Only for YAML that the validator accepted. Other text fails with an exception. */
    public SimulationConfigModel parse(String yaml) {
        JsonNode root = tree(yaml);
        JsonNode simulator = root.path("simulator");
        JsonNode schedule = root.path("schedule");
        return new SimulationConfigModel(
            root.path("schemaVersion").asInt(),
            simulator.path("name").asText("simulator"),
            SimulationProfile.valueOf(simulator.path("profile").asText()),
            simulator.path("mode").asText("NORMAL"),
            SimulationProtocol.valueOf(simulator.path("protocol").asText()),
            new TargetConfig(root.path("target").path("sourceId").asText()),
            new ScheduleConfig(
                parseDuration(schedule.path("interval").asText("5s")),
                parseDuration(schedule.path("startDelay").asText("0s")),
                parseDuration(schedule.path("duration").asText("0s")),
                schedule.path("speed").asDouble(1.0)
            ),
            parseMetrics(root.path("metrics")),
            parseAnomalies(root.path("anomalies")),
            root.has("gps") ? parseGps(root.path("gps")) : null
        );
    }

    private GpsConfig parseGps(JsonNode gps) {
        List<GpsConfig.Waypoint> points = new ArrayList<>();
        gps.path("waypoints").forEach(point ->
            points.add(
                new GpsConfig.Waypoint(
                    point.path("latitude").asDouble(),
                    point.path("longitude").asDouble(),
                    point.path("stopSeconds").asInt(0)
                )
            )
        );
        return new GpsConfig(
            gps.path("routeId").asText(),
            gps.path("speedKmh").asDouble(),
            List.copyOf(points),
            gps.path("vehicleMetrics").asBoolean(false),
            gps.path("initialFuelPercent").asDouble(80),
            gps.path("consumptionLitresPer100Km").asDouble(8),
            gps.path("fuelTankLitres").asDouble(50),
            gps.path("initialOdometerKm").asDouble(0)
        );
    }

    Map<String, MetricConfig> parseMetrics(JsonNode metrics) {
        Map<String, MetricConfig> parsed = new LinkedHashMap<>();
        if (!metrics.isObject()) {
            return parsed;
        }
        metrics.fields().forEachRemaining(entry -> {
            JsonNode metric = entry.getValue();
            JsonNode cycle = metric.path("cycle");
            parsed.put(
                entry.getKey(),
                new MetricConfig(
                    entry.getKey(),
                    metric.path("type").asText(),
                    nullableDouble(metric.path("value")),
                    nullableDouble(metric.path("onValue").path("mean")),
                    nullableDouble(metric.path("onValue").path("noise")),
                    nullableDuration(cycle.path("onDuration").path("min")),
                    nullableDuration(cycle.path("onDuration").path("max")),
                    nullableDuration(cycle.path("offDuration").path("min")),
                    nullableDuration(cycle.path("offDuration").path("max")),
                    metric.path("expression").asText(null),
                    metric.path("from").asText(null)
                )
            );
        });
        return parsed;
    }

    List<AnomalyConfig> parseAnomalies(JsonNode anomalies) {
        List<AnomalyConfig> parsed = new ArrayList<>();
        if (!anomalies.isArray()) {
            return parsed;
        }
        for (JsonNode anomaly : anomalies) {
            parsed.add(
                new AnomalyConfig(
                    SimulationAnomalyType.valueOf(anomaly.path("type").asText()),
                    anomaly.path("enabled").asBoolean(false),
                    parseDuration(anomaly.path("startAfter").asText("0s")),
                    parseDuration(anomaly.path("duration").asText("0s")),
                    nullableDouble(anomaly.path("powerW")),
                    nullableDouble(anomaly.path("growthPercent")),
                    nullableDuration(anomaly.path("rampDuration"))
                )
            );
        }
        return parsed;
    }

    /** @throws IllegalArgumentException for every text that is not a duration */
    public Duration parseDuration(String value) {
        if (value == null || value.isBlank()) {
            return Duration.ZERO;
        }
        try {
            return duration(value);
        } catch (DateTimeException | ArithmeticException invalid) {
            throw new IllegalArgumentException("Invalid duration", invalid);
        }
    }

    private static Duration duration(String value) {
        String trimmed = value.trim().toLowerCase(Locale.ROOT);
        if (trimmed.startsWith("pt")) {
            return Duration.parse(value);
        }
        long amount = Long.parseLong(trimmed.substring(0, trimmed.length() - 1));
        if (trimmed.endsWith("s")) {
            return Duration.ofSeconds(amount);
        }
        if (trimmed.endsWith("m")) {
            return Duration.ofMinutes(amount);
        }
        if (trimmed.endsWith("h")) {
            return Duration.ofHours(amount);
        }
        return Duration.parse(value);
    }

    private Double nullableDouble(JsonNode node) {
        return node == null || node.isMissingNode() || node.isNull() ? null : node.asDouble();
    }

    private Duration nullableDuration(JsonNode node) {
        return node == null || node.isMissingNode() || node.isNull() || node.asText("").isBlank()
            ? null
            : parseDuration(node.asText());
    }
}
