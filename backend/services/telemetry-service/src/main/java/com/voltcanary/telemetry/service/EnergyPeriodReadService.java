package com.voltcanary.telemetry.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.common.business.EnergyMeterDefinition;
import com.voltcanary.common.business.EnergyMeterDefinition.Method;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.web.DashboardEnergyBatchReadRequest;
import com.voltcanary.common.web.DashboardEnergyReadRequest;
import com.voltcanary.common.web.DashboardOwnerReadRequest;
import com.voltcanary.telemetry.domain.EnergyReadPolicy;
import com.voltcanary.telemetry.domain.TelemetryFailure;
import com.voltcanary.telemetry.repository.EnergyReadingRepository;
import com.voltcanary.telemetry.service.EnergyPeriodEvidence.Meter;
import com.voltcanary.telemetry.service.EnergyPeriodEvidence.ReadWindow;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Pure meter math composed with freshly authorized registry snapshots and raw telemetry. */
@Service
@RequiredArgsConstructor
public class EnergyPeriodReadService {

    private record Selection(List<Meter> meters, ReadWindow window) {}

    private final EnergyReadingRepository readings;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final EnergyPeriodEvidence evidence;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ObjectNode read(DashboardEnergyReadRequest request, JsonNode renewedScope) {
        var deadline = EnergyReadDeadline.start();
        var frame = request.scope().time();
        List<Meter> meters = prepare(request, renewedScope);
        Instant earliest =
            frame.compareFrom() != null && frame.compareFrom().isBefore(frame.from())
                ? frame.compareFrom()
                : frame.from();
        Instant latest =
            frame.compareTo() != null && frame.compareTo().isAfter(frame.to())
                ? frame.compareTo()
                : frame.to();
        var readWindow = window(earliest, latest, frame.asOf());
        List<EnergyReadingRepository.Range> ranges = ranges(
            meters,
            frame.from(),
            frame.to(),
            readWindow
        );
        if (frame.compareFrom() != null) {
            ranges.addAll(ranges(meters, frame.compareFrom(), frame.compareTo(), readWindow));
        }
        deadline.check();
        var stored = new EnergyReadingIndex(
            readings.readSelected(request.scope().accountId(), ranges)
        );
        ObjectNode result = mapper
            .createObjectNode()
            .put("requestedCount", request.scope().deviceIds().size())
            .put("evaluatedCount", meters.size())
            .put("deniedBindingCount", request.scope().deviceIds().size() - meters.size())
            .put("asOf", frame.asOf().toString())
            .put("queryAt", clock.instant().toString())
            .put("intervalBasis", "HALF_OPEN_UTC_RECORDED_AT")
            .put("weighting", "ELAPSED_TIME_WITHIN_STABLE_CANONICAL_METER_EPOCHS")
            .put("maintenancePolicy", "RAW_CONSUMPTION_INCLUDES_MAINTENANCE")
            .put("gapPolicy", "REGISTRY_MAX_GAP_EXCLUDED_NOT_INTERPOLATED")
            .put(
                "scopeWarning",
                "Physical identity and independence are declared registry metadata; hidden overlap is not inferred"
            )
            .put("rawSampleLimit", EnergyReadPolicy.MAX_RAW_SAMPLES);
        result.set(
            "authorizedDeviceIds",
            mapper.valueToTree(meters.stream().map(Meter::deviceId).toList())
        );
        result.set(
            "period",
            evidence.period(meters, stored, readWindow, frame.from(), frame.to(), deadline)
        );
        if (frame.compareFrom() != null) {
            result.set(
                "baseline",
                evidence.period(
                    meters,
                    stored,
                    readWindow,
                    frame.compareFrom(),
                    frame.compareTo(),
                    deadline
                )
            );
        } else {
            result.putNull("baseline");
        }
        return result;
    }

