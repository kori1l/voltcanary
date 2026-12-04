package com.voltcanary.identity.dto;

import com.voltcanary.common.events.identity.UserStatus;
import com.voltcanary.common.security.UserRole;
import java.util.UUID;

public record MeResponse(
    UUID id,
    String email,
    UserRole role,
    UserStatus status,
    boolean emailVerified
) {}
