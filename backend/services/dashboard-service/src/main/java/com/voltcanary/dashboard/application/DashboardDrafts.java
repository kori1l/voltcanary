package com.voltcanary.dashboard.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.dashboard.access.DashboardAccess;
import com.voltcanary.dashboard.domain.DashboardActor;
import com.voltcanary.dashboard.domain.DashboardCapability;
import com.voltcanary.dashboard.domain.DashboardDefinition;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.domain.DashboardLifecycleAction;
import com.voltcanary.dashboard.domain.DashboardRecords.Draft;
import com.voltcanary.dashboard.domain.DashboardRecords.Revision;
import com.voltcanary.dashboard.port.DashboardStorage;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class DashboardDrafts {

    /**
     * The new content of a draft: a definition, or the revision to take it from.
     *
     * @param ifMatch version of the draft that the client changed
     */
    public record Change(
        String ifMatch,
        int baseRevision,
        DashboardDefinition definition,
        Integer sourceRevision
    ) {}

    private final DashboardStorage storage;
    private final DashboardAccess access;
    private final DefinitionValidation validation;
    private final DefinitionBindings bindings;
    private final DashboardIdempotency idempotency;
    private final Clock clock;

    @Transactional
    public Draft get(DashboardActor actor, UUID id) {
        access.capability(actor, id, DashboardCapability.EDIT);
        Draft draft = storage.draft(id, actor.userId());
        return new Draft(
            id,
            actor.userId(),
            draft.baseRevision(),
            draft.etag(),
            access.context(id, draft.definition()),
            draft.updatedAt()
        );
    }

    @Transactional
    public UUID lifecycleEtag(DashboardActor actor, UUID id) {
        access.capability(actor, id, DashboardCapability.ARCHIVE);
        return storage.draft(id, actor.userId()).etag();
    }

    @Transactional
    public Draft save(DashboardActor actor, String authorization, UUID id, Change change) {
        storage.lockActor(actor);
        var dashboard = access.editable(actor, id);
        Draft current = storage.draft(id, actor.userId());
        access.match(change.ifMatch(), current.etag());
        if (change.baseRevision() != dashboard.publishedRevision()) {
            throw new DashboardFailure(
                DashboardFailureCode.CONFLICT,
                "Published revision changed; compare before saving"
            );
        }
        DashboardDefinition chosen = access.context(
            id,
            change.sourceRevision() == null
                ? change.definition()
                : revision(actor, id, change.sourceRevision()).definition()
        );
        validation.validate(chosen);
        bindings.requireAuthorized(authorization, actor, chosen);
        Draft saved = new Draft(
            id,
            actor.userId(),
            change.baseRevision(),
            UUID.randomUUID(),
            chosen,
            clock.instant().truncatedTo(ChronoUnit.MICROS)
        );
        storage.saveDraft(saved);
        storage.audit(
            actor,
            id,
            change.baseRevision(),
            change.sourceRevision() == null
                ? DashboardLifecycleAction.DRAFT_SAVED
                : DashboardLifecycleAction.ROLLBACK_DRAFT,
            saved.updatedAt()
        );
        return saved;
    }

    /** Optional receipt for assistant/other clients; ordinary editor saves retain their existing contract. */
    @Transactional
    public Draft saveReviewed(
        DashboardActor actor,
        String authorization,
        UUID id,
        Change change,
        String key,
        JsonNode request
    ) {
        access.capability(actor, id, DashboardCapability.EDIT);
        return idempotency.execute(
            actor,
            "/dashboards/" + id + "/draft",
            key,
            request,
            Draft.class,
            saved -> {
                access.capability(actor, saved.dashboardId(), DashboardCapability.EDIT);
                bindings.requireAuthorized(authorization, actor, saved.definition());
            },
            () -> save(actor, authorization, id, change)
        );
    }

    @Transactional(readOnly = true)
    public Draft receipt(DashboardActor actor, String authorization, UUID id, String key) {
        access.capability(actor, id, DashboardCapability.EDIT);
        return idempotency
            .lookup(actor, "/dashboards/" + id + "/draft", key, Draft.class, saved -> {
                access.capability(actor, saved.dashboardId(), DashboardCapability.EDIT);
                bindings.requireAuthorized(authorization, actor, saved.definition());
            })
            .orElseThrow(() ->
                new DashboardFailure(
                    DashboardFailureCode.NOT_FOUND,
                    "Draft update receipt not found"
                )
            );
    }

    @Transactional(readOnly = true)
    public Revision revision(DashboardActor actor, UUID id, int revision) {
        access.capability(actor, id, DashboardCapability.HISTORY);
        return storage
            .revision(id, revision)
            .orElseThrow(() ->
                new DashboardFailure(DashboardFailureCode.NOT_FOUND, "Dashboard revision not found")
            );
    }

    @Transactional(readOnly = true)
    public List<Revision> revisions(DashboardActor actor, UUID id, int before, int limit) {
        access.capability(actor, id, DashboardCapability.HISTORY);
        if (before < 1 || limit < 1 || limit > 100) {
            throw new DashboardFailure(
                DashboardFailureCode.VALIDATION_ERROR,
                "Invalid revision cursor or limit",
                "limit"
            );
        }
        return storage.revisions(id, before, limit + 1);
    }
}
