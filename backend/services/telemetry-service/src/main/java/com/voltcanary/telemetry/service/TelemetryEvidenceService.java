package com.voltcanary.telemetry.service;

import com.voltcanary.telemetry.dto.IntervalEvidence;
import com.voltcanary.telemetry.dto.SourceEvidence;
import com.voltcanary.telemetry.repository.TelemetryMeasurementRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class TelemetryEvidenceService {

    private static final int MAX_SOURCE_METRICS = 50;
    private static final int MAX_INTERVAL_POINTS = 10_000;

    private final TelemetryMeasurementRepository measurements;
    private final Clock clock = Clock.systemUTC();

    public SourceEvidence source(UUID device, UUID source, long revision) {
        var now = clock.instant();
        var readings = measurements
            .findMetricNamesByDeviceId(device)
            .stream()
            .limit(MAX_SOURCE_METRICS)
            .flatMap(metric ->
                measurements.latestLive(device, source, revision, metric, now).stream()
            )
            .toList();
        return new SourceEvidence(device, source, now, readings);
    }

    public IntervalEvidence interval(
        UUID device,
        String metric,
        Instant from,
        Instant to,
        Double threshold
    ) {
        var points = measurements.findInterval(device, metric, from, to, MAX_INTERVAL_POINTS + 1);
        boolean truncated = points.size() > MAX_INTERVAL_POINTS;
        var visible = truncated ? points.subList(0, MAX_INTERVAL_POINTS) : points;
        var now = clock.instant();
        // A truncated or unfinished interval describes only the part that was actually examined.
        var reached = now.isBefore(to) ? now : to;
        var end = truncated
            ? visible.getLast().recordedAt()
            : reached.isBefore(from) ? from : reached;
        return new IntervalEvidence(
            device,
            metric,
            from,
            end,
            now,
            threshold,
            IntervalFacts.describe(visible, from, end, threshold),
            truncated
        );
    }
}