    public ObjectNode validate(DashboardEnergyReadRequest request, JsonNode renewedScope) {
        List<Meter> meters = prepare(request, renewedScope);
        ObjectNode result = mapper
            .createObjectNode()
            .put("evaluatedCount", meters.size())
            .put("deniedBindingCount", request.scope().deviceIds().size() - meters.size())
            .put("validationOnly", true);
        result.set(
            "authorizedDeviceIds",
            mapper.valueToTree(meters.stream().map(Meter::deviceId).toList())
        );
        return result;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ObjectNode readBatch(DashboardEnergyBatchReadRequest request, JsonNode renewedScope) {
        if (
            request.intervals() == null ||
            request.intervals().isEmpty() ||
            request.intervals().size() > EnergyReadPolicy.MAX_BATCH_INTERVALS
        ) {
            throw invalid(
                "Choose" +
                    EnergyReadPolicy.MIN_BATCH_INTERVALS +
                    " to" +
                    EnergyReadPolicy.MAX_BATCH_INTERVALS +
                    " energy intervals"
            );
        }
        var deadline = EnergyReadDeadline.start();
        Map<String, Selection> selections = new LinkedHashMap<>();
        List<EnergyReadingRepository.Range> ranges = new ArrayList<>();
        for (var interval : request.intervals()) {
            deadline.check();
            if (!valid(interval, request.scope()) || selections.containsKey(interval.key())) {
                throw invalid("Invalid energy batch interval");
            }
            var selection = select(request.scope(), interval, renewedScope);
            selections.put(interval.key(), selection);
            ranges.addAll(
                ranges(selection.meters(), interval.from(), interval.to(), selection.window())
            );
        }
        deadline.check();
        var stored = new EnergyReadingIndex(
            readings.readSelected(request.scope().accountId(), ranges)
        );
        ObjectNode result = mapper
            .createObjectNode()
            .put("asOf", request.scope().time().asOf().toString());
        ObjectNode intervals = result.putObject("intervals");
        for (var interval : request.intervals()) {
            deadline.check();
            var selection = selections.get(interval.key());
            var meters = selection.meters();
            ObjectNode value = mapper
                .createObjectNode()
                .put("evaluatedCount", meters.size())
                .put("deniedBindingCount", interval.deviceIds().size() - meters.size());
            value.set(
                "authorizedDeviceIds",
                mapper.valueToTree(meters.stream().map(Meter::deviceId).toList())
            );
            value.set(
                "period",
                evidence.period(
                    meters,
                    stored,
                    selection.window(),
                    interval.from(),
                    interval.to(),
                    deadline
                )
            );
            intervals.set(interval.key(), value);
        }
        return result;
    }

    private static boolean valid(
        DashboardEnergyBatchReadRequest.Interval interval,
        DashboardOwnerReadRequest scope
    ) {
        return (
            interval.key() != null &&
            interval.key().length() <= EnergyReadPolicy.MAX_INTERVAL_KEY_LENGTH &&
            interval.deviceIds() != null &&
            !interval.deviceIds().isEmpty() &&
            interval.deviceIds().size() <= EnergyReadPolicy.MAX_INTERVAL_DEVICES &&
            interval.deviceIds().stream().distinct().count() == interval.deviceIds().size() &&
            scope.deviceIds().containsAll(interval.deviceIds()) &&
            interval.from() != null &&
            interval.to() != null &&
            interval.from().isBefore(interval.to()) &&
            Duration.between(interval.from(), interval.to()).compareTo(
                EnergyReadPolicy.MAX_INTERVAL_DURATION
            ) <= 0 &&
            !interval.to().isAfter(scope.time().asOf())
        );
    }

    /** Applies the rules of a single read to the devices of one interval. */
    private Selection select(
        DashboardOwnerReadRequest scope,
        DashboardEnergyBatchReadRequest.Interval interval,
        JsonNode renewedScope
    ) {
        ObjectNode subset = mapper.createObjectNode();
        ArrayNode devices = subset.putArray("devices");
        renewedScope.path("devices").forEach(device -> {
            if (interval.deviceIds().contains(UUID.fromString(device.path("id").asText()))) {
                devices.add(device);
            }
        });
        Instant asOf = scope.time().asOf();
        var single = new DashboardEnergyReadRequest(
            new DashboardOwnerReadRequest(
                scope.userId(),
                scope.accountId(),
                interval.deviceIds(),
                new DashboardOwnerReadRequest.TimeFrame(
                    interval.from(),
                    interval.to(),
                    asOf,
                    null,
                    null
                ),
                Set.of(),
                List.of(),
                1,
                0,
                "ACTIVE",
                List.of(),
                scope.workspaceId()
            ),
            interval.independentMetersConfirmed()
        );
        return new Selection(prepare(single, subset), window(interval.from(), interval.to(), asOf));
    }

    /** Neighbouring samples outside the interval are needed to interpolate its boundaries. */
    private static ReadWindow window(Instant from, Instant to, Instant asOf) {
        Instant end = to.plus(EnergyReadPolicy.BOUNDARY_PADDING);
        return new ReadWindow(
            from.minus(EnergyReadPolicy.BOUNDARY_PADDING),
            end.isAfter(asOf) ? asOf : end
        );
    }

    private List<Meter> prepare(DashboardEnergyReadRequest request, JsonNode renewedScope) {
        var frame = request.scope().time();
        if (
            frame.to().isAfter(frame.asOf()) ||
            (frame.compareTo() != null && frame.compareTo().isAfter(frame.asOf()))
        ) {
            throw invalid("Energy periods cannot extend beyond the shared evidence watermark");
        }
        List<Meter> meters = new ArrayList<>();
        for (JsonNode device : renewedScope.path("devices")) {
            List<EnergyMeterDefinition> history = device.path("energyMeters").isArray()
                ? mapper.convertValue(
                      device.path("energyMeters"),
                      new TypeReference<List<EnergyMeterDefinition>>() {}
                  )
                : List.of();
            UUID location = device.hasNonNull("locationId")
                ? UUID.fromString(device.path("locationId").asText())
                : null;
            meters.add(
                new Meter(
                    UUID.fromString(device.path("id").asText()),
                    device.path("name").asText(),
                    location,
                    history,
                    EnergyMeterWindows.of(history)
                )
            );
        }
        if (meters.size() > 1 && !request.independentMetersConfirmed()) {
            throw invalid("Review independent physical meters before aggregating multiple devices");
        }
        validateBoundary(meters, frame.from(), frame.to());
        if (frame.compareFrom() != null) {
            validateBoundary(meters, frame.compareFrom(), frame.compareTo());
        }
        return meters;
    }

    private void validateBoundary(List<Meter> meters, Instant from, Instant to) {
        List<EnergyMeterDefinition> selected = meters
            .stream()
            .flatMap(meter -> meter.history().stream())
            .filter(epoch -> EnergyPeriodEvidence.overlaps(epoch, from, to))
            .toList();
        for (int index = 0; index < selected.size(); index++) {
            EnergyMeterDefinition left = selected.get(index);
            if (meters.size() > 1 && !left.topologyComplete()) {
                throw invalid(
                    "Meter ancestry is unresolved; select a reviewed non-overlapping boundary"
                );
            }
            for (int next = index + 1; next < selected.size(); next++) {
                EnergyMeterDefinition right = selected.get(next);
                Instant start = left.effectiveFrom().isAfter(right.effectiveFrom())
                    ? left.effectiveFrom()
                    : right.effectiveFrom();
                Instant end = left.effectiveTo() == null ? to : left.effectiveTo();
                if (right.effectiveTo() != null && right.effectiveTo().isBefore(end)) {
                    end = right.effectiveTo();
                }
                if (!start.isBefore(end)) {
                    continue;
                }
                if (
                    left.physicalMeterId().equals(right.physicalMeterId()) ||
                    left.ancestorPhysicalMeterIds().contains(right.physicalMeterId()) ||
                    right.ancestorPhysicalMeterIds().contains(left.physicalMeterId())
                ) {
                    throw invalid(
                        "Duplicate physical meter or parent/descendant overlap: choose parent or children, never both"
                    );
                }
            }
        }
    }

    private List<EnergyReadingRepository.Range> ranges(
        List<Meter> meters,
        Instant from,
        Instant to,
        ReadWindow readWindow
    ) {
        List<EnergyReadingRepository.Range> ranges = new ArrayList<>();
        for (Meter meter : meters) {
            for (var window : meter.windows()) {
                var epoch = window.definition();
                if (!EnergyPeriodEvidence.overlaps(epoch, from, to)) {
                    continue;
                }
                Instant start = readWindow.from().isAfter(window.from())
                    ? readWindow.from()
                    : window.from();
                boolean inclusive = window.to() == null || readWindow.to().isBefore(window.to());
                Instant end = inclusive ? readWindow.to() : window.to();
                if (start.isAfter(end) || (start.equals(end) && !inclusive)) {
                    continue;
                }
                ranges.add(
                    new EnergyReadingRepository.Range(
                        meter.deviceId(),
                        epoch.sourceId(),
                        "activePowerW",
                        start,
                        end,
                        inclusive
                    )
                );
                if (epoch.authoritativeMethod() == Method.COUNTER_DELTA) {
                    ranges.add(
                        new EnergyReadingRepository.Range(
                            meter.deviceId(),
                            epoch.sourceId(),
                            "energyWh",
                            start,
                            end,
                            inclusive
                        )
                    );
                }
            }
        }
        return ranges;
    }

    private static ApplicationFailure invalid(String explanation) {
        return new ApplicationFailure(TelemetryFailure.ENERGY_REQUEST_INVALID, explanation);
    }
}
