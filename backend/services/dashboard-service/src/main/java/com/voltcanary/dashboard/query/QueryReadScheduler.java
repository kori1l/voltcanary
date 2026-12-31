package com.voltcanary.dashboard.query;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.common.web.DashboardReadPolicy;
import com.voltcanary.dashboard.contract.ComparisonIntervalBasis;
import com.voltcanary.dashboard.contract.QueryTypes;
import com.voltcanary.dashboard.contract.QueryTypes.IncidentMode;
import com.voltcanary.dashboard.domain.DashboardActor;
import com.voltcanary.dashboard.port.DashboardEvidenceReads;
import com.voltcanary.dashboard.port.DashboardEvidenceReads.ReadRequest;
import jakarta.annotation.PreDestroy;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Six owner reads at most, shared by every query in this JVM; request-local single flight. */
@Component
@RequiredArgsConstructor
public class QueryReadScheduler {

    private static final int OWNER_READ_CONCURRENCY = 6;
    private static final int OWNER_READ_QUEUE_CAPACITY = 144;
    private static final long FIXED_POOL_KEEP_ALIVE_MILLIS = 0;
    private static final java.time.Duration LATEST_ONLY_LOOKBACK = java.time.Duration.ofSeconds(1);

    public record Key(String owner, ReadRequest request) {}

    private final DashboardEvidenceReads reads;
    private final ExecutorService pool = new java.util.concurrent.ThreadPoolExecutor(
        OWNER_READ_CONCURRENCY,
        OWNER_READ_CONCURRENCY,
        FIXED_POOL_KEEP_ALIVE_MILLIS,
        TimeUnit.MILLISECONDS,
        new java.util.concurrent.ArrayBlockingQueue<>(OWNER_READ_QUEUE_CAPACITY),
        new java.util.concurrent.ThreadPoolExecutor.AbortPolicy()
    );

    public JsonNode businessVersion(
        String authorization,
        DashboardActor actor,
        ReadRequest request,
        String owner
    ) {
        return reads.businessVersion(authorization, actor, request, owner);
    }

    public CompletableFuture<JsonNode> configuredEvidence(
        String authorization,
        DashboardActor actor,
        com.voltcanary.dashboard.domain.DashboardDefinition.Widget widget
    ) {
        return CompletableFuture.supplyAsync(
            () ->
                switch (widget.type()) {
                    case NativeDashboardRows.TYPE -> reads.nativeRows(
                        authorization,
                        widget.query()
                    );
                    default -> reads.ruleMeasure(authorization, actor, widget.query());
                },
            pool
        );
    }

    public CompletableFuture<JsonNode> read(
        String owner,
        ReadRequest request,
        String authorization,
        DashboardActor actor,
        Map<Key, CompletableFuture<JsonNode>> memo
    ) {
        ReadRequest normalized = normalize(owner, request);
        return memo.computeIfAbsent(new Key(owner, normalized), key ->
            CompletableFuture.supplyAsync(
                () -> execute(owner, normalized, authorization, actor),
                pool
            )
        );
    }

    private JsonNode execute(
        String owner,
        ReadRequest request,
        String authorization,
        DashboardActor actor
    ) {
        return switch (owner) {
            case "positions" -> reads.positions(authorization, actor, request);
            case "telemetry" -> reads.telemetry(authorization, actor, request);
            case "energy" -> reads.energy(authorization, actor, request);
            case "energy-validation" -> reads.energyValidation(authorization, actor, request);
            case "analytics" -> reads.analytics(authorization, actor, request);
            case "incidents" -> reads.incidents(authorization, actor, request);
            case "maintenance" -> reads.maintenance(authorization, actor, request);
            case "cost" -> reads.cost(authorization, actor, request);
            case "operations" -> reads.operations(authorization, actor, request);
            default -> throw new IllegalArgumentException("Unknown read owner");
        };
    }

    private ReadRequest normalize(String owner, ReadRequest request) {
        boolean paged = java.util.List.of("incidents", "maintenance").contains(owner);
        boolean telemetry = "telemetry".equals(owner);
        var frame = request.time();
        boolean latestOnly = telemetry && request.projections().equals(java.util.Set.of("latest"));
        boolean seriesRead = telemetry && request.projections().contains("series");
        if (latestOnly) frame = new com.voltcanary.dashboard.contract.QueryTypes.Frame(
            frame.asOf().minus(LATEST_ONLY_LOOKBACK),
            frame.asOf(),
            frame.asOf(),
            "UTC",
            false,
            null,
            null,
            ComparisonIntervalBasis.NONE
        );
        return new ReadRequest(
            request.deviceIds(),
            request.accountId(),
            frame,
            telemetry && !latestOnly ? request.metrics() : java.util.Set.of(),
            seriesRead
                ? request
                      .series()
                      .stream()
                      .map(QueryTypes.Series::deviceId)
                      .distinct()
                      .sorted()
                      .toList()
                : java.util.List.of(),
            paged ? request.rows() : DashboardReadPolicy.MIN_ROWS,
            paged ? request.offset() : DashboardReadPolicy.MIN_OFFSET,
            "incidents".equals(owner) ? request.incidentMode() : IncidentMode.ACTIVE,
            seriesRead ? request.series() : java.util.List.of(),
            java.util.List.of("energy", "energy-validation", "cost", "operations").contains(
                owner
            ) && request.independentMetersConfirmed(),
            request.workspaceId(),
            telemetry ? request.projections() : java.util.Set.of(),
            request.sourceId(),
            request.vehicleSources()
        );
    }

    @PreDestroy
    public void close() {
        pool.shutdownNow();
    }
}
