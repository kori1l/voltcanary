package com.voltcanary.dashboard.query;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.dashboard.contract.PanelStatus;
import com.voltcanary.dashboard.contract.QueryTypes.Batch;
import com.voltcanary.dashboard.contract.QueryTypes.Panel;
import com.voltcanary.dashboard.domain.DashboardActor;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.domain.EvidenceOwner;
import com.voltcanary.dashboard.domain.WidgetType;
import com.voltcanary.dashboard.failure.DashboardFailureText;
import com.voltcanary.dashboard.query.WidgetQueryPreparation.Prepared;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Bounded owner reads, completion handling and result projection for already authorized widgets. */
@Component
@RequiredArgsConstructor
public class DashboardEvidenceExecution {

    private static final long NOT_CACHED_SECONDS = 0;
    private static final List<String> PROVENANCE_FIELDS = List.of(
        "queryAt",
        "asOf",
        "intervalBasis",
        "weighting",
        "maintenancePolicy",
        "gapPolicy",
        "source",
        "timeBasis",
        "listTimeBasis",
        "confidenceMeaning",
        "riskMeaning"
    );

    private final PanelReads panelReads;
    private final WidgetEvidenceProjection projection;
    private final ObjectMapper mapper;
    private final CompactDashboardEvidence compact;
    private final Clock clock;

    record CacheContext(List<Object> fingerprint, boolean safe) {}

    private List<Object> scopeFingerprint(List<Prepared> prepared) {
        List<Object> fingerprint = new ArrayList<>();
        for (Prepared panel : prepared) {
            fingerprint.add(
                panel.scope() == null
                    ? panel.failure().code()
                    : List.of(
                          panel.widget().id(),
                          panel.scope().devices(),
                          panel.scope().locations(),
                          String.valueOf(panel.scope().authorizationFingerprint())
                      )
            );
        }
        return fingerprint;
    }

    Batch validation(QueryRun run, List<Prepared> prepared) {
        var fingerprint = scopeFingerprint(prepared);
        String hash = QueryHash.of(
            mapper,
            List.of(run.actor(), run.dashboardId(), run.revision(), fingerprint, run.asOf())
        );
        return batch(
            run,
            hash,
            prepared
                .stream()
                .map(panel ->
                    panel.failure() != null
                        ? failed(panel, hash, panel.failure())
                        : new Panel(
                              panel.widget().id(),
                              PanelStatus.VALID,
                              null,
                              hash,
                              panel.frame(),
                              Math.toIntExact(panel.scope().requestedCount()),
                              Math.toIntExact(panel.scope().evaluatedCount()),
                              clock.instant(),
                              null,
                              mapper
                                  .createObjectNode()
                                  .put("validationOnly", true)
                                  .put("scopeHash", scopeHash(panel)),
                              null,
                              null
                          )
                )
                .toList()
        );
    }

    CacheContext cacheContext(String authorization, DashboardActor actor, List<Prepared> prepared) {
        var fingerprint = scopeFingerprint(prepared);
        Map<QueryReadScheduler.Key, JsonNode> businessVersions = new HashMap<>();
        boolean businessValid = true;
        for (Prepared panel : prepared) {
            EvidenceOwner owner = businessOwner(panel.widget().kind());
            if (panel.failure() != null || owner == null) {
                continue;
            }
            var read = panelReads.request(actor, panel);
            var versionKey = new QueryReadScheduler.Key(owner, read);
            try {
                JsonNode version = businessVersions.computeIfAbsent(versionKey, ignored ->
                    panelReads.businessVersion(authorization, actor, read, owner)
                );
                if (version == null) {
                    businessValid = false;
                } else {
                    fingerprint.add(List.of(panel.widget().id(), version));
                }
            } catch (DashboardFailure failure) {
                businessValid = false;
            }
        }
        boolean safe =
            businessValid &&
            prepared
                .stream()
                .noneMatch(
                    panel ->
                        panel.widget().kind().showsPositions() ||
                        panel.widget().kind().showsConfiguredEvidence()
                ) &&
            prepared
                .stream()
                .noneMatch(panel -> panel.failure() != null || panel.scope().workspaceId() != null);
        return new CacheContext(List.copyOf(fingerprint), safe);
    }

    /** Owner whose current version must match before a cached answer is used; null for the others. */
    private static EvidenceOwner businessOwner(WidgetType type) {
        return switch (type) {
            case ESTIMATED_COST -> EvidenceOwner.COST;
            case UPTIME_OR_CYCLE -> EvidenceOwner.OPERATIONS;
            default -> null;
        };
    }

    /** @param progress receives every finished panel; null when the caller waits for all of them */
    Batch query(
        QueryRun run,
        String contextHash,
        List<Prepared> prepared,
        Consumer<Batch> progress
    ) {
        List<Panel> panels = new ArrayList<>();
        try (var reads = panelReads.start(run, prepared)) {
            while (reads.hasNext()) {
                int index = reads.next();
                Panel finished = panel(run, contextHash, prepared.get(index), reads, index);
                panels.add(finished);
                if (progress != null) {
                    progress.accept(
                        compact.compact(
                            run.actor(),
                            run.request(),
                            batch(run, contextHash, List.of(finished))
                        )
                    );
                }
            }
        }
        var order = new HashMap<String, Integer>();
        for (int i = 0; i < prepared.size(); i++) {
            order.put(prepared.get(i).widget().id(), i);
        }
        panels.sort(Comparator.comparingInt(panel -> order.get(panel.widgetId())));
        return batch(run, contextHash, List.copyOf(panels));
    }

