package com.voltcanary.identity.workspace;

import static com.voltcanary.identity.domain.IdentityFailure.WORKSPACE_ACCESS_DENIED;
import static com.voltcanary.identity.domain.IdentityFailure.WORKSPACE_INPUT_INVALID;
import static com.voltcanary.identity.domain.IdentityFailure.WORKSPACE_LIMIT_REACHED;
import static com.voltcanary.identity.domain.IdentityFailure.WORKSPACE_MEMBER_NOT_FOUND;
import static com.voltcanary.identity.domain.IdentityFailure.WORKSPACE_NOT_FOUND;
import static com.voltcanary.identity.domain.IdentityFailure.WORKSPACE_OWNER_CONFLICT;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.security.WorkspaceRole;
import com.voltcanary.identity.domain.IdentityFailure;
import com.voltcanary.identity.i18n.IdentityMessages;
import com.voltcanary.identity.workspace.WorkspaceMembership.Member;
import com.voltcanary.identity.workspace.WorkspaceMembership.MemberRequest;
import com.voltcanary.identity.workspace.WorkspaceMembership.Snapshot;
import com.voltcanary.identity.workspace.WorkspaceMembership.Team;
import com.voltcanary.identity.workspace.WorkspaceMembership.TeamRequest;
import com.voltcanary.identity.workspace.WorkspaceMembership.Workspace;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class WorkspaceAdministration {

    private static final Set<WorkspaceRole> ASSIGNABLE_ROLES = Set.of(
        WorkspaceRole.MEMBER,
        WorkspaceRole.MANAGER
    );

    private final WorkspaceRepository repository;

    public List<Workspace> list(UUID actor) {
        require(repository.activeUser(actor), WORKSPACE_ACCESS_DENIED);
        return repository.list(actor);
    }

    public boolean activeSupport(UUID user) {
        return repository.activeSupport(user);
    }

    public boolean teamExists(UUID workspace, UUID team) {
        return repository.teamExists(workspace, team);
    }

    @Transactional
    public Workspace create(UUID actor, String name) {
        require(repository.activeUser(actor), WORKSPACE_ACCESS_DENIED);
        validName(name);
        require(
            repository.list(actor).size() < WorkspaceLimits.MAX_WORKSPACES_PER_USER,
            WORKSPACE_LIMIT_REACHED
        );
        UUID id = UUID.randomUUID();
        repository.create(id, name, actor);
        repository.changed(id, actor, WorkspaceAuditAction.CREATED, actor);
        return repository.get(id, false);
    }

    public Snapshot snapshot(UUID actor, UUID workspace) {
        Member member = repository
            .member(workspace, actor)
            .orElseThrow(() -> denied(WORKSPACE_ACCESS_DENIED));
        Workspace value = repository.get(workspace, false);
        require(value != null, WORKSPACE_ACCESS_DENIED);
        return new Snapshot(
            workspace,
            actor,
            member.role(),
            value.version(),
            repository.teamIds(workspace, actor)
        );
    }

    public List<Member> members(UUID actor, UUID workspace) {
        manager(actor, workspace, false);
        return repository.members(workspace);
    }

    @Transactional
    public void saveMember(UUID actor, UUID workspace, MemberRequest request) {
        Snapshot admin = manager(actor, workspace, true);
        require(
            request != null &&
                request.reviewed() &&
                request.userId() != null &&
                request.role() != null &&
                ASSIGNABLE_ROLES.contains(request.role()),
            WORKSPACE_INPUT_INVALID
        );
        require(repository.activeUser(request.userId()), WORKSPACE_INPUT_INVALID);
        require(
            repository.members(workspace).size() < WorkspaceLimits.MAX_WORKSPACE_MEMBERS ||
                repository.member(workspace, request.userId()).isPresent(),
            WORKSPACE_LIMIT_REACHED
        );
        require(
            !request.userId().equals(repository.get(workspace, false).ownerUserId()),
            WORKSPACE_OWNER_CONFLICT
        );
        require(
            admin.role() == WorkspaceRole.OWNER || request.role() == WorkspaceRole.MEMBER,
            WORKSPACE_ACCESS_DENIED
        );
        repository.saveMember(
            workspace,
            request.userId(),
            request.role(),
            WorkspaceMemberStatus.ACTIVE
        );
        repository.changed(
            workspace,
            actor,
            WorkspaceAuditAction.MEMBER_REVIEWED,
            request.userId()
        );
    }

    @Transactional
    public void remove(UUID actor, UUID workspace, UUID user) {
        Snapshot admin = manager(actor, workspace, true);
        require(
            !user.equals(repository.get(workspace, false).ownerUserId()),
            WORKSPACE_OWNER_CONFLICT
        );
        Member target = repository
            .member(workspace, user)
            .orElseThrow(() -> denied(WORKSPACE_MEMBER_NOT_FOUND));
        require(
            admin.role() == WorkspaceRole.OWNER || target.role() == WorkspaceRole.MEMBER,
            WORKSPACE_ACCESS_DENIED
        );
        repository.saveMember(workspace, user, target.role(), WorkspaceMemberStatus.REMOVED);
        repository.changed(workspace, actor, WorkspaceAuditAction.MEMBER_REMOVED, user);
    }

    public List<Team> teams(UUID actor, UUID workspace) {
        manager(actor, workspace, false);
        return repository.teams(workspace);
    }

    @Transactional
    public UUID addTeam(UUID actor, UUID workspace, TeamRequest request) {
        manager(actor, workspace, true);
        require(
            request != null &&
                request.reviewed() &&
                request.userIds() != null &&
                request.userIds().size() <= WorkspaceLimits.MAX_TEAM_MEMBERS &&
                request.userIds().stream().distinct().count() == request.userIds().size(),
            WORKSPACE_INPUT_INVALID
        );
        validName(request.name());
        require(
            repository.teamCount(workspace) < WorkspaceLimits.MAX_TEAMS,
            WORKSPACE_LIMIT_REACHED
        );
        require(
            repository.activeMembers(workspace, request.userIds()).containsAll(request.userIds()),
            WORKSPACE_ACCESS_DENIED
        );
        UUID id = repository.addTeam(workspace, request.name(), request.userIds());
        repository.changed(workspace, actor, WorkspaceAuditAction.TEAM_CREATED, id);
        return id;
    }

    @Transactional
    public void transfer(UUID actor, UUID workspace, UUID user, boolean reviewed) {
        Snapshot admin = manager(actor, workspace, true);
        require(reviewed && admin.role() == WorkspaceRole.OWNER, WORKSPACE_ACCESS_DENIED);
        snapshot(user, workspace);
        UUID old = repository.get(workspace, false).ownerUserId();
        require(!old.equals(user), WORKSPACE_OWNER_CONFLICT);
        repository.saveMember(workspace, old, WorkspaceRole.MEMBER, WorkspaceMemberStatus.REMOVED);
        repository.saveMember(workspace, user, WorkspaceRole.OWNER, WorkspaceMemberStatus.ACTIVE);
        repository.transfer(workspace, user);
        repository.changed(workspace, actor, WorkspaceAuditAction.OWNER_TRANSFERRED, user);
    }

    public List<Map<String, Object>> audit(UUID actor, UUID workspace) {
        manager(actor, workspace, false);
        return repository.audit(workspace);
    }

    private Snapshot manager(UUID actor, UUID workspace, boolean lock) {
        if (lock) {
            require(repository.get(workspace, true) != null, WORKSPACE_NOT_FOUND);
        }
        Snapshot snapshot = snapshot(actor, workspace);
        require(snapshot.role().canManage(), WORKSPACE_ACCESS_DENIED);
        return snapshot;
    }

    private void validName(String name) {
        require(
            name != null && !name.isBlank() && name.length() <= WorkspaceLimits.MAX_NAME_LENGTH,
            WORKSPACE_INPUT_INVALID
        );
    }

    private void require(boolean valid, IdentityFailure failure) {
        if (!valid) {
            throw denied(failure);
        }
    }

    private ApplicationFailure denied(IdentityFailure failure) {
        return failure.because(IdentityMessages.WORKSPACE_OPERATION_UNAVAILABLE);
    }
}
