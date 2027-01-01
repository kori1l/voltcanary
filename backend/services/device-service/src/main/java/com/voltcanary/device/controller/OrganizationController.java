package com.voltcanary.device.controller;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.voltcanary.common.security.OrganizationCapability;
import com.voltcanary.common.security.ResourceAction;
import com.voltcanary.common.security.WorkspaceRole;
import com.voltcanary.common.web.OrganizationAccess;
import com.voltcanary.common.web.OrganizationAudit;
import com.voltcanary.common.web.OrganizationAudit.Action;
import com.voltcanary.common.web.OrganizationCapabilityJsonDeserializer;
import com.voltcanary.device.security.AuthenticatedUserResolver;
import com.voltcanary.device.security.DeviceActorRole;
import com.voltcanary.device.workspace.OrganizationAccounts;
import com.voltcanary.device.workspace.OrganizationAccounts.Binding;
import com.voltcanary.device.workspace.OrganizationPermissions;
import com.voltcanary.device.workspace.OrganizationUnitRepository.Unit;
import com.voltcanary.device.workspace.OrganizationUnits;
import com.voltcanary.device.workspace.OrganizationUnits.Edit;
import com.voltcanary.device.workspace.SupportDelegation;
import com.voltcanary.device.workspace.WorkspaceResourceAccess;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequiredArgsConstructor
@RequestMapping("/workspaces/{workspaceId}/resource-accounts/organization")
public class OrganizationController {

    public record Provision(String name, boolean reviewed) {}

    private final AuthenticatedUserResolver users;
    private final OrganizationAccounts organizations;
    private final OrganizationUnits units;
    private final OrganizationPermissions permissions;
    private final WorkspaceResourceAccess resources;

    private final SupportDelegation support;
    private final OrganizationAudit audit;

    @GetMapping("/audit/access")
    public UUID auditAccount(
        @RequestHeader HttpHeaders headers,
        @PathVariable("workspaceId") UUID workspace
    ) {
        var binding = organizations.current(users.resolve(headers).id(), workspace);
        if (binding.membership().role() != WorkspaceRole.OWNER) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return binding.accountId();
    }

    @GetMapping("/audit")
    public List<OrganizationAudit.Entry> audit(
        @RequestHeader HttpHeaders headers,
        @PathVariable("workspaceId") UUID workspace
    ) {
        return audit.recent(workspace, auditAccount(headers, workspace));
    }

    @GetMapping("/telemetry/{device}")
    public boolean telemetry(
        @RequestHeader HttpHeaders headers,
        @PathVariable("workspaceId") UUID workspace,
        @PathVariable("device") UUID device
    ) {
        var user = users.resolve(headers);
        if (user.role() == DeviceActorRole.SUPPORT) {
            support.read(user, workspace, device, ResourceAction.TELEMETRY_READ);
            return true;
        }
        UUID actor = user.id();
        UUID account = organizations.current(actor, workspace).accountId();
        boolean allowed = resources
            .resolve(workspace, account, actor, ResourceAction.TELEMETRY_READ)
            .deviceIds()
            .contains(device);
        audit.record(
            workspace,
            account,
            actor,
            device,
            allowed ? Action.RESOURCE_READ : Action.RESOURCE_DENIED,
            null,
            null
        );
        return allowed;
    }

    public record Review(
        @JsonDeserialize(contentUsing = OrganizationCapabilityJsonDeserializer.class)
        Set<OrganizationCapability> capabilities,
        boolean reviewed
    ) {}

    @GetMapping("/permissions/{subject}")
    public Set<OrganizationCapability> permissions(
        @RequestHeader HttpHeaders headers,
        @PathVariable("workspaceId") UUID workspace,
        @PathVariable("subject") UUID subject
    ) {
        return permissions.list(users.resolve(headers).id(), workspace, subject);
    }

    @PutMapping("/permissions/{subject}")
    public void permissions(
        @RequestHeader HttpHeaders headers,
        @PathVariable("workspaceId") UUID workspace,
        @PathVariable("subject") UUID subject,
        @RequestBody Review review
    ) {
        permissions.replace(
            users.resolve(headers).id(),
            workspace,
            subject,
            review.capabilities(),
            review.reviewed()
        );
    }

    @GetMapping("/access/{capability}")
    public OrganizationAccess access(
        @RequestHeader HttpHeaders headers,
        @PathVariable("workspaceId") UUID workspace,
        @PathVariable("capability") OrganizationCapability capability
    ) {
        return permissions.require(users.resolve(headers).id(), workspace, capability);
    }

    @GetMapping("/units")
    public List<Unit> list(
        @RequestHeader HttpHeaders headers,
        @PathVariable("workspaceId") UUID workspace
    ) {
        return units.list(users.resolve(headers).id(), workspace);
    }

    @PostMapping("/units")
    public Unit create(
        @RequestHeader HttpHeaders headers,
        @PathVariable("workspaceId") UUID workspace,
        @RequestBody Edit edit
    ) {
        return units.save(users.resolve(headers).id(), workspace, null, edit);
    }

    @PutMapping("/units/{id}")
    public Unit update(
        @RequestHeader HttpHeaders headers,
        @PathVariable("workspaceId") UUID workspace,
        @PathVariable("id") UUID id,
        @RequestBody Edit edit
    ) {
        return units.save(users.resolve(headers).id(), workspace, id, edit);
    }

    @DeleteMapping("/units/{id}")
    public void delete(
        @RequestHeader HttpHeaders headers,
        @PathVariable("workspaceId") UUID workspace,
        @PathVariable("id") UUID id,
        @RequestParam("expectedRevision") long revision
    ) {
        units.delete(users.resolve(headers).id(), workspace, id, revision);
    }

    @PutMapping
    public Binding provision(
        @RequestHeader HttpHeaders headers,
        @PathVariable("workspaceId") UUID workspace,
        @RequestBody Provision request
    ) {
        return organizations.provision(
            users.resolve(headers).id(),
            workspace,
            request.name(),
            request.reviewed()
        );
    }

    @GetMapping
    public Binding current(
        @RequestHeader HttpHeaders headers,
        @PathVariable("workspaceId") UUID workspace
    ) {
        return organizations.current(users.resolve(headers).id(), workspace);
    }
}
