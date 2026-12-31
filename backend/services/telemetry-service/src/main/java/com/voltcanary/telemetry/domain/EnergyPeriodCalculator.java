package com.voltcanary.telemetry.domain;

import com.voltcanary.common.business.EnergyMeterDefinition.EventKind;
import com.voltcanary.common.business.EnergyMeterDefinition.Method;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Consumes qualified recorded samples, never display bins or maintenance-filtered data. */
public final class EnergyPeriodCalculator {

    private static final double WATT_HOURS_PER_KILOWATT_HOUR = 1000;
    private static final double SECONDS_PER_HOUR = 3600;

    public record Reading(
        Instant measuredAt,
        double value,
        String unit,
        String sourceId,
        String quality
    ) {}

    public record CounterEvent(Instant at, EventKind kind, Double rolloverWh) {}

    public record Policy(
        Method method,
        String sourceId,
        long maxGapSeconds,
        List<CounterEvent> events
    ) {
        public Policy {
            if (
                method == null ||
                sourceId == null ||
                sourceId.isBlank() ||
                maxGapSeconds < 1 ||
                maxGapSeconds > 86400
            ) {
                throw new IllegalArgumentException(
                    "A canonical method/source and bounded gap tolerance are required"
                );
            }
            events = events == null ? List.of() : List.copyOf(events);
            for (CounterEvent event : events) {
                if (
                    event == null ||
                    event.at() == null ||
                    event.kind() == null ||
                    (event.kind() == EventKind.ROLLOVER &&
                        (event.rolloverWh() == null ||
                            !Double.isFinite(event.rolloverWh()) ||
                            event.rolloverWh() <= 0))
                ) {
                    throw new IllegalArgumentException(
                        "Counter events require explicit time/kind and rollover modulus"
                    );
                }
            }
        }
    }

    public record Result(
        Double energyKWh,
        String coverage,
        double coveredSeconds,
        double intervalSeconds,
        double coverageFraction,
        int acceptedSamples,
        int excludedSamples,
        int duplicateSamples,
        int conflictingTimestamps,
        int excessiveGaps,
        int resetIntervals,
        int rolloverIntervals,
        Double minimumPowerW,
        Double maximumPowerW,
        Instant maximumPowerAt,
        Instant measuredAt,
        boolean estimate,
        String boundaryPolicy,
        String qualityPolicy,
        String maintenancePolicy
    ) {}

    private record Point(Instant at, double value, boolean valid) {}

    /** Immutable normalization shared by intervals; quality totals cover the full selected read window. */
    public static final class PreparedReadings {

        private final List<Point> points;
        private final int[][] totals;
        private final int first;
        private final int last;
        private final int extraExcluded;
        private final Method method;
        private final String sourceId;

        private PreparedReadings(
            List<Point> points,
            int[][] totals,
            int first,
            int last,
            int extraExcluded,
            Method method,
            String sourceId
        ) {
            this.points = points;
            this.totals = totals;
            this.first = first;
            this.last = last;
            this.extraExcluded = extraExcluded;
            this.method = method;
            this.sourceId = sourceId;
        }

        public PreparedReadings between(Instant from, Instant to, boolean inclusiveEnd) {
            int start = Math.max(first, bound(points, from, false));
            int end = Math.min(last, bound(points, to, inclusiveEnd));
            return new PreparedReadings(
                points,
                totals,
                start,
                Math.max(start, end),
                extraExcluded,
                method,
                sourceId
            );
        }

        private int total(int kind) {
            return totals[kind][last] - totals[kind][first];
        }
    }

    public Result calculate(List<Reading> readings, Instant from, Instant to, Policy policy) {
        if (
            readings == null ||
            from == null ||
            to == null ||
            !from.isBefore(to) ||
            Duration.between(from, to).compareTo(Duration.ofDays(31)) > 0
        ) {
            throw new IllegalArgumentException(
                "A half-open interval of at most31 days is required"
            );
        }
        return calculate(prepare(readings, policy.method(), policy.sourceId()), from, to, policy);
    }

