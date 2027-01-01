package com.voltcanary.dashboard.access;

import com.voltcanary.dashboard.domain.DashboardActor;
import com.voltcanary.dashboard.domain.DashboardCapability;
import com.voltcanary.dashboard.domain.DashboardDefinition;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.domain.DashboardRecords.Dashboard;
import com.voltcanary.dashboard.domain.DashboardStatus;
import com.voltcanary.dashboard.port.DashboardStorage;
import com.voltcanary.dashboard.sharing.DashboardSharing;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class DashboardAccess {

    private final DashboardStorage storage;
    private final DashboardSharing sharing;

    public Dashboard owned(DashboardActor actor, UUID id) {
        if (sharing != null && sharing.shared(id)) {
            return sharing.require(actor, id, DashboardCapability.VIEW);
        }
        return storage
            .findOwned(actor, id)
            .orElseThrow(() ->
                new DashboardFailure(DashboardFailureCode.NOT_FOUND, "Dashboard not found")
            );
    }

    public Dashboard editable(DashboardActor actor, UUID id) {
        Dashboard dashboard = capability(actor, id, DashboardCapability.EDIT);
        if (dashboard.status() != DashboardStatus.ACTIVE) {
            throw new DashboardFailure(
                DashboardFailureCode.CONFLICT,
                "Restore the dashboard before editing"
            );
        }
        return dashboard;
    }

    public Dashboard capability(DashboardActor actor, UUID id, DashboardCapability capability) {
        if (sharing != null && sharing.shared(id)) {
            return sharing.require(actor, id, capability);
        }
        return owned(actor, id);
    }

    public List<DashboardCapability> permissions(DashboardActor actor, UUID id) {
        var dashboard = owned(actor, id);
        return sharing == null
            ? DashboardCapability.allSorted()
            : sharing.permissions(actor, dashboard);
    }

    public DashboardDefinition context(UUID id, DashboardDefinition definition) {
        return sharing == null ? definition : sharing.context(id, definition);
    }

    public void bindOrganization(DashboardActor actor, Dashboard dashboard) {
        if (actor.organizationWorkspaceId() != null) {
            sharing.attachOrganization(actor, dashboard);
        }
    }

    public void quota(DashboardActor actor) {
        int limit = storage.activeLimit(actor);
        if (storage.activeCount(actor) >= limit) {
            throw new DashboardFailure(
                DashboardFailureCode.QUOTA_EXCEEDED,
                "At most " + limit + " active dashboards are allowed"
            );
        }
    }

    public void match(String supplied, UUID current) {
        if (supplied == null || supplied.isBlank()) {
            throw new DashboardFailure(
                DashboardFailureCode.PRECONDITION_REQUIRED,
                "If-Match is required"
            );
        }
        if (!supplied.equals('"' + current.toString() + '"')) {
            throw new DashboardFailure(
                DashboardFailureCode.CONFLICT,
                "Draft changed; compare the current draft before saving"
            );
        }
    }
}
