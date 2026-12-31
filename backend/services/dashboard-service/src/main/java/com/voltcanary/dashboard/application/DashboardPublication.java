package com.voltcanary.dashboard.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.dashboard.access.DashboardAccess;
import com.voltcanary.dashboard.domain.DashboardActor;
import com.voltcanary.dashboard.domain.DashboardCapability;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.domain.DashboardLifecycleAction;
import com.voltcanary.dashboard.domain.DashboardRecords.Dashboard;
import com.voltcanary.dashboard.domain.DashboardRecords.Draft;
import com.voltcanary.dashboard.domain.DashboardRecords.Revision;
import com.voltcanary.dashboard.domain.DashboardStatus;
import com.voltcanary.dashboard.port.DashboardStorage;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class DashboardPublication {

    private final com.voltcanary.common.web.OrganizationAudit audit;
    private final DashboardStorage storage;
    private final DashboardAccess access;
    private final DefinitionValidation validation;
    private final DefinitionBindings bindings;
    private final DashboardIdempotency idempotency;
    private final Clock clock;

    @Transactional
    public Revision publish(
        DashboardActor actor,
        String authorization,
        UUID id,
        String ifMatch,
        String key,
        JsonNode body,
        UUID draftEtag
    ) {
        access.capability(actor, id, DashboardCapability.PUBLISH);
        if (draftEtag == null) {
            throw new DashboardFailure(
                DashboardFailureCode.VALIDATION_ERROR,
                "draftEtag is required",
                "draftEtag"
            );
        }
        access.match(ifMatch, draftEtag);
        return idempotency.execute(
            actor,
            "/dashboards/" + id + "/publish",
            key,
            body,
            Revision.class,
            saved -> access.capability(actor, id, DashboardCapability.PUBLISH),
            () -> {
                storage.lockDashboard(id);
                Dashboard dashboard = access.capability(actor, id, DashboardCapability.PUBLISH);
                Draft draft = publishable(actor, authorization, dashboard, ifMatch, draftEtag);
                return append(actor, dashboard, draft);
            }
        );
    }

    /** The draft that the author has seen, with every binding authorized again. */
    private Draft publishable(
        DashboardActor actor,
        String authorization,
        Dashboard dashboard,
        String ifMatch,
        UUID draftEtag
    ) {
        UUID id = dashboard.id();
        if (dashboard.status() != DashboardStatus.ACTIVE) throw new DashboardFailure(
            DashboardFailureCode.CONFLICT,
            "Restore dashboard before publication"
        );
        Draft draft = storage.draft(id, actor.userId());
        access.match(ifMatch, draft.etag());
        if (
            !draft.etag().equals(draftEtag) || draft.baseRevision() != dashboard.publishedRevision()
        ) {
            throw new DashboardFailure(
                DashboardFailureCode.CONFLICT,
                "Draft or published revision changed"
            );
        }
        validation.validate(draft.definition());
        bindings.requireAuthorized(authorization, actor, access.context(id, draft.definition()));
        access.capability(actor, id, DashboardCapability.PUBLISH);
        return draft;
    }

    private Revision append(DashboardActor actor, Dashboard dashboard, Draft draft) {
        UUID id = dashboard.id();
        Instant now = clock.instant();
        int next = dashboard.publishedRevision() + 1;
        Revision revision = new Revision(id, next, draft.definition(), actor.userId(), now);
        storage.appendRevision(revision);
        audit.record(
            actor.organizationWorkspaceId(),
            actor.accountId(),
            actor.userId(),
            id,
            com.voltcanary.common.web.OrganizationAudit.Action.DASHBOARD_PUBLISHED,
            com.voltcanary.common.web.OrganizationAudit.Snapshot.revision(
                dashboard.publishedRevision()
            ),
            com.voltcanary.common.web.OrganizationAudit.Snapshot.revision(next)
        );
        storage.update(
            new Dashboard(
                id,
                dashboard.ownerUserId(),
                dashboard.accountId(),
                draft.definition().name(),
                draft.definition().description(),
                DashboardStatus.ACTIVE,
                next,
                draft.definition().schemaVersion(),
                dashboard.createdAt(),
                now
            )
        );
        storage.saveDraft(
            new Draft(id, actor.userId(), next, UUID.randomUUID(), draft.definition(), now)
        );
        storage.audit(actor, id, next, DashboardLifecycleAction.PUBLISHED, now);
        return revision;
    }
}
