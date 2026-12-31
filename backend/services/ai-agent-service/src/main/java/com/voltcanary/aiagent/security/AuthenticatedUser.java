package com.voltcanary.aiagent.security;

import com.voltcanary.common.security.UserRole;
import java.time.Instant;
import java.util.UUID;

public record AuthenticatedUser(UUID userId, String email, UserRole role, Instant expiresAt) {
    public AuthenticatedUser(UUID userId, String email, UserRole role) {
        this(userId, email, role, null);
    }

    public boolean expiresAfter(Instant deadline) {
        return expiresAt == null || expiresAt.isAfter(deadline);
    }

    public UUID accountId() {
        return userId;
    }

    public boolean isAdmin() {
        return role == UserRole.ADMIN;
    }
}
