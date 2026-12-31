package com.voltcanary.telemetry.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.web.DashboardOwnerReadRequest;
import com.voltcanary.telemetry.domain.MetricCatalog;
import com.voltcanary.telemetry.domain.TelemetryFailure;
import com.voltcanary.telemetry.repository.DashboardTelemetryRepository;
import com.voltcanary.telemetry.variable.VariableDashboardSeries;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Builds one dashboard answer from a single database snapshot. */
@Service
@RequiredArgsConstructor
public class DashboardTelemetryReads {

    private static final Duration READ_BUDGET = Duration.ofSeconds(3);
    private static final String LATEST = "latest";
    private static final String SUMMARIES = "summaries";
    private static final String BASELINE_SUMMARIES = "baselineSummaries";
    private static final String QUALITY = "quality";
    private static final String SERIES = "series";

    private final DashboardTelemetryRepository repository;
    private final VariableDashboardSeries variables;
    private final ObjectMapper mapper;
    private final MetricCatalog catalog;
    private final Clock clock;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ObjectNode read(DashboardOwnerReadRequest request, List<UUID> allowed) {
        repository.limitStatementTime();
        long deadline = System.nanoTime() + READ_BUDGET.toNanos();
        ObjectNode result = describe(request, allowed);
        ArrayNode registered = result.putArray("registeredMetrics");
        catalog
            .all()
            .forEach(entry ->
                registered
                    .addObject()
                    .put("key", entry.getKey())
                    .put("unit", entry.getValue().unit())
            );
        if (allowed.isEmpty()) {
            result.putArray(LATEST);
            result.putArray(SUMMARIES);
            result.putArray(BASELINE_SUMMARIES);
            result.putArray(SERIES);
            result.putObject("measurementQualityCounts");
            result.putObject("validationFlagCounts");
            return result;
        }
        registerRequested(registered, request, allowed);
        ArrayNode latest = result.putArray(LATEST);
        if (request.projections().contains(LATEST)) {
            repository.latest(latest, request, allowed);
        }
        summaries(result, request, allowed);
        if (request.projections().contains(QUALITY)) {
            repository.quality(result, request, allowed);
        }
        ArrayNode series = result.putArray(SERIES);
        if (request.projections().contains(SERIES)) {
            series(series, request, allowed, deadline);
        }
        return result;
    }

    private ObjectNode describe(DashboardOwnerReadRequest request, List<UUID> allowed) {
        ObjectNode result = mapper.createObjectNode();
        result
            .put("requestedCount", request.deviceIds().size())
            .put("evaluatedCount", allowed.size())
            .put("deniedBindingCount", request.deviceIds().size() - allowed.size())
            .put("queryAt", clock.instant().toString())
            .put("asOf", request.time().asOf().toString())
            .put("intervalBasis", "HALF_OPEN_UTC_RECORDED_AT")
            .put("weighting", "ONE_ACCEPTED_SAMPLE_ONE_WEIGHT")
            .put("maintenancePolicy", "RAW_MEASUREMENTS_NOT_EXCLUDED")
            .put("gapPolicy", "INTERIOR_GAPS_OBSERVED_MEDIAN_WITH_900_SECOND_DEFAULT");
        result.set("authorizedDeviceIds", mapper.valueToTree(allowed));
        return result;
    }

    /** Describes the requested metrics that are missing from the catalog. */
    private void registerRequested(
        ArrayNode registered,
        DashboardOwnerReadRequest request,
        List<UUID> allowed
    ) {
        Set<String> requested = new LinkedHashSet<>(request.metrics());
        request.series().forEach(selection -> requested.add(selection.metric()));
        request
            .series()
            .stream()
            .filter(
                selection ->
                    selection.variableId() != null && allowed.contains(selection.deviceId())
            )
            .forEach(selection -> {
                registered.add(variables.metadata(selection));
                requested.remove(selection.metric());
            });
        requested.removeIf(metric -> catalog.find(metric).isPresent());
        if (!requested.isEmpty()) {
            repository.discover(registered, request.accountId(), allowed, requested);
        }
    }

    private void summaries(
        ObjectNode result,
        DashboardOwnerReadRequest request,
        List<UUID> allowed
    ) {
        var time = request.time();
        boolean requested = request.projections().contains(SUMMARIES);
        ArrayNode current = result.putArray(SUMMARIES);
        if (requested) {
            repository.summaries(current, request, allowed, time.from(), time.to());
        }
        ArrayNode baseline = result.putArray(BASELINE_SUMMARIES);
        if (requested && time.compareFrom() != null) {
            repository.summaries(baseline, request, allowed, time.compareFrom(), time.compareTo());
        }
    }

    private void series(
        ArrayNode target,
        DashboardOwnerReadRequest request,
        List<UUID> allowed,
        long deadline
    ) {
        for (DashboardOwnerReadRequest.Series selection : request.series()) {
            if (System.nanoTime() >= deadline) {
                throw new ApplicationFailure(
                    TelemetryFailure.DISPLAY_READ_BUDGET_EXCEEDED,
                    "Telemetry display read exceeded its budget"
                );
            }
            if (!allowed.contains(selection.deviceId())) {
                continue;
            }
            if (selection.variableId() == null) {
                target.add(repository.series(request, selection));
            } else {
                variables.read(request, selection).forEach(target::add);
            }
        }
    }
}
