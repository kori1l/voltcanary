package com.voltcanary.common.web;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.voltcanary.common.security.WorkspaceAuthorization.Membership;
import com.voltcanary.common.security.WorkspaceRole;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Strict HTTP decoding before membership snapshots enter authorization decisions. */
public record WorkspaceMembershipResponse(
    UUID workspaceId,
    UUID userId,
    @JsonDeserialize(using = WorkspaceRoleJsonDeserializer.class) WorkspaceRole role,
    long version,
    List<UUID> teamIds
) {
    public Membership membership() {
        Objects.requireNonNull(role, "Workspace role is required");
        return new Membership(workspaceId, userId, role, version, teamIds);
    }
}
