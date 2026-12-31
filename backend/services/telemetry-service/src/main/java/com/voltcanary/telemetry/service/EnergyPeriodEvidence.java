package com.voltcanary.telemetry.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.common.business.EnergyMeterDefinition;
import com.voltcanary.common.business.EnergyMeterDefinition.Method;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.telemetry.domain.EnergyCoverage;
import com.voltcanary.telemetry.domain.EnergyPeriodCalculator;
import com.voltcanary.telemetry.domain.EnergyPeriodCalculator.CounterEvent;
import com.voltcanary.telemetry.domain.EnergyPeriodCalculator.Policy;
import com.voltcanary.telemetry.domain.TelemetryFailure;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Describes the energy of selected meters within one interval. */
@Component
@RequiredArgsConstructor
public class EnergyPeriodEvidence {

    private static final double NANOS_PER_SECOND = Duration.ofSeconds(1).toNanos();

    record Meter(
        UUID deviceId,
        String name,
        UUID locationId,
        List<EnergyMeterDefinition> history,
        List<EnergyMeterWindows.Window> windows
    ) {}

    record ReadWindow(Instant from, Instant to) {}

    private final ObjectMapper mapper;
    private final EnergyPeriodCalculator calculator = new EnergyPeriodCalculator();

    ObjectNode period(
        List<Meter> meters,
        EnergyReadingIndex stored,
        ReadWindow readWindow,
        Instant from,
        Instant to,
        EnergyReadDeadline deadline
    ) {
        ObjectNode result = mapper
            .createObjectNode()
            .put("from", from.toString())
            .put("to", to.toString())
            .put("unit", "kWh")
            .put("coverageBasis", "COVERED_METER_SECONDS_OVER_EXPECTED_METER_SECONDS");
        ArrayNode devices = result.putArray("devices");
        double total = 0;
        double covered = 0;
        int withEvidence = 0;
        boolean estimate = false;
        Map<String, List<ObjectNode>> locations = new LinkedHashMap<>();
        for (Meter meter : meters) {
            deadline.check();
            ObjectNode device = device(meter, stored, readWindow, from, to, deadline);
            devices.add(device);
            covered += device.path("coveredSeconds").asDouble();
            if (device.hasNonNull("energyKWh")) {
                withEvidence++;
                total += device.path("energyKWh").asDouble();
            }
            estimate |= device.path("estimate").asBoolean();
            locations
                .computeIfAbsent(
                    meter.locationId() == null ? "UNASSIGNED" : meter.locationId().toString(),
                    ignored -> new ArrayList<>()
                )
                .add(device);
        }
        if (!Double.isFinite(total)) {
            throw new ApplicationFailure(
                TelemetryFailure.ENERGY_REQUEST_INVALID,
                "Energy total exceeds numeric bounds"
            );
        }
        double expected = seconds(from, to) * meters.size();
        if (withEvidence == 0) {
            result.putNull("energyKWh");
        } else {
            result.put("energyKWh", total);
        }
        result
            .put("coverage", EnergyCoverage.of(covered, expected).name())
            .put("coverageFraction", expected == 0 ? 0 : Math.min(1, covered / expected))
            .put("coveredMeterSeconds", covered)
            .put("expectedMeterSeconds", expected)
            .put("devicesWithEvidence", withEvidence)
            .put("evaluatedDevices", meters.size())
            .put("estimate", estimate);
        rank(devices, "energyKWh", result.putArray("energyRanking"));
        rank(devices, "maximumPowerW", result.putArray("peakRanking"));
        ArrayNode locationTotals = result.putArray("locations");
        locations.forEach((location, entries) ->
            describeLocation(locationTotals.addObject(), location, entries, seconds(from, to))
        );
        return result;
    }

    private static void rank(ArrayNode devices, String field, ArrayNode target) {
        devices
            .valueStream()
            .filter(value -> value.hasNonNull(field))
            .sorted(
                Comparator.comparingDouble((JsonNode value) -> value.path(field).asDouble())
                    .reversed()
                    .thenComparing(value -> value.path("deviceId").asText())
            )
            .forEach(target::add);
    }

    private static void describeLocation(
        ObjectNode summary,
        String location,
        List<ObjectNode> devices,
        double intervalSeconds
    ) {
        summary.put("locationId", location).put("evaluatedDevices", devices.size());
        var measured = devices
            .stream()
            .filter(value -> value.hasNonNull("energyKWh"))
            .toList();
        if (measured.isEmpty()) {
            summary.putNull("energyKWh");
        } else {
            summary.put(
                "energyKWh",
                devices
                    .stream()
                    .mapToDouble(value -> value.path("energyKWh").asDouble())
                    .sum()
            );
        }
        double seconds = devices
            .stream()
            .mapToDouble(value -> value.path("coveredSeconds").asDouble())
            .sum();
        double fraction = seconds / (intervalSeconds * devices.size());
        summary
            .put("coverageFraction", Math.min(1, fraction))
            .put("coverage", EnergyCoverage.of(fraction, 1).name());
    }

