package com.voltcanary.device.security;

import com.voltcanary.common.security.OrganizationCapability;
import java.util.UUID;

public record AuthenticatedUser(
    UUID id,
    String email,
    DeviceActorRole role,
    UUID workspaceId,
    OrganizationCapability capability
) {
    public AuthenticatedUser(UUID id, String email, DeviceActorRole role) {
        this(id, email, role, null, null);
    }
}
