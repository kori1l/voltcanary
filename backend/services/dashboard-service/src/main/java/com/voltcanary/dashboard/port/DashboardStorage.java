package com.voltcanary.dashboard.port;

import com.voltcanary.dashboard.domain.DashboardActor;
import com.voltcanary.dashboard.domain.DashboardCatalogLimits;
import com.voltcanary.dashboard.domain.DashboardLifecycleAction;
import com.voltcanary.dashboard.domain.DashboardRecords.Cursor;
import com.voltcanary.dashboard.domain.DashboardRecords.Dashboard;
import com.voltcanary.dashboard.domain.DashboardRecords.Draft;
import com.voltcanary.dashboard.domain.DashboardRecords.Idempotency;
import com.voltcanary.dashboard.domain.DashboardRecords.Preferences;
import com.voltcanary.dashboard.domain.DashboardRecords.Revision;
import com.voltcanary.dashboard.domain.DashboardStatusFilter;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DashboardStorage {
    void lockActor(DashboardActor actor);

    default void lockDashboard(UUID id) {}

    long activeCount(DashboardActor actor);

    default int activeLimit(DashboardActor actor) {
        return DashboardCatalogLimits.DEFAULT_ACTIVE_QUOTA;
    }

    Optional<Dashboard> findOwned(DashboardActor actor, UUID id);

    default Optional<Dashboard> findAny(UUID id) {
        return Optional.empty();
    }

    List<Dashboard> list(
        DashboardActor actor,
        DashboardStatusFilter status,
        Cursor cursor,
        int limit
    );
    void insert(Dashboard dashboard);
    void update(Dashboard dashboard);

    default void markDeleted(UUID id, Instant at) {
        throw new UnsupportedOperationException(
            "Dashboard deletion is not supported by this storage"
        );
    }

    Draft draft(UUID id);

    default Draft draft(UUID id, UUID author) {
        return draft(id);
    }

    void saveDraft(Draft draft);
    void appendRevision(Revision revision);
    Optional<Revision> revision(UUID id, int revision);
    List<Revision> revisions(UUID id, int before, int limit);
    Optional<Preferences> preferences(DashboardActor actor);
    void savePreferences(DashboardActor actor, Preferences preferences);
    Optional<Idempotency> idempotency(
        DashboardActor actor,
        String route,
        String keyHash,
        Instant now
    );
    Optional<Idempotency> readIdempotency(
        DashboardActor actor,
        String route,
        String keyHash,
        Instant now
    );
    void saveIdempotency(DashboardActor actor, String route, String keyHash, Idempotency outcome);
    void audit(
        DashboardActor actor,
        UUID id,
        int revision,
        DashboardLifecycleAction action,
        Instant at
    );
}
