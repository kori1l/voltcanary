package com.voltcanary.common.security;

import java.time.Instant;

public record JwtAccessTokenClaims(
    String subject,
    String email,
    UserRole role,
    String issuer,
    String audience,
    String jwtId,
    String keyId,
    Instant issuedAt,
    Instant expiresAt
) {}
