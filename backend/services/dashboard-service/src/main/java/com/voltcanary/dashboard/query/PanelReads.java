package com.voltcanary.dashboard.query;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.dashboard.contract.QueryTypes.Config;
import com.voltcanary.dashboard.contract.QueryTypes.IncidentMode;
import com.voltcanary.dashboard.domain.DashboardActor;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.domain.EvidenceOwner;
import com.voltcanary.dashboard.domain.TelemetryProjection;
import com.voltcanary.dashboard.domain.WidgetType;
import com.voltcanary.dashboard.port.DashboardEvidenceReads;
import com.voltcanary.dashboard.port.DashboardEvidenceReads.ReadRequest;
import com.voltcanary.dashboard.query.WidgetQueryPreparation.Prepared;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Starts the owner reads of all panels at once and hands the panels over as their reads finish. */
@Component
@RequiredArgsConstructor
public class PanelReads {

    private static final Duration QUERY_BUDGET = Duration.ofSeconds(5);
    private static final long MIN_WAIT_NANOS = 1;

    private final WidgetManifests manifests;
    private final QueryReadScheduler scheduler;
    private final WidgetEvidenceProjection projection;

    /** The version of the tariffs or confirmed facts that a cached answer was calculated from. */
    JsonNode businessVersion(
        String authorization,
        DashboardActor actor,
        ReadRequest request,
        EvidenceOwner owner
    ) {
        return scheduler.businessVersion(authorization, actor, request, owner);
    }

    Running start(QueryRun run, List<Prepared> prepared) {
        long deadline = System.nanoTime() + QUERY_BUDGET.toNanos();
        Map<QueryReadScheduler.Key, CompletableFuture<JsonNode>> shared = new HashMap<>();
        List<Map<EvidenceOwner, CompletableFuture<JsonNode>>> pending = new ArrayList<>();
        for (Prepared panel : prepared) {
            pending.add(panel.failure() == null ? owners(run, panel, shared) : Map.of());
        }
        return new Running(pending, shared, deadline);
    }

    private Map<EvidenceOwner, CompletableFuture<JsonNode>> owners(
        QueryRun run,
        Prepared panel,
        Map<QueryReadScheduler.Key, CompletableFuture<JsonNode>> shared
    ) {
        Map<EvidenceOwner, CompletableFuture<JsonNode>> owners = new EnumMap<>(EvidenceOwner.class);
        if (panel.widget().kind().showsConfiguredEvidence()) {
            owners.put(
                EvidenceOwner.CONFIGURED,
                admitted(() ->
                    scheduler.configuredEvidence(run.authorization(), run.actor(), panel.widget())
                )
            );
            return owners;
        }
        ReadRequest read = request(run.actor(), panel);
        for (EvidenceOwner owner : projection.owners(panel.widget().type())) {
            owners.put(
                owner,
                admitted(() ->
                    scheduler.read(owner, read, run.authorization(), run.actor(), shared)
                )
            );
        }
        return owners;
    }

    private static CompletableFuture<JsonNode> admitted(
        Supplier<CompletableFuture<JsonNode>> read
    ) {
        try {
            return read.get();
        } catch (RejectedExecutionException rejected) {
            return CompletableFuture.failedFuture(
                new DashboardFailure(
                    DashboardFailureCode.DEPENDENCY_UNAVAILABLE,
                    "Read concurrency budget is busy"
                )
            );
        }
    }

    ReadRequest request(DashboardActor actor, Prepared panel) {
        Config config = panel.config();
        List<UUID> ids = panel
            .scope()
            .devices()
            .stream()
            .map(DashboardEvidenceReads.Device::id)
            .sorted()
            .toList();
        Set<String> metrics = new TreeSet<>();
        if (config.metric() != null) {
            metrics.add(config.metric());
        }
        config.series().forEach(series -> metrics.add(series.metric()));
        return new ReadRequest(
            ids,
            panel.scope().accountId(),
            panel.frame(),
            metrics,
            manifests
                .find(panel.widget().type(), panel.widget().typeVersion())
                .orElseThrow()
                .maxDetailDevices() > 0
                ? ids
                : List.of(),
            config.rows(),
            config.offset(),
            config.incidentMode() == null ? IncidentMode.ACTIVE : config.incidentMode(),
            config.series(),
            config.independentMetersConfirmed(),
            panel.scope().workspaceId(),
            projections(panel.widget().kind()),
            config.sourceId(),
            config.vehicleSources()
        );
    }

