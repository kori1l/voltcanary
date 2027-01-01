package com.voltcanary.dashboard.query;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.dashboard.contract.PanelStatus;
import com.voltcanary.dashboard.contract.QueryTypes;
import com.voltcanary.dashboard.domain.DashboardActor;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.domain.EvidenceOwner;
import com.voltcanary.dashboard.domain.WidgetType;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Wire projection and short-lived information snapshots; no public evidence cache. */
@Component
@RequiredArgsConstructor
public class CompactDashboardEvidence {

    static final Duration SNAPSHOT_MAX_AGE = Duration.ofSeconds(30);
    private static final int MAX_SNAPSHOTS = 32;
    private static final int MAX_SNAPSHOT_BYTES = 8_000_000;
    private static final int MAX_TOTAL_SNAPSHOT_BYTES = 32_000_000;
    private static final Set<String> SHARED_FIELDS = Set.of("devices", "locations", "sources");
    private static final Set<String> METADATA_FIELDS = Set.of(
        "queryAt",
        "asOf",
        "intervalBasis",
        "weighting",
        "maintenancePolicy",
        "gapPolicy",
        "timeBasis",
        "listTimeBasis",
        "total",
        "hasNext",
        "counts",
        "byDevice",
        "measurementQualityCounts",
        "validationFlagCounts",
        "validationFlagTimeBasis"
    );
    private static final Set<String> LISTED_OWNERS = Set.of(
        EvidenceOwner.INCIDENTS.wireValue(),
        EvidenceOwner.MAINTENANCE.wireValue()
    );

    private record Snapshot(
        DashboardActor actor,
        DashboardWidgetQueries.Request request,
        QueryTypes.Batch batch,
        int bytes
    ) {}

    private final ObjectMapper mapper;
    private final Clock clock;
    private final Map<String, Snapshot> snapshots = new LinkedHashMap<>();

    public QueryTypes.Batch compact(
        DashboardActor actor,
        DashboardWidgetQueries.Request request,
        QueryTypes.Batch batch
    ) {
        if (!batch.scopes().isEmpty()) {
            return batch;
        }
        Map<String, JsonNode> scopes = new LinkedHashMap<>();
        List<QueryTypes.Panel> panels = batch
            .panels()
            .stream()
            .map(panel -> panel.data() == null ? panel : compact(panel, scopes))
            .toList();
        QueryTypes.Batch remembered = remember(actor, request, batch);
        return new QueryTypes.Batch(
            remembered.dashboardId(),
            remembered.revision(),
            remembered.draftEtag(),
            remembered.contextHash(),
            remembered.asOf(),
            remembered.returnedAt(),
            remembered.cached(),
            panels,
            scopes
        );
    }

    /** Moves the device list of the panel to the shared scopes and drops the raw owner rows. */
    private QueryTypes.Panel compact(QueryTypes.Panel panel, Map<String, JsonNode> scopes) {
        ObjectNode data = mapper.createObjectNode();
        panel
            .data()
            .fields()
            .forEachRemaining(field -> {
                if (!SHARED_FIELDS.contains(field.getKey())) {
                    data.set(field.getKey(), field.getValue());
                }
            });
        if (WidgetType.of(data.path("widgetType").asText()) != WidgetType.CONTEXT_NOTE) {
            ObjectNode scope = mapper.createObjectNode();
            scope.set("devices", panel.data().path("devices"));
            scope.set("locations", panel.data().path("locations"));
            String key = QueryHash.of(mapper, scope);
            scopes.putIfAbsent(key, scope);
            data.put("scopeRef", key);
        }
        ObjectNode sources = mapper.createObjectNode();
        panel
            .data()
            .path("sources")
            .fields()
            .forEachRemaining(entry ->
                sources.set(entry.getKey(), metadata(entry.getKey(), entry.getValue()))
            );
        data.set("sources", sources);
        return new QueryTypes.Panel(
            panel.widgetId(),
            panel.status(),
            data,
            panel.contextHash(),
            panel.time(),
            panel.requestedCount(),
            panel.evaluatedCount(),
            panel.receivedAt(),
            panel.measuredAt(),
            panel.provenance(),
            panel.errorCode(),
            panel.explanation()
        );
    }

