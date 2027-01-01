package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.domain.LatestTelemetryEvidence;
import com.voltcanary.aiagent.domain.LatestTelemetryEvidence.Availability;
import com.voltcanary.aiagent.domain.LatestTelemetryEvidence.Freshness;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.port.PrimaryTelemetryReads;
import com.voltcanary.common.events.telemetry.GpsMetrics;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** Read-only evidence execution; no model, mutation, fallback value or inferred observation time. */
@RequiredArgsConstructor
public final class LatestTelemetryRead {

    public static final Duration STALE_AFTER = Duration.ofMinutes(10);
    private static final double STANDING_SPEED_KMH = 0;
    private final PrimaryTelemetryReads owner;
    private final Clock clock;

    public Map<String, Object> read(Map<String, Object> parameters, String authorization) {
        UUID device = UUID.fromString(String.valueOf(parameters.get("deviceId")));
        var choices = TelemetryWindowMetrics.choices(owner.metrics(device, authorization));
        Instant asOf = clock.instant();
        if (choices.isEmpty()) {
            return noData(device, asOf);
        }
        Object requested = parameters.get("metric");
        if (requested == null) {
            throw new IllegalArgumentException("TELEMETRY_METRIC_REQUIRED");
        }
        TelemetryWindowMetrics.require(requested, choices);
        String metric = (String) requested;
        var metadata = choices
            .stream()
            .filter(item -> metric.equals(item.get("name")))
            .findFirst()
            .orElseThrow();
        var observation = owner.latest(device, metric, authorization);
        if (
            observation == null ||
            !device.toString().equals(observation.path("deviceId").asText()) ||
            !observation.path("timestamp").isTextual() ||
            !observation.path("readings").path(metric).isNumber()
        ) {
            throw new IllegalArgumentException("TELEMETRY_OWNER_EVIDENCE_INVALID");
        }
        double value = observation.path("readings").path(metric).doubleValue();
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("TELEMETRY_OWNER_EVIDENCE_INVALID");
        }
        Instant observed = Instant.parse(observation.path("timestamp").textValue());
        // Capture after the owner response: network time is part of the evidence age.
        asOf = clock.instant();
        Duration age = Duration.between(observed, asOf);
        Freshness freshness = freshness(age);
        String freshnessText = switch (freshness) {
            case FRESH -> AssistantMessages.LATEST_TELEMETRY_FRESH.text();
            case STALE -> AssistantMessages.LATEST_TELEMETRY_STALE.text();
            case FUTURE -> AssistantMessages.LATEST_TELEMETRY_FUTURE.text();
        };
        var evidence = new LatestTelemetryEvidence(
            device,
            Availability.AVAILABLE,
            metric,
            value,
            metadata.get("unit"),
            observed,
            asOf,
            age.getSeconds(),
            freshness
        );
        return Map.of(
            "latestTelemetry",
            evidence,
            "summary",
            motion(metric, value, freshness) +
                String.format(
                    Locale.ROOT,
                    AssistantMessages.LATEST_TELEMETRY_READING.text(),
                    asOf,
                    metric,
                    Double.toString(value),
                    metadata.get("unit"),
                    observed,
                    freshnessText
                )
        );
    }

    /** Says in words what a measured speed means; other metrics have no such reading. */
    private static String motion(String metric, double value, Freshness freshness) {
        if (!GpsMetrics.SPEED_KEY.equals(metric) || value < STANDING_SPEED_KMH) {
            return "";
        }
        boolean standing = value == STANDING_SPEED_KMH;
        var message = switch (freshness) {
            case FRESH -> standing
                ? AssistantMessages.VEHICLE_STANDING_NOW
                : AssistantMessages.VEHICLE_MOVING_NOW;
            case STALE -> standing
                ? AssistantMessages.VEHICLE_STANDING_THEN
                : AssistantMessages.VEHICLE_MOVING_THEN;
            case FUTURE -> null;
        };
        return message == null ? "" : message.text() + "\n";
    }

    private static Map<String, Object> noData(UUID device, Instant asOf) {
        return Map.of(
            "latestTelemetry",
            new LatestTelemetryEvidence(
                device,
                Availability.NO_DATA,
                null,
                null,
                null,
                null,
                asOf,
                null,
                null
            ),
            "summary",
            AssistantMessages.LATEST_TELEMETRY_NO_DATA.text()
        );
    }

    private static Freshness freshness(Duration age) {
        if (age.isNegative()) {
            return Freshness.FUTURE;
        }
        return age.compareTo(STALE_AFTER) > 0 ? Freshness.STALE : Freshness.FRESH;
    }
}