    private Panel panel(
        QueryRun run,
        String contextHash,
        Prepared panel,
        PanelReads.Running reads,
        int index
    ) {
        if (panel.failure() != null) {
            return failed(panel, contextHash, panel.failure());
        }
        try {
            return ready(panel, contextHash, reads.evidence(index));
        } catch (InterruptedException interrupted) {
            throw QueryFailureDiagnostics.interrupted();
        } catch (RuntimeException | ExecutionException | TimeoutException exception) {
            QueryFailureDiagnostics.unexpected(
                run.dashboardId(),
                panel.widget().id(),
                "project",
                exception
            );
            return failed(panel, contextHash, typed(exception));
        }
    }

    private static DashboardFailure typed(Exception exception) {
        Throwable cause = exception;
        while (cause.getCause() != null && !(cause instanceof DashboardFailure)) {
            cause = cause.getCause();
        }
        return cause instanceof DashboardFailure typed
            ? typed
            : new DashboardFailure(
                  exception instanceof TimeoutException
                      ? DashboardFailureCode.READ_TIMEOUT
                      : DashboardFailureCode.DEPENDENCY_UNAVAILABLE,
                  "Owner evidence is unavailable"
              );
    }

    private Panel ready(Prepared panel, String contextHash, Map<EvidenceOwner, JsonNode> evidence) {
        boolean configured = panel.widget().kind().showsConfiguredEvidence();
        ObjectNode data = configured
            ? ConfiguredWidgetProjection.project(
                  mapper,
                  panel.widget(),
                  evidence.get(EvidenceOwner.CONFIGURED)
              )
            : projection.project(
                  panel.widget(),
                  panel.config(),
                  panel.frame(),
                  panel.scope(),
                  evidence
              );
        return new Panel(
            panel.widget().id(),
            !configured && PanelObservation.noData(panel, data, evidence)
                ? PanelStatus.NO_DATA
                : PanelStatus.READY,
            data,
            contextHash,
            panel.frame(),
            Math.toIntExact(panel.scope().requestedCount()),
            Math.toIntExact(panel.scope().evaluatedCount()),
            clock.instant(),
            configured ? null : PanelObservation.measuredAt(panel.widget().kind(), data, evidence),
            provenance(panel, evidence),
            null,
            null
        );
    }

    /** Where the panel came from: the owners report the basis of their part, never its values. */
    private ObjectNode provenance(Prepared panel, Map<EvidenceOwner, JsonNode> evidence) {
        EvidenceConsistency consistency = switch (panel.widget().kind()) {
            case CONFIGURED_RECORDS -> EvidenceConsistency.NATIVE_TABLE_LIVE;
            case RULE_WINDOW_RESULT -> EvidenceConsistency.STORED_RULE_MEASURE;
            default -> EvidenceConsistency.OWNER_READ_SNAPSHOTS_SHARED_QUERY_ASOF;
        };
        ObjectNode provenance = mapper
            .createObjectNode()
            .put("consistency", consistency.name())
            .put("readOnly", true)
            .put(
                "cachedSnapshotMaxAgeSeconds",
                consistency == EvidenceConsistency.OWNER_READ_SNAPSHOTS_SHARED_QUERY_ASOF
                    ? CompactDashboardEvidence.SNAPSHOT_MAX_AGE.toSeconds()
                    : NOT_CACHED_SECONDS
            )
            .put("scopeHash", scopeHash(panel));
        evidence.forEach((owner, value) -> {
            ObjectNode metadata = mapper.createObjectNode();
            for (String field : PROVENANCE_FIELDS) {
                if (value.has(field)) {
                    metadata.set(field, value.get(field));
                }
            }
            provenance.set(owner.wireValue(), metadata);
        });
        return provenance;
    }

    private Batch batch(QueryRun run, String contextHash, List<Panel> panels) {
        return new Batch(
            run.dashboardId(),
            run.revision(),
            run.request().draftEtag(),
            contextHash,
            run.asOf(),
            clock.instant(),
            false,
            panels
        );
    }

    private String scopeHash(Prepared panel) {
        return QueryHash.of(
            mapper,
            List.of(
                panel.scope().devices(),
                panel.scope().locations(),
                String.valueOf(panel.scope().authorizationFingerprint())
            )
        );
    }

    private Panel failed(Prepared panel, String hash, DashboardFailure failure) {
        PanelStatus status = switch (failure.code()) {
            case UNBOUND_RESOURCE -> PanelStatus.NO_DATA;
            case NO_ACCESS -> PanelStatus.NO_ACCESS;
            case UNSUPPORTED_WIDGET -> PanelStatus.UNSUPPORTED;
            case VALIDATION_ERROR, LIMIT_EXCEEDED -> PanelStatus.INVALID;
            default -> PanelStatus.UNAVAILABLE;
        };
        return new Panel(
            panel.widget().id(),
            status,
            null,
            hash,
            panel.frame(),
            0,
            0,
            clock.instant(),
            null,
            mapper.createObjectNode().put("readOnly", true),
            failure.code().name(),
            DashboardFailureText.of(failure)
        );
    }
}
