package com.voltcanary.dashboard.query;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.web.DashboardReadPolicy;
import com.voltcanary.dashboard.contract.QueryTypes.Config;
import com.voltcanary.dashboard.contract.QueryTypes.Frame;
import com.voltcanary.dashboard.contract.QueryTypes.IncidentMode;
import com.voltcanary.dashboard.domain.DashboardActor;
import com.voltcanary.dashboard.domain.DashboardDefinition.Widget;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.domain.EvidenceOwner;
import com.voltcanary.dashboard.port.DashboardEvidenceReads;
import com.voltcanary.dashboard.port.DashboardEvidenceReads.ReadRequest;
import com.voltcanary.dashboard.port.DashboardEvidenceReads.ScopeSnapshot;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Asks the evidence owners whether they would answer a widget, before a definition is accepted. */
@Component
@RequiredArgsConstructor
public class WidgetOwnerChecks {

    private static final Duration OWNER_BUDGET = Duration.ofSeconds(5);
    private static final long UNKNOWN_EVALUATED_COUNT = -1;

    private final QueryReadScheduler scheduler;
    private final WidgetEvidenceProjection projection;
    private final ObjectMapper mapper;

    /** The checks of one definition: its widgets share one read of the metric registry. */
    Session open(String authorization, DashboardActor actor) {
        return new Session(authorization, actor);
    }

    @RequiredArgsConstructor
    final class Session {

        private final String authorization;
        private final DashboardActor actor;
        private JsonNode metricRegistry;

        void configured(Widget widget)
            throws InterruptedException, ExecutionException, TimeoutException
        {
            var ownerRead = scheduler.configuredEvidence(authorization, actor, widget);
            try {
                ConfiguredWidgetProjection.project(
                    mapper,
                    widget,
                    ownerRead.get(OWNER_BUDGET.toSeconds(), TimeUnit.SECONDS)
                );
            } catch (ExecutionException failure) {
                if (failure.getCause() instanceof DashboardFailure typed) {
                    throw typed;
                }
                throw failure;
            } finally {
                if (!ownerRead.isDone()) {
                    ownerRead.cancel(true);
                }
            }
        }

        void evidence(Widget widget, Config config, ScopeSnapshot scope, Frame frame)
            throws InterruptedException, ExecutionException, TimeoutException
        {
            switch (widget.kind()) {
                case LATEST_VALUE, METRIC_SUMMARY, TIME_SERIES -> registeredMetrics(
                    config,
                    scope,
                    frame
                );
                case ENERGY_PERIOD, PEAK_AND_RANKING -> meters(config, scope, frame);
                case VEHICLE_MAP, VEHICLE_VALUE, VEHICLE_TIMELINE -> {
                    if (!scope.devices().isEmpty()) {
                        positions(config, scope, frame);
                    }
                }
                default -> {
                }
            }
        }

        private void registeredMetrics(Config config, ScopeSnapshot scope, Frame frame)
            throws InterruptedException, ExecutionException, TimeoutException
        {
            if (metricRegistry == null) {
                metricRegistry = read(
                    EvidenceOwner.TELEMETRY,
                    new ReadRequest(
                        List.of(),
                        actor.accountId(),
                        frame,
                        Set.of(),
                        List.of(),
                        DashboardReadPolicy.MIN_ROWS,
                        DashboardReadPolicy.MIN_OFFSET,
                        IncidentMode.ACTIVE,
                        List.of()
                    )
                );
            }
            Set<String> requested = new HashSet<>();
            if (config.metric() != null) {
                requested.add(config.metric());
            }
            config.series().forEach(series -> requested.add(series.metric()));
            Set<String> registered = new HashSet<>();
            metricRegistry
                .path("registeredMetrics")
                .forEach(metric -> registered.add(metric.path("key").asText()));
            projection.registered(
                config,
                registered.containsAll(requested)
                    ? metricRegistry
                    : boundMetrics(scope, frame, requested)
            );
        }

        /** Metrics of a source-bound variable are known only together with their devices. */
        private JsonNode boundMetrics(ScopeSnapshot scope, Frame frame, Set<String> metrics)
            throws InterruptedException, ExecutionException, TimeoutException
        {
            return read(
                EvidenceOwner.TELEMETRY,
                new ReadRequest(
                    sortedIds(scope),
                    scope.accountId(),
                    frame,
                    metrics,
                    List.of(),
                    DashboardReadPolicy.MIN_ROWS,
                    DashboardReadPolicy.MIN_OFFSET,
                    IncidentMode.ACTIVE,
                    List.of(),
                    false,
                    scope.workspaceId(),
                    Set.of()
                )
            );
        }

        private void meters(Config config, ScopeSnapshot scope, Frame frame)
            throws InterruptedException, ExecutionException, TimeoutException
        {
            JsonNode validated = read(
                EvidenceOwner.ENERGY_VALIDATION,
                new ReadRequest(
                    sortedIds(scope),
                    scope.accountId(),
                    frame,
                    Set.of(),
                    List.of(),
                    config.rows(),
                    config.offset(),
                    IncidentMode.ACTIVE,
                    List.of(),
                    config.independentMetersConfirmed(),
                    scope.workspaceId()
                )
            );
            if (validated.path("deniedBindingCount").asLong() > 0) {
                throw new DashboardFailure(
                    DashboardFailureCode.NO_ACCESS,
                    "Meter resource access changed"
                );
            }
            if (
                !validated.path("validationOnly").asBoolean() ||
                validated.path("evaluatedCount").asLong(UNKNOWN_EVALUATED_COUNT) !=
                    scope.devices().size()
            ) {
                throw new DashboardFailure(
                    DashboardFailureCode.INVALID_READ_RESPONSE,
                    "Invalid meter validation response"
                );
            }
        }

        private void positions(Config config, ScopeSnapshot scope, Frame frame)
            throws InterruptedException, ExecutionException, TimeoutException
        {
            read(
                EvidenceOwner.POSITIONS,
                new ReadRequest(
                    scope.devices().stream().map(DashboardEvidenceReads.Device::id).toList(),
                    scope.accountId(),
                    frame,
                    Set.of(),
                    List.of(),
                    DashboardReadPolicy.MIN_ROWS,
                    DashboardReadPolicy.MIN_OFFSET,
                    IncidentMode.ACTIVE,
                    List.of(),
                    false,
                    scope.workspaceId(),
                    Set.of(),
                    config.sourceId(),
                    config.vehicleSources()
                )
            );
        }

        private JsonNode read(EvidenceOwner owner, ReadRequest request)
            throws InterruptedException, ExecutionException, TimeoutException
        {
            return scheduler
                .read(owner, request, authorization, actor, new HashMap<>())
                .get(OWNER_BUDGET.toSeconds(), TimeUnit.SECONDS);
        }

        private static List<UUID> sortedIds(ScopeSnapshot scope) {
            return scope
                .devices()
                .stream()
                .map(DashboardEvidenceReads.Device::id)
                .sorted()
                .toList();
        }
    }
}
