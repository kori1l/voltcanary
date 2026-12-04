package com.voltcanary.common.web;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.voltcanary.common.security.ResourceAction;
import com.voltcanary.common.security.WorkspaceAuthorization.Decision;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** HTTP representation retaining dotted action names outside the pure security contract. */
public record ResourceAccessDecisionResponse(
    UUID workspaceId,
    UUID accountId,
    UUID userId,
    @JsonDeserialize(using = ResourceActionJsonDeserializer.class)
    @JsonSerialize(using = ResourceActionJsonSerializer.class)
    ResourceAction action,
    Set<UUID> deviceIds,
    String fingerprint
) {
    public static ResourceAccessDecisionResponse from(Decision value) {
        return new ResourceAccessDecisionResponse(
            value.workspaceId(),
            value.accountId(),
            value.userId(),
            value.action(),
            value.deviceIds(),
            value.fingerprint()
        );
    }

    public Decision decision() {
        Objects.requireNonNull(action, "Resource action is required");
        return new Decision(workspaceId, accountId, userId, action, deviceIds, fingerprint);
    }
}
