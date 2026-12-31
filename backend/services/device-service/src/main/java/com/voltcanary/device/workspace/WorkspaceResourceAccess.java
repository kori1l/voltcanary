package com.voltcanary.device.workspace;

import com.voltcanary.common.security.ResourceAction;
import com.voltcanary.common.security.WorkspaceAuthorization;
import com.voltcanary.common.security.WorkspaceAuthorization.Membership;
import com.voltcanary.common.security.WorkspaceRole;
import com.voltcanary.common.web.OrganizationSelection;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.workspace.ResourceGrantRepository.Association;
import com.voltcanary.device.workspace.ResourceGrantRepository.Grant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class WorkspaceResourceAccess implements WorkspaceAuthorization {

    public record Resolved(Membership membership, long associationVersion, Decision decision) {}

    private final CurrentWorkspaceMembership memberships;
    private final ResourceGrantRepository grants;

    @Override
    public Decision resolve(UUID workspace, UUID account, UUID user, ResourceAction action) {
        return resolvePinned(workspace, account, user, action).decision();
    }

    public Resolved resolvePinned(UUID workspace, UUID account, UUID user, ResourceAction action) {
        require(action != null, DeviceFailure.RESOURCE_GRANT_INVALID);
        UUID selected = OrganizationSelection.current();
        require(
            selected == null ||
                (selected.equals(workspace) && grants.organization(workspace, account)),
            DeviceFailure.RESOURCE_ACCESS_DENIED
        );
        Membership member = memberships.require(workspace, user);
        Long version = grants.version(workspace, account, false);
        require(version != null && grants.activeActor(user), DeviceFailure.RESOURCE_ACCESS_DENIED);
        List<Grant> matching = grants
            .grants(workspace, account)
            .stream()
            .filter(
                grant ->
                    grant.action() == action &&
                    switch (grant.subjectKind()) {
                        case USER -> grant.subjectId().equals(user);
                        case TEAM -> member.teamIds().contains(grant.subjectId());
                    }
            )
            .toList();
        Set<UUID> devices = grants.devices(account, matching);
        require(
            devices.size() <= ResourceGrantPolicy.MAX_AUTHORIZED_DEVICES,
            DeviceFailure.RESOURCE_GRANT_INVALID
        );
        // Includes the action and exact current authorized subset; never caches an old decision.
        String fingerprint =
            workspace +
            ":" +
            member.version() +
            ":" +
            version +
            ":" +
            action.wireValue() +
            ":" +
            devices.stream().sorted().toList();
        return new Resolved(
            member,
            version,
            new Decision(workspace, account, user, action, devices, fingerprint)
        );
    }

    public List<Association> associations(UUID actor, UUID workspace) {
        memberships.manager(workspace, actor);
        return grants.associations(workspace);
    }

    @Transactional
    public void associate(
        UUID actor,
        UUID workspace,
        UUID account,
        boolean consentReviewed,
        boolean active
    ) {
        require(
            consentReviewed && grants.owner(account, actor),
            DeviceFailure.RESOURCE_ACCESS_DENIED
        );
        if (active) {
            memberships.require(workspace, actor);
        } else {
            require(grants.associated(workspace, account), DeviceFailure.RESOURCE_ACCESS_DENIED);
        }
        grants.associate(workspace, account, actor, active);
        grants.changed(
            workspace,
            account,
            actor,
            active ? ResourceAuditAction.ACCOUNT_ASSOCIATED : ResourceAuditAction.ACCOUNT_DETACHED,
            account
        );
    }

    public List<Grant> list(UUID actor, UUID workspace, UUID account) {
        manage(actor, workspace, account, false);
        return grants.grants(workspace, account);
    }

    @Transactional
    public void save(UUID actor, UUID workspace, Grant grant, boolean reviewed) {
        require(
            grant != null &&
                reviewed &&
                grant.accountId() != null &&
                grant.subjectId() != null &&
                grant.resourceId() != null &&
                grant.action() != null &&
                grant.subjectKind() != null &&
                grant.scopeKind() != null,
            DeviceFailure.RESOURCE_GRANT_INVALID
        );
        manage(actor, workspace, grant.accountId(), true);
        require(
            grants.grants(workspace, grant.accountId()).size() <
                ResourceGrantPolicy.MAX_GRANTS_PER_ACCOUNT,
            DeviceFailure.RESOURCE_GRANT_INVALID
        );
        require(
            grants.resourceOwned(grant.accountId(), grant.scopeKind(), grant.resourceId()),
            DeviceFailure.RESOURCE_GRANT_INVALID
        );
        switch (grant.subjectKind()) {
            case USER -> memberships.require(workspace, grant.subjectId());
            case TEAM -> require(
                grantsTeam(workspace, grant.subjectId()),
                DeviceFailure.RESOURCE_GRANT_INVALID
            );
        }
        grants.insert(
            workspace,
            new Grant(
                UUID.randomUUID(),
                grant.accountId(),
                grant.subjectId(),
                grant.subjectKind(),
                grant.action(),
                grant.scopeKind(),
                grant.resourceId()
            )
        );
        grants.changed(
            workspace,
            grant.accountId(),
            actor,
            ResourceAuditAction.GRANT_REVIEWED,
            grant.subjectId()
        );
    }

    private boolean grantsTeam(UUID workspace, UUID team) {
        // Team identity is checked by the identity authority through a dedicated service endpoint.
        return memberships.teamExists(workspace, team);
    }

    @Transactional
    public void revoke(UUID actor, UUID workspace, UUID account, UUID id) {
        manage(actor, workspace, account, true);
        require(grants.remove(workspace, account, id), DeviceFailure.RESOURCE_GRANT_NOT_FOUND);
        grants.changed(workspace, account, actor, ResourceAuditAction.GRANT_REVOKED, id);
    }

    public List<Map<String, Object>> audit(UUID actor, UUID workspace, UUID account) {
        manage(actor, workspace, account, false);
        return grants.audit(workspace, account);
    }

    private void manage(UUID actor, UUID workspace, UUID account, boolean lock) {
        Membership manager = memberships.manager(workspace, actor);
        boolean organizationOwner =
            manager.role() == WorkspaceRole.OWNER && grants.organization(workspace, account);
        require(
            (organizationOwner || grants.owner(account, actor)) &&
                grants.version(workspace, account, lock) != null,
            DeviceFailure.RESOURCE_ACCESS_DENIED
        );
    }

    private void require(boolean valid, DeviceFailure failure) {
        if (!valid) {
            throw failure.because("Resource access operation unavailable");
        }
    }
}
