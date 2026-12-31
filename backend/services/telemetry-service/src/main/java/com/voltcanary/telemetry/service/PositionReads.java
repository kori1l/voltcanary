package com.voltcanary.telemetry.service;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.business.position.PositionFreshness;
import com.voltcanary.telemetry.domain.PositionPoint;
import com.voltcanary.telemetry.domain.PositionReadPolicy;
import com.voltcanary.telemetry.domain.PositionTarget;
import com.voltcanary.telemetry.domain.TelemetryFailure;
import com.voltcanary.telemetry.dto.PositionEvidence;
import com.voltcanary.telemetry.repository.PositionRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class PositionReads {

    private final PositionRepository repository;
    private final Clock clock;

    /** @param asOf null means the current time */
    public PositionEvidence.Latest latest(UUID device, String source, Instant asOf) {
        return latest(List.of(new PositionTarget(device, source)), asOf).getFirst();
    }

    /** One answer for every target, in the given order. All of them are read together. */
    public List<PositionEvidence.Latest> latest(List<PositionTarget> targets, Instant asOf) {
        Instant time = asOf == null ? clock.instant() : asOf;
        var points = repository.latest(targets, time);
        return targets
            .stream()
            .map(target -> latest(target, time, points.get(target)))
            .toList();
    }

    private static PositionEvidence.Latest latest(
        PositionTarget target,
        Instant asOf,
        PositionPoint point
    ) {
        return new PositionEvidence.Latest(
            target.deviceId(),
            target.sourceId(),
            asOf,
            freshness(point, asOf),
            point
        );
    }

    private static PositionFreshness freshness(PositionPoint point, Instant asOf) {
        if (point == null) {
            return PositionFreshness.NO_DATA;
        }
        Duration age = Duration.between(point.recordedAt(), asOf);
        return age.compareTo(PositionReadPolicy.STALE_AFTER) > 0
            ? PositionFreshness.STALE
            : PositionFreshness.FRESH;
    }

    /** Call after every fleet device/source has been authorized. */
    public PositionEvidence.Fleet fleetEvidence(
        Map<UUID, String> targets,
        Instant from,
        Instant to,
        Instant asOf
    ) {
        Instant end = asOf.isAfter(to) ? to : asOf;
        Instant start = end.minus(PositionReadPolicy.FLEET_TRACK_WINDOW);
        if (from.isAfter(start)) {
            start = from;
        }
        List<PositionTarget> streams = new TreeMap<>(targets)
            .entrySet()
            .stream()
            .map(target -> new PositionTarget(target.getKey(), target.getValue()))
            .toList();
        var tracks = history(streams, start, end);
        return new PositionEvidence.Fleet(latest(streams, end), tracks);
    }

    public PositionEvidence.History history(UUID device, String source, Instant from, Instant to) {
        return history(List.of(new PositionTarget(device, source)), from, to).getFirst();
    }

    private List<PositionEvidence.History> history(
        List<PositionTarget> targets,
        Instant from,
        Instant to
    ) {
        requireRange(from, to);
        var found = repository.history(targets, from, to);
        return targets
            .stream()
            .map(target -> history(target, from, to, found.getOrDefault(target, List.of())))
            .toList();
    }

    private static PositionEvidence.History history(
        PositionTarget target,
        Instant from,
        Instant to,
        List<PositionPoint> descending
    ) {
        var points = new ArrayList<>(
            descending.subList(
                0,
                Math.min(PositionReadPolicy.MAX_HISTORY_POINTS, descending.size())
            )
        );
        Collections.reverse(points);
        return new PositionEvidence.History(
            target.deviceId(),
            target.sourceId(),
            from,
            to,
            points,
            points.size(),
            descending.size() > PositionReadPolicy.MAX_HISTORY_POINTS
        );
    }

    public PositionEvidence.Evidence evidence(
        UUID device,
        String source,
        Instant from,
        Instant to,
        Instant asOf
    ) {
        return new PositionEvidence.Evidence(
            latest(device, source, asOf.isAfter(to) ? to : asOf),
            history(device, source, from, to)
        );
    }

    public static void requireRange(Instant from, Instant to) {
        if (
            from == null ||
            to == null ||
            !from.isBefore(to) ||
            Duration.between(from, to).compareTo(PositionReadPolicy.MAX_HISTORY_RANGE) > 0
        ) {
            throw new ApplicationFailure(
                TelemetryFailure.POSITION_RANGE_INVALID,
                "Position range must be positive and at most " +
                    PositionReadPolicy.MAX_HISTORY_RANGE.toHours() +
                    " hours"
            );
        }
    }

    public PositionEvidence.Recording recordings(
        UUID device,
        String source,
        Instant from,
        Instant to,
        Instant cursor,
        int limit
    ) {
        if (
            from == null ||
            to == null ||
            !from.isBefore(to) ||
            Duration.between(from, to).compareTo(PositionReadPolicy.MAX_RECORDING_RANGE) > 0 ||
            limit < 1 ||
            limit > PositionReadPolicy.MAX_RECORDING_PAGE_POINTS ||
            (cursor != null && (cursor.isBefore(from) || !cursor.isBefore(to)))
        ) {
            throw new ApplicationFailure(
                TelemetryFailure.RECORDING_PAGE_INVALID,
                "Recordings require positive range <=31 days, cursor in range, limit 1–2000"
            );
        }
        var found = repository.recordings(
            device,
            source,
            cursor == null ? from : cursor,
            to,
            limit + 1
        );
        boolean more = found.size() > limit;
        var points = List.copyOf(found.subList(0, Math.min(limit, found.size())));
        return new PositionEvidence.Recording(
            points,
            more ? points.get(points.size() - 1).recordedAt() : null,
            more
        );
    }
}
