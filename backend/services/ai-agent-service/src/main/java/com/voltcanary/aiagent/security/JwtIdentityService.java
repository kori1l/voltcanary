package com.voltcanary.aiagent.security;

import com.voltcanary.common.security.JwtAccessTokenClaims;
import com.voltcanary.common.security.JwtAccessTokenService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class JwtIdentityService {

    private final JwtAccessTokenService accessTokenService;

    public AuthenticatedUser parseBearerToken(String authorizationHeader) {
        if (authorizationHeader == null || !authorizationHeader.startsWith("Bearer ")) {
            throw new AuthenticationFailedException("Missing bearer token");
        }
        try {
            JwtAccessTokenClaims claims = accessTokenService.validate(
                authorizationHeader.substring("Bearer ".length())
            );
            return new AuthenticatedUser(
                UUID.fromString(claims.subject()),
                claims.email(),
                claims.role(),
                claims.expiresAt()
            );
        } catch (Exception exception) {
            throw new AuthenticationFailedException("Invalid access token", exception);
        }
    }
}
