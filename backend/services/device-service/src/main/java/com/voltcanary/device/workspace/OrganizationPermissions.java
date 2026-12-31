package com.voltcanary.device.workspace;

import com.voltcanary.common.security.OrganizationCapability;
import com.voltcanary.common.security.WorkspaceRole;
import com.voltcanary.common.web.OrganizationAccess;
import com.voltcanary.common.web.OrganizationAudit;
import com.voltcanary.common.web.OrganizationAudit.Action;
import com.voltcanary.common.web.OrganizationAudit.Snapshot;
import com.voltcanary.common.web.OrganizationSelection;
import com.voltcanary.device.domain.DeviceFailure;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class OrganizationPermissions {

    private final OrganizationAudit audit;
    private final OrganizationAccounts organizations;
    private final CurrentWorkspaceMembership memberships;
    private final ResourceGrantRepository resources;
    private final OrganizationPermissionRepository permissions;

    @Transactional(readOnly = true)
    public OrganizationAccess require(
        UUID actor,
        UUID workspace,
        OrganizationCapability capability
    ) {
        var binding = organizations.current(actor, workspace);
        if (capability == null || !permissions.list(workspace, actor).contains(capability)) {
            throw DeviceFailure.ORGANIZATION_CAPABILITY_REQUIRED.because(
                "Organization capability required"
            );
        }
        return new OrganizationAccess(workspace, binding.accountId(), actor, capability);
    }

    @Transactional(readOnly = true)
    public Set<OrganizationCapability> list(UUID actor, UUID workspace, UUID subject) {
        var binding = organizations.current(actor, workspace);
        if (!actor.equals(subject)) {
            if (binding.membership().role() != WorkspaceRole.OWNER) {
                throw DeviceFailure.ORGANIZATION_OWNER_REQUIRED.because(
                    "Organization owner required"
                );
            }
            memberships.require(workspace, subject);
        }
        return permissions.list(workspace, subject);
    }

    @Transactional
    public void replace(
        UUID actor,
        UUID workspace,
        UUID subject,
        Set<OrganizationCapability> capabilities,
        boolean reviewed
    ) {
        var binding = organizations.current(actor, workspace);
        if (!reviewed || binding.membership().role() != WorkspaceRole.OWNER) {
            throw DeviceFailure.ORGANIZATION_OWNER_REQUIRED.because(
                "Reviewed request of the organization owner required"
            );
        }
        if (capabilities == null || capabilities.stream().anyMatch(Objects::isNull)) {
            throw DeviceFailure.ORGANIZATION_CAPABILITIES_INVALID.because(
                "Invalid organization capabilities"
            );
        }
        if (!capabilities.isEmpty()) {
            memberships.require(workspace, subject);
        }
        UUID account = binding.accountId();
        if (resources.version(workspace, account, true) == null) {
            throw DeviceFailure.ORGANIZATION_ACCOUNT_INACTIVE.because(
                "Active organization account required"
            );
        }
        var previous = permissions.list(workspace, subject);
        if (previous.equals(capabilities)) {
            return;
        }
        audit.record(
            workspace,
            account,
            actor,
            subject,
            Action.CONFIGURATION_RIGHTS,
            new Snapshot(null, null, null, null, null, previous),
            new Snapshot(null, null, null, null, null, capabilities)
        );
        permissions.replace(workspace, account, subject, capabilities);
        resources.changed(
            workspace,
            account,
            actor,
            ResourceAuditAction.CAPABILITIES_REPLACED,
            subject
        );
    }
}