    private ObjectNode device(
        Meter meter,
        EnergyReadingIndex stored,
        ReadWindow readWindow,
        Instant from,
        Instant to,
        EnergyReadDeadline deadline
    ) {
        ObjectNode result = mapper
            .createObjectNode()
            .put("deviceId", meter.deviceId().toString())
            .put("deviceName", meter.name());
        if (meter.locationId() == null) {
            result.putNull("locationId");
        } else {
            result.put("locationId", meter.locationId().toString());
        }
        double amount = 0;
        double covered = 0;
        boolean estimate = false;
        ArrayNode epochs = result.putArray("epochs");
        var range = new PowerRange();
        for (var window : meter.windows()) {
            var epoch = window.definition();
            deadline.check();
            if (!overlaps(epoch, from, to)) {
                continue;
            }
            Instant start = epoch.effectiveFrom().isAfter(from) ? epoch.effectiveFrom() : from;
            Instant end =
                epoch.effectiveTo() != null && epoch.effectiveTo().isBefore(to)
                    ? epoch.effectiveTo()
                    : to;
            Method method = epoch.authoritativeMethod();
            var calculation = calculator.calculate(
                samples(meter, window, stored, readWindow, method),
                start,
                end,
                policy(epoch, method, counterEvents(meter, epoch))
            );
            ObjectNode evidence = mapper.valueToTree(calculation);
            evidence
                .put("revision", epoch.revision())
                .put("physicalMeterId", epoch.physicalMeterId().toString())
                .put("sourceId", epoch.sourceId())
                .put("method", method.name());
            epochs.add(evidence);
            if (calculation.energyKWh() != null) {
                amount += calculation.energyKWh();
            }
            covered += calculation.coveredSeconds();
            estimate |= calculation.estimate();
            range.include(
                calculator.calculate(
                    samples(meter, window, stored, readWindow, Method.POWER_INTEGRAL),
                    start,
                    end,
                    policy(epoch, Method.POWER_INTEGRAL, List.of())
                )
            );
        }
        if (covered == 0) {
            result.putNull("energyKWh");
        } else {
            result.put("energyKWh", amount);
        }
        double interval = seconds(from, to);
        result
            .put("coveredSeconds", covered)
            .put("intervalSeconds", interval)
            .put("coverageFraction", Math.min(1, covered / interval))
            .put("coverage", EnergyCoverage.of(covered, interval).name())
            .put("estimate", estimate);
        range.describe(result);
        return result;
    }

    private static EnergyPeriodCalculator.PreparedReadings samples(
        Meter meter,
        EnergyMeterWindows.Window window,
        EnergyReadingIndex stored,
        ReadWindow range,
        Method method
    ) {
        String metric = method == Method.COUNTER_DELTA ? "energyWh" : "activePowerW";
        return stored.slice(meter.deviceId(), window, metric, range.from(), range.to());
    }

    private static Policy policy(
        EnergyMeterDefinition epoch,
        Method method,
        List<CounterEvent> events
    ) {
        return new Policy(method, epoch.sourceId(), epoch.maxGapSeconds(), events);
    }

    /** Supplementary historical reset declarations are carried by later metadata revisions. */
    private static List<CounterEvent> counterEvents(Meter meter, EnergyMeterDefinition epoch) {
        return meter
            .history()
            .stream()
            .filter(
                version ->
                    version.physicalMeterId().equals(epoch.physicalMeterId()) &&
                    version.sourceId().equals(epoch.sourceId())
            )
            .flatMap(version -> version.counterEvents().stream())
            .map(event -> new CounterEvent(event.at(), event.kind(), event.rolloverWh()))
            .distinct()
            .toList();
    }

    /** Lowest and highest measured power over all epochs of a device. */
    private static final class PowerRange {

        private Double minimum;
        private Double maximum;
        private Instant maximumAt;

        private void include(EnergyPeriodCalculator.Result power) {
            if (
                power.minimumPowerW() != null &&
                (minimum == null || power.minimumPowerW() < minimum)
            ) {
                minimum = power.minimumPowerW();
            }
            if (
                power.maximumPowerW() != null &&
                (maximum == null || power.maximumPowerW() > maximum)
            ) {
                maximum = power.maximumPowerW();
                maximumAt = power.maximumPowerAt();
            }
        }

        private void describe(ObjectNode result) {
            result
                .put("minimumPowerW", minimum)
                .put("maximumPowerW", maximum)
                .put("maximumPowerAt", maximumAt == null ? null : maximumAt.toString());
        }
    }

    static boolean overlaps(EnergyMeterDefinition epoch, Instant from, Instant to) {
        return (
            epoch.effectiveFrom().isBefore(to) &&
            (epoch.effectiveTo() == null || epoch.effectiveTo().isAfter(from))
        );
    }

    private static double seconds(Instant from, Instant to) {
        return Duration.between(from, to).toNanos() / NANOS_PER_SECOND;
    }
}
