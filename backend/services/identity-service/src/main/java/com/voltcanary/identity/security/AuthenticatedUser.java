package com.voltcanary.identity.security;

import com.voltcanary.common.security.UserRole;
import java.util.UUID;

public record AuthenticatedUser(UUID id, String email, UserRole role) {}
