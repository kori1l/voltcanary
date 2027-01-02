package com.voltcanary.dashboard.query;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.web.PlatformLanguage;
import com.voltcanary.dashboard.contract.PanelStatus;
import com.voltcanary.dashboard.contract.QueryTypes.Batch;
import com.voltcanary.dashboard.contract.QueryTypes.Panel;
import com.voltcanary.dashboard.domain.DashboardActor;
import com.voltcanary.dashboard.domain.DashboardDefinition;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class DashboardWidgetQueries {

    public record Request(
        Integer revision,
        UUID draftEtag,
        JsonNode runtimeContext,
        boolean forceRefresh,
        List<String> widgetIds
    ) {
        public Request(
            Integer revision,
            UUID draftEtag,
            JsonNode runtimeContext,
            boolean forceRefresh
        ) {
            this(revision, draftEtag, runtimeContext, forceRefresh, null);
        }
    }

    private enum Mode {
        /** Checks access and configuration; reads no evidence. */
        VALIDATION,
        SAVED,
        /** Neither cached nor compacted: details of an unsaved definition cannot be opened later. */
        PREVIEW,
    }

    private static final int UNSAVED_REVISION = 0;

    private final QueryDefinitionReader definitions;
    private final WidgetQueryPreparation preparation;
    private final DashboardEvidenceExecution execution;
    private final DashboardQueryCache cache;
    private final CompactDashboardEvidence compact;
    private final ObjectMapper mapper;
    private final Clock clock;

    public Batch query(String authorization, DashboardActor actor, UUID id, Request request) {
        return query(authorization, actor, id, request, false);
    }

    public Batch query(
        String authorization,
        DashboardActor actor,
        UUID id,
        Request request,
        boolean validateOnly
    ) {
        return query(authorization, actor, id, request, validateOnly, null);
    }

    public Batch query(
        String authorization,
        DashboardActor actor,
        UUID id,
        Request request,
        boolean validateOnly,
        Consumer<Batch> progress
    ) {
        var resolved = definitions.read(actor, id, request);
        return queryDefinition(
            new QueryRun(authorization, actor, id, resolved.revision(), request, clock.instant()),
            resolved.definition(),
            validateOnly ? Mode.VALIDATION : Mode.SAVED,
            progress
        );
    }

    /** Unsaved definitions use the same scope, time, owner reads and evidence projection as saved dashboards. */
    public Batch preview(
        String authorization,
        DashboardActor actor,
        DashboardDefinition definition
    ) {
        UUID id = UUID.nameUUIDFromBytes(
            QueryHash.of(mapper, List.of("unsaved-preview", actor, definition)).getBytes(
                StandardCharsets.UTF_8
            )
        );
        return queryDefinition(
            new QueryRun(
                authorization,
                actor,
                id,
                UNSAVED_REVISION,
                new Request(null, null, null, true),
                clock.instant()
            ),
            definition,
            Mode.PREVIEW,
            null
        );
    }

    private Batch queryDefinition(
        QueryRun run,
        DashboardDefinition definition,
        Mode mode,
        Consumer<Batch> progress
    ) {
        DashboardActor actor = run.actor();
        Request request = run.request();
        var prepared = preparation.prepare(
            run.authorization(),
            actor,
            run.dashboardId(),
            request,
            definition,
            run.asOf(),
            mode == Mode.VALIDATION
        );
        if (mode == Mode.VALIDATION) {
            return execution.validation(run, prepared);
        }
        var context = execution.cacheContext(run.authorization(), actor, prepared);
        String key = QueryHash.of(
            mapper,
            List.of(
                actor,
                run.dashboardId(),
                run.revision(),
                request.draftEtag() == null ? "published" : request.draftEtag(),
                definition,
                preparation.runtime(request),
                context.fingerprint(),
                request.widgetIds() == null ? List.of() : request.widgetIds(),
                // The explanation of a panel without data is written in this language.
                PlatformLanguage.current()
            )
        );
        Batch hit = cache.find(key, actor, run.asOf(), context.safe(), request.forceRefresh());
        if (hit != null) {
            if (progress != null) {
                progress.accept(hit);
            }
            return hit;
        }
        String contextHash = QueryHash.of(mapper, List.of(key, run.asOf()));
        Batch batch = execution.query(run, contextHash, prepared, progress);
        if (
            batch
                .panels()
                .stream()
                .anyMatch(panel -> panel.status() == PanelStatus.NO_ACCESS)
        ) {
            cache.invalidate(actor);
        }
        if (mode == Mode.PREVIEW) {
            return batch;
        }
        Batch wire = compact.compact(actor, request, batch);
        if (context.safe()) {
            cache.remember(key, actor, run.asOf(), wire, sizeOf(wire));
        }
        return wire;
    }

    private int sizeOf(Batch wire) {
        try {
            return mapper.writeValueAsBytes(wire).length;
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Dashboard answer cannot be written", failure);
        }
    }

    public Panel snapshotDetails(
        String authorization,
        DashboardActor actor,
        UUID id,
        String hash,
        String widgetId
    ) {
        return compact.details(authorization, actor, id, hash, widgetId, this);
    }
}
