package com.voltcanary.device.workspace;

import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.common.security.WorkspaceAuthorization.Membership;
import com.voltcanary.common.security.WorkspaceRole;
import com.voltcanary.device.commercial.Agreements;
import com.voltcanary.device.domain.Account;
import com.voltcanary.device.domain.AccountOwnership;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.repository.AccountRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class OrganizationAccounts {

    public static final int MAX_NAME_LENGTH = 80;

    public record Binding(
        UUID accountId,
        AccountOwnership ownership,
        String name,
        Membership membership
    ) {}

    private final CurrentWorkspaceMembership memberships;
    private final AccountRepository accounts;
    private final ResourceGrantRepository resources;
    private final Agreements agreements;

    @Transactional
    public Binding provision(UUID actor, UUID workspace, String name, boolean reviewed) {
        Membership member = memberships.require(workspace, actor);
        if (member.role() != WorkspaceRole.OWNER || !reviewed) {
            throw DeviceFailure.ORGANIZATION_OWNER_REQUIRED.because(
                "Reviewed request of the organization owner required"
            );
        }
        if (name == null || name.isBlank() || name.length() > MAX_NAME_LENGTH) {
            throw DeviceFailure.ORGANIZATION_NAME_INVALID.because("Invalid organization name");
        }
        UUID candidate = UUID.randomUUID();
        if (resources.insertOrganization(candidate, workspace, name.strip())) {
            resources.associate(workspace, candidate, actor, true);
            agreements.trial(candidate);
            resources.changed(
                workspace,
                candidate,
                actor,
                ResourceAuditAction.ORGANIZATION_CREATED,
                candidate
            );
        }
        Binding binding = current(member);
        if (!binding.name().equals(name.strip())) {
            throw DeviceFailure.ORGANIZATION_NAME_CONFLICT.because(
                "Organization account has another name"
            );
        }
        return binding;
    }

    @Transactional(readOnly = true)
    public Binding current(UUID actor, UUID workspace) {
        return current(memberships.require(workspace, actor));
    }

    private Binding current(Membership member) {
        UUID workspace = member.workspaceId();
        Account account = accounts
            .findByOrganizationWorkspaceId(workspace)
            .orElseThrow(() ->
                DeviceFailure.ORGANIZATION_ACCOUNT_NOT_FOUND.because(
                    "Organization account not found"
                )
            );
        if (
            account.getStatus() != AccountStatus.ACTIVE ||
            resources.version(workspace, account.getId(), false) == null
        ) {
            throw DeviceFailure.ORGANIZATION_ACCOUNT_INACTIVE.because(
                "Active organization account required"
            );
        }
        return new Binding(account.getId(), account.ownership(), account.getName(), member);
    }
}