    public PreparedReadings prepare(List<Reading> readings, Method method, String sourceId) {
        Map<Instant, Point> normalized = new TreeMap<>();
        Map<Instant, int[]> counts = new HashMap<>();
        int extraExcluded = 0;
        Set<Instant> conflicts = new HashSet<>();
        for (Reading reading : readings) {
            if (
                reading == null ||
                reading.measuredAt() == null ||
                !sourceId.equals(reading.sourceId())
            ) {
                extraExcluded++;
                continue;
            }
            int[] count = counts.computeIfAbsent(reading.measuredAt(), ignored -> new int[2]);
            Double value = canonical(reading, method);
            boolean qualified = value != null && QualityFlag.OK.name().equals(reading.quality());
            if (!qualified) {
                count[0]++;
            }
            Point previous = normalized.get(reading.measuredAt());
            Point current = new Point(reading.measuredAt(), qualified ? value : 0, qualified);
            if (previous == null) {
                normalized.put(current.at(), current);
            } else {
                count[1]++;
                if (previous.valid() && current.valid() && previous.value() != current.value()) {
                    normalized.put(current.at(), new Point(current.at(), 0, false));
                    conflicts.add(current.at());
                } else if (!previous.valid() && current.valid()) {
                    // A conflicting timestamp must never become valid because another duplicate arrives.
                    if (!conflicts.contains(current.at())) {
                        normalized.put(current.at(), current);
                    }
                }
            }
        }
        List<Point> points = new ArrayList<>(normalized.values());
        int[][] totals = new int[3][points.size() + 1];
        for (int index = 0; index < points.size(); index++) {
            Instant time = points.get(index).at();
            int[] count = counts.get(time);
            totals[0][index + 1] = totals[0][index] + count[0];
            totals[1][index + 1] = totals[1][index] + count[1];
            totals[2][index + 1] = totals[2][index] + (conflicts.contains(time) ? 1 : 0);
        }
        return new PreparedReadings(
            List.copyOf(points),
            totals,
            0,
            points.size(),
            extraExcluded,
            method,
            sourceId
        );
    }

    public Result calculate(PreparedReadings readings, Instant from, Instant to, Policy policy) {
        if (
            readings == null ||
            from == null ||
            to == null ||
            !from.isBefore(to) ||
            Duration.between(from, to).compareTo(Duration.ofDays(31)) > 0 ||
            readings.method != policy.method() ||
            !readings.sourceId.equals(policy.sourceId())
        ) {
            throw new IllegalArgumentException(
                "Prepared stream and interval must match the canonical policy"
            );
        }
        int first = Math.max(readings.first, bound(readings.points, from, false) - 1);
        int last = Math.min(readings.last, bound(readings.points, to, true) + 1);
        List<Point> points = readings.points.subList(first, Math.max(first, last));
        var samples = new Samples();
        for (Point point : points) {
            if (point.valid() && !point.at().isBefore(from) && point.at().isBefore(to)) {
                samples.accept(point, policy.method());
            }
        }
        var energy = new Energy(from, to, policy);
        for (int index = 1; index < points.size(); index++) {
            energy.add(points.get(index - 1), points.get(index));
        }
        double interval = seconds(from, to);
        return new Result(
            energy.covered == 0 ? null : energy.wattHours / WATT_HOURS_PER_KILOWATT_HOUR,
            EnergyCoverage.of(energy.covered, interval).name(),
            energy.covered,
            interval,
            Math.min(1, energy.covered / interval),
            samples.accepted,
            readings.total(0) + readings.extraExcluded,
            readings.total(1),
            readings.total(2),
            energy.gaps,
            energy.resets,
            energy.rollovers,
            samples.minimum,
            samples.maximum,
            samples.maximumAt,
            samples.measuredAt,
            policy.method() == Method.POWER_INTEGRAL || energy.interpolatedBoundary,
            "LINEAR_BRACKETING_WITHIN_MAX_GAP_HALF_OPEN_UTC",
            "OK_ONLY_CONFLICTS_ARE_BARRIERS",
            "RAW_CONSUMPTION_INCLUDES_MAINTENANCE"
        );
    }

    /** Statistics of the accepted samples inside the interval. */
    private static final class Samples {

