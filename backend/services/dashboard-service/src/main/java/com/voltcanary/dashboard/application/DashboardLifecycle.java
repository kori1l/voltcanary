package com.voltcanary.dashboard.application;

import com.voltcanary.dashboard.domain.DashboardActor;
import com.voltcanary.dashboard.domain.DashboardCapability;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardRecords.Dashboard;
import com.voltcanary.dashboard.domain.DashboardRecords.Draft;
import com.voltcanary.dashboard.domain.DashboardStatus;
import com.voltcanary.dashboard.port.DashboardStorage;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class DashboardLifecycle {

    private final DashboardStorage storage;
    private final DashboardAccess access;
    private final PersonalDashboardPreferences preferences;

    @Transactional
    public void delete(DashboardActor actor, UUID id, String ifMatch) {
        storage.lockActor(actor);
        storage.lockDashboard(id);
        Dashboard current = storage
            .findOwned(actor, id)
            .orElseThrow(() -> new DashboardFailure("NOT_FOUND", "Dashboard not found"));
        Draft draft = storage.draft(id, actor.userId());
        access.match(ifMatch, draft.etag());
        Instant now = Instant.now();
        preferences.archived(actor, id, now);
        storage.markDeleted(id, now);
        storage.audit(actor, id, current.publishedRevision(), "DELETED", now);
    }

    @Transactional
    public Dashboard transition(DashboardActor actor, UUID id, String ifMatch, boolean archive) {
        storage.lockActor(actor);
        Dashboard current = access.capability(actor, id, DashboardCapability.ARCHIVE);
        Draft draft = storage.draft(id, actor.userId());
        access.match(ifMatch, draft.etag());
        DashboardStatus nextStatus = archive ? DashboardStatus.ARCHIVED : DashboardStatus.ACTIVE;
        if (nextStatus == current.status()) {
            return current;
        }
        if (!archive) {
            access.quota(actor);
        }
        Instant now = Instant.now();
        Dashboard updated = new Dashboard(
            id,
            current.ownerUserId(),
            current.accountId(),
            current.name(),
            current.description(),
            nextStatus,
            current.publishedRevision(),
            current.schemaVersion(),
            current.createdAt(),
            now
        );
        storage.update(updated);
        storage.saveDraft(
            new Draft(
                id,
                draft.authorUserId(),
                draft.baseRevision(),
                UUID.randomUUID(),
                draft.definition(),
                now
            )
        );
        if (archive) {
            preferences.archived(actor, id, now);
        }
        storage.audit(
            actor,
            id,
            current.publishedRevision(),
            archive ? "ARCHIVED" : "RESTORED",
            now
        );
        return updated;
    }
}
