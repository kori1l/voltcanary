package com.voltcanary.dashboard.domain;

import java.util.UUID;

public record DashboardActor(UUID userId, UUID accountId, UUID organizationWorkspaceId) {
    public DashboardActor(UUID userId, UUID accountId) {
        this(userId, accountId, null);
    }
}
