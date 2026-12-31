package com.voltcanary.telemetry.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.events.telemetry.ConfiguredFields;
import com.voltcanary.common.events.telemetry.TelemetryFieldType;
import com.voltcanary.telemetry.repository.TelemetryReadingRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class TelemetryFieldReads {

    public record Field(
        String key,
        String label,
        TelemetryFieldType type,
        String unit,
        Object value,
        boolean display,
        String sourceId,
        Instant recordedAt
    ) {
        public Field {
            Objects.requireNonNull(type, "Telemetry field type is required");
        }
    }

    private final TelemetryReadingRepository readings;
    private final ObjectMapper mapper;

    public List<Field> latest(UUID device, String sourceId) {
        List<Field> result = new ArrayList<>();
        var seen = new HashSet<String>();
        for (var reading : readings.findTop100ByDeviceIdOrderByRecordedAtDesc(device)) {
            if (
                (sourceId != null && !sourceId.equals(reading.getSourceId())) ||
                !seen.add(reading.getSourceId())
            ) {
                continue;
            }
            Map<String, Object> metrics;
            try {
                metrics = mapper.readValue(
                    reading.getMetricsJson(),
                    new TypeReference<Map<String, Object>>() {}
                );
            } catch (JsonProcessingException failure) {
                throw new IllegalStateException("Invalid stored telemetry", failure);
            }
            var fields = ConfiguredFields.values(metrics);
            if (!fields.isEmpty()) {
                fields.forEach((key, field) ->
                    result.add(
                        new Field(
                            key,
                            (String) field.get(ConfiguredFields.LABEL),
                            TelemetryFieldType.fromWire((String) field.get(ConfiguredFields.TYPE)),
                            (String) field.get(ConfiguredFields.UNIT),
                            field.get(ConfiguredFields.VALUE),
                            Boolean.TRUE.equals(field.get(ConfiguredFields.DISPLAY)),
                            reading.getSourceId(),
                            reading.getRecordedAt()
                        )
                    )
                );
            } else {
                metrics.forEach((key, value) -> {
                    if (
                        value instanceof Map<?, ?> context &&
                        key.equals(TelemetryNormalizer.TRANSPORT_KEY)
                    ) {
                        context.forEach((name, item) ->
                            addLegacy(
                                result,
                                "transport." + name,
                                item,
                                reading.getSourceId(),
                                reading.getRecordedAt()
                            )
                        );
                    } else if (!key.equals(ConfiguredFields.KEY)) {
                        addLegacy(
                            result,
                            key,
                            value,
                            reading.getSourceId(),
                            reading.getRecordedAt()
                        );
                    }
                });
            }
        }
        return result;
    }

    private void addLegacy(
        List<Field> result,
        String key,
        Object value,
        String source,
        Instant timestamp
    ) {
        if (
            value == null ||
            !(value instanceof Number || value instanceof String || value instanceof Boolean)
        ) {
            return;
        }
        result.add(new Field(key, key, legacyType(value), "", value, true, source, timestamp));
    }

    private static TelemetryFieldType legacyType(Object value) {
        if (value instanceof Number) {
            return TelemetryFieldType.NUMBER;
        }
        if (value instanceof Boolean) {
            return TelemetryFieldType.BOOLEAN;
        }
        return TelemetryFieldType.STRING;
    }
}
