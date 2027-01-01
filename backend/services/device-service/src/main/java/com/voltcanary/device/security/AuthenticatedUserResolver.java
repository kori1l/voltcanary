package com.voltcanary.device.security;

import com.voltcanary.common.security.BearerUserIdentity;
import com.voltcanary.common.security.JwtAccessTokenClaims;
import com.voltcanary.common.security.OrganizationCapability;
import com.voltcanary.common.web.OrganizationSelection;
import com.voltcanary.device.exception.AuthenticationFailedException;
import com.voltcanary.device.i18n.DeviceMessages;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AuthenticatedUserResolver {

    public static final String USER_ID_HEADER = "X-User-Id";
    public static final String USER_EMAIL_HEADER = "X-User-Email";
    public static final String USER_ROLE_HEADER = "X-User-Role";

    private final BearerUserIdentity identity;

    public AuthenticatedUser resolve(HttpHeaders headers, OrganizationCapability capability) {
        AuthenticatedUser actor = resolve(headers);
        UUID workspace = OrganizationSelection.from(headers);
        return workspace == null
            ? actor
            : new AuthenticatedUser(actor.id(), actor.email(), actor.role(), workspace, capability);
    }

    public AuthenticatedUser resolve(HttpHeaders headers) {
        return fromBearerToken(headers.getFirst(HttpHeaders.AUTHORIZATION));
    }

    private AuthenticatedUser fromBearerToken(String authorizationHeader) {
        try {
            JwtAccessTokenClaims claims = identity.verify(authorizationHeader);
            return new AuthenticatedUser(
                UUID.fromString(claims.subject()),
                claims.email(),
                DeviceActorRole.fromUserRole(claims.role())
            );
        } catch (IllegalArgumentException exception) {
            throw new AuthenticationFailedException(DeviceMessages.INVALID_ACCESS_TOKEN);
        }
    }
}
