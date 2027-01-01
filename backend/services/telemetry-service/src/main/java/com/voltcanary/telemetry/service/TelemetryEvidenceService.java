package com.voltcanary.telemetry.service;

import com.voltcanary.telemetry.domain.SourceReading;
import com.voltcanary.telemetry.dto.IntervalEvidence;
import com.voltcanary.telemetry.dto.SourceEvidence;
import com.voltcanary.telemetry.repository.TelemetryMeasurementRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class TelemetryEvidenceService {

    private static final int MAX_SOURCE_METRICS = 50;
    private static final String BEFORE_ALL = "";
    private static final int MAX_INTERVAL_POINTS = 10_000;

    private final TelemetryMeasurementRepository measurements;
    private final Clock clock;

    public SourceEvidence source(UUID device, UUID source, long revision) {
        var now = clock.instant();
        var readings = measurements
            .latestAccount(device, now)
            .map(account -> readings(account, device, source, revision, now))
            .orElse(List.of());
        return new SourceEvidence(device, source, Long.toString(revision), now, readings);
    }

    private List<SourceReading> readings(
        UUID account,
        UUID device,
        UUID source,
        long revision,
        Instant now
    ) {
        var readings = new ArrayList<SourceReading>();
        var metric = measurements.nextSourceMetric(account, device, source, revision, BEFORE_ALL);
        for (int seen = 0; seen < MAX_SOURCE_METRICS && metric.isPresent(); seen++) {
            String name = metric.get();
            measurements
                .latestLive(account, device, source, revision, name, now)
                .ifPresent(readings::add);
            metric = measurements.nextSourceMetric(account, device, source, revision, name);
        }
        return List.copyOf(readings);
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
            : reached.isBefore(from)
              ? from
              : reached;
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