    private static Set<TelemetryProjection> projections(WidgetType type) {
        return switch (type) {
            case FLEET_COUNT, LATEST_VALUE, LOCATION_MATRIX -> Set.of(TelemetryProjection.LATEST);
            case QUALITY_AND_FRESHNESS -> Set.of(
                TelemetryProjection.LATEST,
                TelemetryProjection.QUALITY
            );
            case TIME_SERIES -> Set.of(TelemetryProjection.SERIES);
            case METRIC_SUMMARY -> Set.of(TelemetryProjection.SUMMARIES);
            default -> Set.of();
        };
    }

    /** The reads of one query. Closing it cancels whatever nobody waits for any more. */
    static final class Running implements AutoCloseable {

        private final List<Map<EvidenceOwner, CompletableFuture<JsonNode>>> pending;
        private final Map<QueryReadScheduler.Key, CompletableFuture<JsonNode>> shared;
        private final long deadline;
        private final Set<Integer> remaining = new LinkedHashSet<>();

        private Running(
            List<Map<EvidenceOwner, CompletableFuture<JsonNode>>> pending,
            Map<QueryReadScheduler.Key, CompletableFuture<JsonNode>> shared,
            long deadline
        ) {
            this.pending = pending;
            this.shared = shared;
            this.deadline = deadline;
            for (int i = 0; i < pending.size(); i++) {
                remaining.add(i);
            }
        }

        boolean hasNext() {
            return !remaining.isEmpty();
        }

        /** Index of a panel whose reads are done, or of any other panel after the deadline. */
        int next() {
            Integer ready = ready();
            if (ready == null && System.nanoTime() < deadline) {
                awaitOne(
                    remaining
                        .stream()
                        .map(i ->
                            CompletableFuture.allOf(
                                pending.get(i).values().toArray(CompletableFuture[]::new)
                            ).handle((value, error) -> null)
                        )
                        .toArray(CompletableFuture[]::new)
                );
                ready = ready();
            }
            int index = ready == null ? remaining.iterator().next() : ready;
            remaining.remove(index);
            return index;
        }

        Map<EvidenceOwner, JsonNode> evidence(int index)
            throws InterruptedException, ExecutionException, TimeoutException
        {
            Map<EvidenceOwner, JsonNode> evidence = new EnumMap<>(EvidenceOwner.class);
            for (var source : pending.get(index).entrySet()) {
                long left = deadline - System.nanoTime();
                evidence.put(
                    source.getKey(),
                    source.getValue().isDone()
                        ? source.getValue().join()
                        : source
                              .getValue()
                              .get(Math.max(MIN_WAIT_NANOS, left), TimeUnit.NANOSECONDS)
                );
            }
            return evidence;
        }

        @Override
        public void close() {
            shared.values().forEach(Running::cancel);
            pending.forEach(owners -> owners.values().forEach(Running::cancel));
        }

        /** A panel that failed in the preparation has no reads and is ready at once. */
        private Integer ready() {
            return remaining
                .stream()
                .filter(i -> pending.get(i).values().stream().allMatch(CompletableFuture::isDone))
                .findFirst()
                .orElse(null);
        }

        /** Returns at the deadline too; the caller then marks the panels that are not ready. */
        private void awaitOne(CompletableFuture<?>[] completions) {
            try {
                CompletableFuture.anyOf(completions).get(
                    Math.max(MIN_WAIT_NANOS, deadline - System.nanoTime()),
                    TimeUnit.NANOSECONDS
                );
            } catch (TimeoutException expired) {
                // Each remaining panel reports the timeout itself.
            } catch (InterruptedException interrupted) {
                throw QueryFailureDiagnostics.interrupted();
            } catch (ExecutionException impossible) {
                throw new IllegalStateException("Read completions do not fail", impossible);
            }
        }

        private static void cancel(CompletableFuture<JsonNode> future) {
            if (!future.isDone()) {
                future.cancel(true);
            }
        }
    }
}
