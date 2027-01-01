package com.voltcanary.dashboard.query;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.common.web.DashboardReadPolicy;
import com.voltcanary.dashboard.contract.ComparisonIntervalBasis;
import com.voltcanary.dashboard.contract.QueryTypes;
import com.voltcanary.dashboard.contract.QueryTypes.IncidentMode;
import com.voltcanary.dashboard.domain.DashboardActor;
import com.voltcanary.dashboard.domain.DashboardDefinition;
import com.voltcanary.dashboard.domain.EvidenceOwner;
import com.voltcanary.dashboard.domain.TelemetryProjection;
import com.voltcanary.dashboard.port.DashboardEvidenceReads;
import com.voltcanary.dashboard.port.DashboardEvidenceReads.ReadRequest;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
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
    private static final Duration LATEST_ONLY_LOOKBACK = Duration.ofSeconds(1);

    public record Key(EvidenceOwner owner, ReadRequest request) {}

    private final DashboardEvidenceReads reads;
    private final ExecutorService pool = new ThreadPoolExecutor(
        OWNER_READ_CONCURRENCY,
        OWNER_READ_CONCURRENCY,
        FIXED_POOL_KEEP_ALIVE_MILLIS,
        TimeUnit.MILLISECONDS,
        new ArrayBlockingQueue<>(OWNER_READ_QUEUE_CAPACITY),
        new ThreadPoolExecutor.AbortPolicy()
    );

    public JsonNode businessVersion(
        String authorization,
        DashboardActor actor,
        ReadRequest request,
        EvidenceOwner owner
    ) {
        return reads.businessVersion(authorization, actor, request, owner);
    }

    public CompletableFuture<JsonNode> configuredEvidence(
        String authorization,
        DashboardActor actor,
        DashboardDefinition.Widget widget
    ) {
        return CompletableFuture.supplyAsync(
            () ->
                switch (widget.kind()) {
                    case CONFIGURED_RECORDS -> reads.nativeRows(authorization, widget.query());
                    default -> reads.ruleMeasure(authorization, actor, widget.query());
                },
            pool
        );
    }

    public CompletableFuture<JsonNode> read(
        EvidenceOwner owner,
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
        EvidenceOwner owner,
        ReadRequest request,
        String authorization,
        DashboardActor actor
    ) {
        return switch (owner) {
            case POSITIONS -> reads.positions(authorization, actor, request);
            case TELEMETRY -> reads.telemetry(authorization, actor, request);
            case ENERGY -> reads.energy(authorization, actor, request);
            case ENERGY_VALIDATION -> reads.energyValidation(authorization, actor, request);
            case ANALYTICS -> reads.analytics(authorization, actor, request);
            case INCIDENTS -> reads.incidents(authorization, actor, request);
            case MAINTENANCE -> reads.maintenance(authorization, actor, request);
            case COST -> reads.cost(authorization, actor, request);
            case OPERATIONS -> reads.operations(authorization, actor, request);
            case CONFIGURED -> throw new IllegalArgumentException(
                "Configured evidence has no shared read"
            );
        };
    }

    private ReadRequest normalize(EvidenceOwner owner, ReadRequest request) {
        boolean paged = owner.paged();
        boolean telemetry = owner == EvidenceOwner.TELEMETRY;
        var frame = request.time();
        boolean latestOnly =
            telemetry && request.projections().equals(Set.of(TelemetryProjection.LATEST));
        boolean seriesRead =
            telemetry && request.projections().contains(TelemetryProjection.SERIES);
        if (latestOnly) {
            frame = new QueryTypes.Frame(
                frame.asOf().minus(LATEST_ONLY_LOOKBACK),
                frame.asOf(),
                frame.asOf(),
                "UTC",
                false,
                null,
                null,
                ComparisonIntervalBasis.NONE
            );
        }
        return new ReadRequest(
            request.deviceIds(),
            request.accountId(),
            frame,
            telemetry && !latestOnly ? request.metrics() : Set.of(),
            seriesRead
                ? request
                      .series()
                      .stream()
                      .map(QueryTypes.Series::deviceId)
                      .distinct()
                      .sorted()
                      .toList()
                : List.of(),
            paged ? request.rows() : DashboardReadPolicy.MIN_ROWS,
            paged ? request.offset() : DashboardReadPolicy.MIN_OFFSET,
            owner == EvidenceOwner.INCIDENTS ? request.incidentMode() : IncidentMode.ACTIVE,
            seriesRead ? request.series() : List.of(),
            owner.metered() && request.independentMetersConfirmed(),
            request.workspaceId(),
            telemetry ? request.projections() : Set.of(),
            request.sourceId(),
            request.vehicleSources()
        );
    }

    @PreDestroy
    public void close() {
        pool.shutdownNow();
    }
}
