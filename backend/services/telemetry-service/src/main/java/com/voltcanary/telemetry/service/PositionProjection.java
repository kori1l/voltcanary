package com.voltcanary.telemetry.service;

import com.voltcanary.common.events.telemetry.GpsMetrics;
import com.voltcanary.common.events.telemetry.TelemetryReceivedEvent;
import com.voltcanary.telemetry.domain.QualityFlag;
import com.voltcanary.telemetry.repository.PositionRepository;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class PositionProjection {

    private final PositionRepository repository;

    public boolean valid(TelemetryReceivedEvent event) {
        return GpsMetrics.valid(event.metrics());
    }

    public void accepted(TelemetryReceivedEvent event, UUID readingId, Set<QualityFlag> quality) {
        if (
            GpsMetrics.hasPosition(event.metrics()) &&
            valid(event) &&
            !quality.contains(QualityFlag.INVALID_VALUE) &&
            !quality.contains(QualityFlag.OUT_OF_RANGE) &&
            !quality.contains(QualityFlag.DUPLICATE)
        ) {
            repository.insert(event, readingId, quality);
        }
    }
}
