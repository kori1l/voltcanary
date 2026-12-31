package com.voltcanary.identity.security;

import com.voltcanary.common.security.JwtAccessTokenClaims;
import com.voltcanary.common.security.JwtAccessTokenService;
import com.voltcanary.identity.config.IdentityJwtProperties;
import com.voltcanary.identity.domain.User;
import com.voltcanary.identity.exception.AuthenticationFailedException;
import com.voltcanary.identity.i18n.IdentityMessages;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class JwtService {

    private final JwtAccessTokenService accessTokenService;
    private final long accessTokenTtlSeconds;

    public JwtService(JwtAccessTokenService accessTokenService, IdentityJwtProperties properties) {
        this.accessTokenService = accessTokenService;
        this.accessTokenTtlSeconds = properties.getAccessTokenTtlSeconds();
    }

    public String createAccessToken(User user) {
        return accessTokenService.create(
            user.getId().toString(),
            user.getEmail(),
            user.getRole(),
            accessTokenTtlSeconds
        );
    }

    public AuthenticatedUser parseAccessToken(String token) {
        try {
            JwtAccessTokenClaims claims = accessTokenService.validate(token);
            return new AuthenticatedUser(
                UUID.fromString(claims.subject()),
                claims.email(),
                claims.role()
            );
        } catch (IllegalArgumentException invalid) {
            throw new AuthenticationFailedException(IdentityMessages.INVALID_ACCESS_TOKEN);
        }
    }

    public AuthenticatedUser parseBearerToken(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            throw new AuthenticationFailedException(IdentityMessages.MISSING_BEARER_TOKEN);
        }
        return parseAccessToken(authorization.substring("Bearer ".length()));
    }

    public long accessTokenTtlSeconds() {
        return accessTokenTtlSeconds;
    }
}
