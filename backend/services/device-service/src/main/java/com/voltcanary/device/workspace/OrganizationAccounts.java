package com.voltcanary.device.workspace;

import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.common.security.WorkspaceAuthorization.Membership;
import com.voltcanary.common.security.WorkspaceRole;
import com.voltcanary.device.domain.Account;
import com.voltcanary.device.domain.AccountOwnership;
import com.voltcanary.device.repository.AccountRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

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
    private final com.voltcanary.device.commercial.Agreements agreements;

    @Transactional
    public Binding provision(UUID actor, UUID workspace, String name, boolean reviewed) {
        Membership member = memberships.require(workspace, actor);
        if (member.role() != WorkspaceRole.OWNER || !reviewed) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if (name == null || name.isBlank() || name.length() > MAX_NAME_LENGTH) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT);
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
            throw new ResponseStatusException(HttpStatus.CONFLICT);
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
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (
            account.getStatus() != AccountStatus.ACTIVE ||
            resources.version(workspace, account.getId(), false) == null
        ) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return new Binding(account.getId(), account.ownership(), account.getName(), member);
    }
}
