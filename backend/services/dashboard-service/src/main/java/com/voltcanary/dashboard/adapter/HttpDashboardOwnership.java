package com.voltcanary.dashboard.adapter;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.common.events.identity.UserStatus;
import com.voltcanary.common.security.JwtAccessTokenClaims;
import com.voltcanary.common.security.JwtAccessTokenService;
import com.voltcanary.common.security.OrganizationCapability;
import com.voltcanary.common.web.InternalServiceToken;
import com.voltcanary.common.web.OrganizationAccess;
import com.voltcanary.common.web.OrganizationSelection;
import com.voltcanary.dashboard.config.DashboardHttpProperties;
import com.voltcanary.dashboard.config.DashboardReadProperties;
import com.voltcanary.dashboard.domain.DashboardActor;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.port.DashboardEvidenceReads;
import com.voltcanary.dashboard.port.DashboardOwnership;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class HttpDashboardOwnership implements DashboardOwnership {

    private static final String BEARER_PREFIX = "Bearer ";
    private static final String READABLE_RESOURCES_PATH = "/internal/dashboard/readable-resources";

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record IdentitySnapshot(UUID id, UserStatus status) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record AccountSnapshot(UUID id, UUID userId, AccountStatus status) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ReadableResources(Set<UUID> deviceIds, Set<UUID> locationIds) {}

    private final DashboardHttpProperties properties;
    private final DashboardReadProperties internal;
    private final JwtAccessTokenService jwt;
    private final ObjectMapper mapper;
    private final HttpClient client;
    private final DashboardEvidenceReads evidenceReads;

    public HttpDashboardOwnership(
        DashboardHttpProperties properties,
        DashboardReadProperties internal,
        JwtAccessTokenService jwt,
        ObjectMapper mapper,
        DashboardEvidenceReads evidenceReads
    ) {
        this.properties = properties;
        this.internal = internal;
        this.jwt = jwt;
        this.mapper = mapper;
        this.client = HttpClient.newBuilder().connectTimeout(properties.ownershipTimeout()).build();
        this.evidenceReads = evidenceReads;
    }

    @Override
    public DashboardActor resolveReadOnly(String authorization) {
        UUID userId = authenticatedId(authorization);
        IdentitySnapshot identity = decode(
            read(properties.identityBaseUrl(), "/auth/me", authorization),
            IdentitySnapshot.class
        );
        if (!userId.equals(identity.id()) || identity.status() != UserStatus.ACTIVE) {
            throw new DashboardFailure(
                DashboardFailureCode.ACTOR_INACTIVE,
                "Active user is required"
            );
        }
        if (OrganizationSelection.current() != null) {
            return organizationActor(authorization, userId);
        }
        return evidenceReads.activeActor(authorization, userId);
    }

    @Override
    public DashboardActor resolve(String authorization) {
        UUID userId = authenticatedId(authorization);
        IdentitySnapshot identity = decode(
            read(properties.identityBaseUrl(), "/auth/me", authorization),
            IdentitySnapshot.class
        );
        if (!userId.equals(identity.id()) || identity.status() != UserStatus.ACTIVE) {
            throw new DashboardFailure(
                DashboardFailureCode.ACTOR_INACTIVE,
                "Active user is required"
            );
        }
        if (OrganizationSelection.current() != null) {
            return organizationActor(authorization, userId);
        }
        AccountSnapshot account = decode(
            read(properties.deviceBaseUrl(), "/accounts/current", authorization),
            AccountSnapshot.class
        );
        if (!userId.equals(account.userId()) || account.status() != AccountStatus.ACTIVE) {
            throw new DashboardFailure(
                DashboardFailureCode.ACTOR_INACTIVE,
                "Active device account is required"
            );
        }
        try {
            if (account.id() == null) {
                throw unavailable();
            }
            return new DashboardActor(userId, account.id());
        } catch (IllegalArgumentException exception) {
            throw unavailable();
        }
    }

    @Override
    public Set<UUID> readableDevices(
        String authorization,
        Set<UUID> deviceIds,
        DashboardActor actor
    ) {
        return readable(authorization, new ReadableResources(deviceIds, Set.of())).deviceIds();
    }

    @Override
    public Set<UUID> readableLocations(
        String authorization,
        Set<UUID> locationIds,
        DashboardActor actor
    ) {
        return readable(authorization, new ReadableResources(Set.of(), locationIds)).locationIds();
    }

    private ReadableResources readable(String authorization, ReadableResources asked) {
        if (asked.deviceIds().isEmpty() && asked.locationIds().isEmpty()) {
            return asked;
        }
        var request = request(properties.deviceBaseUrl(), READABLE_RESOURCES_PATH, authorization)
            .header(InternalServiceToken.HEADER, internal.internalServiceToken())
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(mapper.valueToTree(asked).toString()))
            .build();
        JsonNode result = send(request, true);
        if (result == null) {
            return new ReadableResources(Set.of(), Set.of());
        }
        var answer = decode(result, ReadableResources.class);
        // A resource that was not asked for is never an answer.
        return new ReadableResources(
            common(asked.deviceIds(), answer.deviceIds()),
            common(asked.locationIds(), answer.locationIds())
        );
    }

    private static Set<UUID> common(Set<UUID> asked, Set<UUID> answered) {
        if (answered == null) {
            return Set.of();
        }
        return asked.stream().filter(answered::contains).collect(Collectors.toUnmodifiableSet());
    }

    private DashboardActor organizationActor(String authorization, UUID actor) {
        UUID workspace = OrganizationSelection.current();
        var required = OrganizationCapability.DASHBOARDS;
        var binding = decode(
            read(
                properties.deviceBaseUrl(),
                OrganizationAccess.path(workspace, required),
                authorization
            ),
            OrganizationAccess.class
        );
        if (binding == null || !binding.matches(workspace, actor, required)) {
            throw unavailable();
        }
        return new DashboardActor(actor, binding.accountId(), workspace);
    }

    private UUID authenticatedId(String authorization) {
        if (authorization == null || !authorization.startsWith(BEARER_PREFIX)) {
            throw new DashboardFailure(
                DashboardFailureCode.UNAUTHENTICATED,
                "Authentication is required"
            );
        }
        try {
            JwtAccessTokenClaims claims = jwt.validate(
                authorization.substring(BEARER_PREFIX.length())
            );
            return UUID.fromString(claims.subject());
        } catch (IllegalArgumentException exception) {
            throw new DashboardFailure(
                DashboardFailureCode.UNAUTHENTICATED,
                "Invalid access token"
            );
        }
    }

    private HttpRequest.Builder request(URI base, String path, String authorization) {
        return HttpRequest.newBuilder(base.resolve(path))
            .timeout(properties.ownershipTimeout())
            .header("Authorization", authorization);
    }

    private JsonNode read(URI base, String path, String authorization) {
        return send(request(base, path, authorization).GET().build(), false);
    }

    /** @param resource a denied or missing resource is an answer and not a failure */
    private JsonNode send(HttpRequest request, boolean resource) {
        try {
            HttpResponse<String> response = client.send(
                request,
                HttpResponse.BodyHandlers.ofString()
            );
            if (response.statusCode() == HttpStatus.UNAUTHORIZED.value()) {
                throw new DashboardFailure(
                    DashboardFailureCode.UNAUTHENTICATED,
                    "Authentication is required"
                );
            }
            if (
                resource &&
                (response.statusCode() == HttpStatus.FORBIDDEN.value() ||
                    response.statusCode() == HttpStatus.NOT_FOUND.value())
            ) {
                return null;
            }
            if (response.statusCode() == HttpStatus.FORBIDDEN.value()) {
                throw new DashboardFailure(
                    DashboardFailureCode.ACTOR_INACTIVE,
                    "Active ownership is required"
                );
            }
            if (response.statusCode() != HttpStatus.OK.value()) {
                throw unavailable();
            }
            JsonNode result = mapper.readTree(response.body());
            if (result == null || !result.isObject()) {
                throw unavailable();
            }
            return result;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (IOException exception) {
            throw unavailable();
        }
    }

    private <T> T decode(JsonNode value, Class<T> type) {
        try {
            return mapper.treeToValue(value, type);
        } catch (JsonProcessingException | IllegalArgumentException invalid) {
            throw unavailable();
        }
    }

    private DashboardFailure unavailable() {
        return new DashboardFailure(
            DashboardFailureCode.OWNERSHIP_UNAVAILABLE,
            "Ownership service is unavailable; retry later"
        );
    }
}