        private int accepted;
        private Double minimum;
        private Double maximum;
        private Instant maximumAt;
        private Instant measuredAt;

        private void accept(Point point, Method method) {
            accepted++;
            measuredAt = point.at();
            if (method != Method.POWER_INTEGRAL) {
                return;
            }
            if (minimum == null || point.value() < minimum) {
                minimum = point.value();
            }
            if (maximum == null || point.value() > maximum) {
                maximum = point.value();
                maximumAt = point.at();
            }
        }
    }

    /** Energy between neighbouring samples, cut to the interval. */
    private static final class Energy {

        private final Instant from;
        private final Instant to;
        private final Policy policy;
        private double wattHours;
        private double covered;
        private boolean interpolatedBoundary;
        private int gaps;
        private int resets;
        private int rollovers;

        private Energy(Instant from, Instant to, Policy policy) {
            this.from = from;
            this.to = to;
            this.policy = policy;
        }

        private void add(Point left, Point right) {
            Instant start = left.at().isBefore(from) ? from : left.at();
            Instant end = right.at().isAfter(to) ? to : right.at();
            if (!start.isBefore(end) || !left.valid() || !right.valid()) {
                return;
            }
            double span = seconds(left.at(), right.at());
            if (span > policy.maxGapSeconds()) {
                gaps++;
                return;
            }
            double duration = seconds(start, end);
            double startFraction = seconds(left.at(), start) / span;
            double endFraction = seconds(left.at(), end) / span;
            double amount;
            if (policy.method() == Method.COUNTER_DELTA) {
                Double delta = counterDelta(left, right);
                if (delta == null) {
                    return;
                }
                amount = delta * (endFraction - startFraction);
            } else {
                double startPower = left.value() + (right.value() - left.value()) * startFraction;
                double endPower = left.value() + (right.value() - left.value()) * endFraction;
                amount = ((startPower / 2 + endPower / 2) * duration) / SECONDS_PER_HOUR;
            }
            if (!Double.isFinite(amount) || !Double.isFinite(wattHours + amount)) {
                throw new IllegalArgumentException("Energy calculation exceeds its numeric bounds");
            }
            wattHours += amount;
            covered += duration;
            interpolatedBoundary |= startFraction > 0 || endFraction < 1;
        }

        /** Null means that a reset makes the difference unusable. */
        private Double counterDelta(Point left, Point right) {
            List<CounterEvent> events = policy
                .events()
                .stream()
                .filter(event -> event.at().isAfter(left.at()) && !event.at().isAfter(right.at()))
                .toList();
            double delta = right.value() - left.value();
            if (
                events.size() == 1 &&
                events.getFirst().kind() == EventKind.ROLLOVER &&
                delta < 0 &&
                left.value() < events.getFirst().rolloverWh() &&
                right.value() < events.getFirst().rolloverWh()
            ) {
                rollovers++;
                return delta + events.getFirst().rolloverWh();
            }
            if (!events.isEmpty() || delta < 0) {
                resets++;
                return null;
            }
            return delta;
        }
    }

    private static int bound(List<Point> points, Instant time, boolean afterEqual) {
        int low = 0;
        int high = points.size();
        while (low < high) {
            int middle = (low + high) >>> 1;
            int comparison = points.get(middle).at().compareTo(time);
            if (comparison < 0 || (afterEqual && comparison == 0)) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low;
    }

    private Double canonical(Reading reading, Method method) {
        if (!Double.isFinite(reading.value()) || reading.value() < 0) {
            return null;
        }
        double scale = switch (String.valueOf(reading.unit())) {
            case "Wh" -> method == Method.COUNTER_DELTA ? 1 : 0;
            case "kWh" -> method == Method.COUNTER_DELTA ? 1000 : 0;
            case "W" -> method == Method.POWER_INTEGRAL ? 1 : 0;
            case "kW" -> method == Method.POWER_INTEGRAL ? 1000 : 0;
            default -> 0;
        };
        double value = reading.value() * scale;
        return scale > 0 && Double.isFinite(value) ? value : null;
    }

    private static double seconds(Instant from, Instant to) {
        return Duration.between(from, to).toNanos() / 1_000_000_000d;
    }
}
