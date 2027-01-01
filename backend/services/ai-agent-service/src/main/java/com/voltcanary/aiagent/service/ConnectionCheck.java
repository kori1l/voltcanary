package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.aiagent.domain.ConnectionState;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.port.TelemetryEvidenceReads;
import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.common.events.device.DataSourceType;
import com.voltcanary.common.events.telemetry.ObservationClock;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.StreamSupport;
import lombok.RequiredArgsConstructor;
import org.springframework.web.client.RestClient;

/** Confirms a connection only from readings stored for the exact current source revision. */
@RequiredArgsConstructor
public final class ConnectionCheck {

    private static final int MAX_SOURCES = 10;
    private static final int MAX_SHOWN_METRICS = 5;
    private static final String LINE = "\n";
    private static final Set<ObservationClock> DEVICE_CLOCKS = EnumSet.of(
        ObservationClock.SOURCE,
        ObservationClock.SERVER
    );

    private final RestClient devices;
    private final TelemetryEvidenceReads telemetry;
    private final Clock clock;

    private record Reading(
        String metric,
        double value,
        String unit,
        Instant recordedAt,
        ObservationClock clock
    ) {}

    public Map<String, Object> read(UUID device, String authorization) {
        JsonNode sources = devices
            .get()
            .uri("/devices/{id}/data-sources", device)
            .header("Authorization", authorization)
            .retrieve()
            .body(JsonNode.class);
        if (sources == null || !sources.isArray()) {
            throw new IllegalStateException("Device sources are unavailable");
        }
        var checked = new ArrayList<Map<String, Object>>();
        var text = new ArrayList<String>();
        for (var source : sources) {
            if (SourceStatus.REVOKED.name().equals(source.path("status").asText())) {
                continue;
            }
            if (checked.size() == MAX_SOURCES) {
                text.add(AssistantMessages.CONNECTION_MORE_SOURCES.text().formatted(MAX_SOURCES));
                break;
            }
            checked.add(check(device, source, authorization, text));
        }
        if (checked.isEmpty()) {
            text.add(AssistantMessages.CONNECTION_NO_SOURCE.text());
        }
        return Map.of("connections", checked, "summary", String.join(LINE, text));
    }

    private Map<String, Object> check(
        UUID device,
        JsonNode source,
        String authorization,
        List<String> text
    ) {
        UUID id = UUID.fromString(source.path("id").asText());
        boolean simulated = DataSourceType.SIMULATOR.name().equals(
            source.path("sourceType").asText()
        );
        var readings = readings(device, id, source.path("configVersion").asLong(), authorization);
        var state = state(source, readings);
        var result = new LinkedHashMap<String, Object>();
        result.put("deviceId", device);
        result.put("dataSourceId", id);
        result.put("sourceExternalId", source.path("externalId").asText());
        result.put("state", state.name());
        result.put("simulated", simulated);
        result.put("readings", readings);
        text.add(
            AssistantMessages.CONNECTION_SOURCE.text().formatted(
                source.path("externalId").asText(),
                source.path("protocol").asText(),
                describe(state, simulated)
            )
        );
        readings
            .stream()
            .limit(MAX_SHOWN_METRICS)
            .forEach(reading -> text.add(line(reading)));
        return result;
    }

    private List<Reading> readings(UUID device, UUID source, long version, String authorization) {
        if (version <= 0) {
            throw new IllegalStateException("Invalid source revision");
        }
        var evidence = telemetry.source(device, source, version, authorization);
        if (
            evidence == null ||
            !device.toString().equals(evidence.path("deviceId").asText()) ||
            !source.toString().equals(evidence.path("dataSourceId").asText()) ||
            !Long.toString(version).equals(evidence.path("configVersion").textValue()) ||
            !evidence.path("readings").isArray()
        ) {
            throw new IllegalStateException("Source evidence does not match the request");
        }
        return StreamSupport.stream(evidence.path("readings").spliterator(), false)
            .map(ConnectionCheck::reading)
            .filter(value -> !value.recordedAt().isAfter(clock.instant()))
            .sorted(Comparator.comparing(Reading::recordedAt).reversed())
            .toList();
    }

    private static Reading reading(JsonNode value) {
        if (
            value.path("metric").asText("").isBlank() ||
            !value.path("value").isNumber() ||
            !Double.isFinite(value.path("value").doubleValue())
        ) {
            throw new IllegalStateException("Invalid source reading");
        }
        return new Reading(
            value.path("metric").asText(),
            value.path("value").doubleValue(),
            value.path("unit").asText(""),
            Instant.parse(value.path("recordedAt").asText()),
            ObservationClock.valueOf(value.path("clock").asText())
        );
    }

    private ConnectionState state(JsonNode source, List<Reading> readings) {
        if (!SourceStatus.ACTIVE.name().equals(source.path("status").asText())) {
            return ConnectionState.SETTINGS_REQUIRED;
        }
        if (readings.isEmpty()) {
            return ConnectionState.WAITING_FOR_READING;
        }
        var age = Duration.between(readings.getFirst().recordedAt(), clock.instant());
        return age.compareTo(LatestTelemetryRead.STALE_AFTER) > 0
            ? ConnectionState.STALE
            : ConnectionState.RECEIVING;
    }

    private static String describe(ConnectionState state, boolean simulated) {
        return switch (state) {
            case SETTINGS_REQUIRED -> AssistantMessages.CONNECTION_SETTINGS_REQUIRED.text();
            case WAITING_FOR_READING -> AssistantMessages.CONNECTION_WAITING.text();
            case STALE -> AssistantMessages.CONNECTION_STALE.text();
            case RECEIVING -> simulated
                ? AssistantMessages.CONNECTION_SIMULATED.text()
                : AssistantMessages.CONNECTION_RECEIVING.text();
        };
    }

    private static String line(Reading reading) {
        var message = DEVICE_CLOCKS.contains(reading.clock())
            ? AssistantMessages.CONNECTION_READING_DEVICE_TIME
            : AssistantMessages.CONNECTION_READING_PLATFORM_TIME;
        return message
            .text()
            .formatted(
                reading.metric(),
                Double.toString(reading.value()),
                reading.unit(),
                reading.recordedAt()
            );
    }
}
