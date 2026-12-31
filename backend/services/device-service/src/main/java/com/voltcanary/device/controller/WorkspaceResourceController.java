package com.voltcanary.device.controller;

import com.voltcanary.common.security.ResourceAction;
import com.voltcanary.common.security.WorkspaceAuthorization;
import com.voltcanary.common.security.WorkspaceAuthorization.Decision;
import com.voltcanary.common.web.ResourceAccessDecisionResponse;
import com.voltcanary.device.config.InternalServiceAuth;
import com.voltcanary.device.dto.DashboardScopeRequest;
import com.voltcanary.device.dto.DashboardScopeResponse;
import com.voltcanary.device.security.AuthenticatedUser;
import com.voltcanary.device.security.AuthenticatedUserResolver;
import com.voltcanary.device.security.DeviceActorRole;
import com.voltcanary.device.service.DashboardScopeReadService;
import com.voltcanary.device.workspace.CurrentWorkspaceMembership;
import com.voltcanary.device.workspace.ResourceGrantRepository;
import com.voltcanary.device.workspace.ResourceGrantRepository.Association;
import com.voltcanary.device.workspace.ResourceGrantRepository.Grant;
import com.voltcanary.device.workspace.ResourceScopeKind;
import com.voltcanary.device.workspace.WorkspaceResourceAccess;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class WorkspaceResourceController {

    public record Consent(UUID accountId, boolean reviewed, boolean active) {}

    public record GrantRequest(Grant grant, boolean reviewed) {}

    private final WorkspaceResourceAccess access;
    private final ResourceGrantRepository resources;
    private final AuthenticatedUserResolver users;
    private final InternalServiceAuth internal;
    private final CurrentWorkspaceMembership membership;
    private final DashboardScopeReadService scopes;

    @GetMapping("/workspaces/{workspaceId}/resource-accounts")
    public List<Association> accounts(
        @RequestHeader HttpHeaders headers,
        @PathVariable("workspaceId") UUID workspaceId
    ) {
        return access.associations(actor(headers), workspaceId);
    }

    @PostMapping("/workspaces/{workspaceId}/resource-accounts")
    public Map<String, Boolean> associate(
        @RequestHeader HttpHeaders headers,
        @PathVariable("workspaceId") UUID workspaceId,
        @RequestBody Consent consent
    ) {
        access.associate(
            actor(headers),
            workspaceId,
            consent.accountId(),
            consent.reviewed(),
            consent.active()
        );
        return Map.of("saved", true);
    }

    @GetMapping("/workspaces/{workspaceId}/resource-grants")
    public List<Grant> grants(
        @RequestHeader HttpHeaders headers,
        @PathVariable("workspaceId") UUID workspaceId,
        @RequestParam(value = "accountId") UUID accountId
    ) {
        return access.list(actor(headers), workspaceId, accountId);
    }

    @PostMapping("/workspaces/{workspaceId}/resource-grants")
    public Map<String, Boolean> grant(
        @RequestHeader HttpHeaders headers,
        @PathVariable("workspaceId") UUID workspaceId,
        @RequestBody GrantRequest request
    ) {
        access.save(actor(headers), workspaceId, request.grant(), request.reviewed());
        return Map.of("saved", true);
    }

    @DeleteMapping("/workspaces/{workspaceId}/resource-grants/{grantId}")
    public Map<String, Boolean> revoke(
        @RequestHeader HttpHeaders headers,
        @PathVariable("workspaceId") UUID workspaceId,
        @PathVariable("grantId") UUID grantId,
        @RequestParam(value = "accountId") UUID accountId
    ) {
        access.revoke(actor(headers), workspaceId, accountId, grantId);
        return Map.of("revoked", true);
    }

    @GetMapping("/workspaces/{workspaceId}/resource-audit")
    public List<Map<String, Object>> audit(
        @RequestHeader HttpHeaders headers,
        @PathVariable("workspaceId") UUID workspaceId,
        @RequestParam(value = "accountId") UUID accountId
    ) {
        return access.audit(actor(headers), workspaceId, accountId);
    }

    @GetMapping("/internal/accounts/{account}/resources/{kind}/{resource}")
    public boolean resourceOwned(
        @RequestHeader("X-Internal-Service-Token") String token,
        @PathVariable("account") UUID account,
        @PathVariable("kind") ResourceScopeKind kind,
        @PathVariable("resource") UUID resource
    ) {
        internal.require(token);
        return resources.resourceOwned(account, kind, resource);
    }

    @GetMapping("/internal/workspaces/{workspaceId}/resource-access")
    public ResourceAccessDecisionResponse decision(
        @RequestHeader("X-Internal-Service-Token") String token,
        @PathVariable("workspaceId") UUID workspaceId,
        @RequestParam(value = "accountId") UUID accountId,
        @RequestParam(value = "userId") UUID userId,
        @RequestParam(value = "action") ResourceAction action
    ) {
        internal.require(token);
        return ResourceAccessDecisionResponse.from(
            access.resolve(workspaceId, accountId, userId, action)
        );
    }

    private UUID actor(HttpHeaders headers) {
        HttpHeaders signed = new HttpHeaders();
        signed.set(HttpHeaders.AUTHORIZATION, headers.getFirst(HttpHeaders.AUTHORIZATION));
        return users.resolve(signed).id();
    }

    @PostMapping("/workspaces/{workspaceId}/devices/query")
    public DashboardScopeResponse devices(
        @RequestHeader HttpHeaders headers,
        @PathVariable("workspaceId") UUID workspaceId,
        @RequestBody DashboardScopeRequest request
    ) {
        UUID user = actor(headers);
        return scopes.read(
            new AuthenticatedUser(user, "", DeviceActorRole.USER),
            new DashboardScopeRequest(
                request.mode(),
                request.deviceIds(),
                request.locationIds(),
                request.includeSubtree(),
                request.deviceTypes(),
                request.locationTags(),
                workspaceId,
                request.accountId(),
                ResourceAction.DEVICE_READ
            )
        );
    }

    @GetMapping("/internal/workspaces/{workspaceId}/membership")
    public WorkspaceAuthorization.Membership membership(
        @RequestHeader("X-Internal-Service-Token") String token,
        @PathVariable("workspaceId") UUID workspaceId,
        @RequestParam(value = "userId") UUID userId
    ) {
        internal.require(token);
        return membership.require(workspaceId, userId);
    }

    @GetMapping("/internal/workspaces/{workspaceId}/teams/{teamId}")
    public Map<String, Boolean> team(
        @RequestHeader("X-Internal-Service-Token") String token,
        @PathVariable("workspaceId") UUID workspaceId,
        @PathVariable("teamId") UUID teamId
    ) {
        internal.require(token);
        return Map.of("exists", membership.teamExists(workspaceId, teamId));
    }
}
