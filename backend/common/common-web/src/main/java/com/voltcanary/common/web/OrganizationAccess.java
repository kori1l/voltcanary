package com.voltcanary.common.web;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.voltcanary.common.security.OrganizationCapability;
import java.util.UUID;

public record OrganizationAccess(
    UUID workspaceId,
    UUID accountId,
    UUID userId,
    @JsonDeserialize(using = OrganizationCapabilityJsonDeserializer.class)
    OrganizationCapability capability
) {
    public boolean matches(UUID workspace, UUID actor, OrganizationCapability required) {
        return (
            workspace.equals(workspaceId) &&
            actor.equals(userId) &&
            accountId != null &&
            capability == required
        );
    }

    public static String path(UUID workspace, OrganizationCapability capability) {
        return (
            "/workspaces/" +
            workspace +
            "/resource-accounts/organization/access/" +
            capability.name()
        );
    }
}
