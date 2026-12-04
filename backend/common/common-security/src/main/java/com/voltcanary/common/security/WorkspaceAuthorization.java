package com.voltcanary.common.security;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Explicit collaboration context; identity roles never substitute for resource capabilities. */
public interface WorkspaceAuthorization {
    record Membership(
        UUID workspaceId,
        UUID userId,
        WorkspaceRole role,
        long version,
        List<UUID> teamIds
    ) {}

    record Decision(
        UUID workspaceId,
        UUID accountId,
        UUID userId,
        ResourceAction action,
        Set<UUID> deviceIds,
        String fingerprint
    ) {}

    Decision resolve(UUID workspaceId, UUID accountId, UUID userId, ResourceAction action);
}