    private ObjectNode metadata(String owner, JsonNode source) {
        ObjectNode metadata = mapper.createObjectNode();
        source.fields().forEachRemaining(field -> {
            if (
                METADATA_FIELDS.contains(field.getKey()) ||
                (LISTED_OWNERS.contains(owner) && "rows".equals(field.getKey()))
            ) {
                metadata.set(field.getKey(), field.getValue());
            }
        });
        return metadata;
    }

    /** Keeps the full batch for the source details; panels of one context arrive in several parts. */
    private QueryTypes.Batch remember(
        DashboardActor actor,
        DashboardWidgetQueries.Request request,
        QueryTypes.Batch batch
    ) {
        int bytes = size(batch);
        synchronized (snapshots) {
            snapshots.values().removeIf(snapshot -> expired(snapshot.batch()));
            QueryTypes.Batch complete = batch;
            Snapshot previous = snapshots.get(batch.contextHash());
            if (previous != null && previous.actor().equals(actor)) {
                complete = merged(previous.batch(), batch);
                bytes = size(complete);
                snapshots.remove(batch.contextHash());
            }
            if (bytes <= MAX_SNAPSHOT_BYTES) {
                while (
                    !snapshots.isEmpty() &&
                    (snapshots.size() >= MAX_SNAPSHOTS ||
                        snapshots.values().stream().mapToLong(Snapshot::bytes).sum() + bytes >
                            MAX_TOTAL_SNAPSHOT_BYTES)
                ) {
                    snapshots.remove(snapshots.keySet().iterator().next());
                }
                snapshots.put(batch.contextHash(), new Snapshot(actor, request, complete, bytes));
            }
            return complete;
        }
    }

    private static QueryTypes.Batch merged(QueryTypes.Batch previous, QueryTypes.Batch next) {
        var panels = new LinkedHashMap<String, QueryTypes.Panel>();
        previous.panels().forEach(panel -> panels.put(panel.widgetId(), panel));
        next.panels().forEach(panel -> panels.put(panel.widgetId(), panel));
        return new QueryTypes.Batch(
            next.dashboardId(),
            next.revision(),
            next.draftEtag(),
            next.contextHash(),
            next.asOf(),
            next.returnedAt(),
            next.cached(),
            List.copyOf(panels.values())
        );
    }

    private int size(QueryTypes.Batch batch) {
        try {
            return mapper.writeValueAsBytes(batch).length;
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private boolean expired(QueryTypes.Batch batch) {
        return batch.asOf().plus(SNAPSHOT_MAX_AGE).isBefore(clock.instant());
    }

    public QueryTypes.Panel details(
        String authorization,
        DashboardActor actor,
        UUID id,
        String hash,
        String widgetId,
        DashboardWidgetQueries queries
    ) {
        Snapshot snapshot;
        synchronized (snapshots) {
            snapshot = snapshots.get(hash);
        }
        if (
            snapshot == null ||
            !snapshot.actor().equals(actor) ||
            !snapshot.batch().dashboardId().equals(id) ||
            expired(snapshot.batch())
        ) {
            throw new DashboardFailure(
                DashboardFailureCode.SNAPSHOT_EXPIRED,
                "Refresh the dashboard before opening source information"
            );
        }
        var request = snapshot.request();
        var renewed = queries.query(
            authorization,
            actor,
            id,
            new DashboardWidgetQueries.Request(
                request.revision(),
                request.draftEtag(),
                request.runtimeContext(),
                false,
                List.of(widgetId)
            ),
            true
        );
        var panel = snapshot
            .batch()
            .panels()
            .stream()
            .filter(value -> value.widgetId().equals(widgetId))
            .findFirst()
            .orElseThrow(() ->
                new DashboardFailure(DashboardFailureCode.NO_ACCESS, "Panel is unavailable")
            );
        if (
            renewed.panels().size() != 1 ||
            renewed.panels().getFirst().status() != PanelStatus.VALID ||
            !panel
                .provenance()
                .path("scopeHash")
                .equals(renewed.panels().getFirst().provenance().path("scopeHash"))
        ) {
            synchronized (snapshots) {
                snapshots.remove(hash);
            }
            throw new DashboardFailure(
                DashboardFailureCode.NO_ACCESS,
                "Snapshot resource access changed"
            );
        }
        return panel;
    }
}
