package com.voltcanary.identity.workspace;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.voltcanary.common.security.WorkspaceRole;
import com.voltcanary.common.web.WorkspaceRoleJsonDeserializer;
import java.util.List;
import java.util.UUID;

public final class WorkspaceMembership {

    private WorkspaceMembership() {}

    public record Workspace(UUID id, String name, UUID ownerUserId, long version) {}

    public record Member(UUID userId, WorkspaceRole role, WorkspaceMemberStatus status) {}

    public record Team(UUID id, String name, List<UUID> userIds) {}

    public record Snapshot(
        UUID workspaceId,
        UUID userId,
        WorkspaceRole role,
        long version,
        List<UUID> teamIds
    ) {}

    public record MemberRequest(
        UUID userId,
        @JsonDeserialize(using = WorkspaceRoleJsonDeserializer.class) WorkspaceRole role,
        boolean reviewed
    ) {}

    public record TeamRequest(String name, List<UUID> userIds, boolean reviewed) {}
}
