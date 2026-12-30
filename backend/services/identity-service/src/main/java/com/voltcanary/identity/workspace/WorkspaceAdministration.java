package com.voltcanary.identity.workspace;

import com.voltcanary.common.security.WorkspaceRole;
import com.voltcanary.identity.workspace.WorkspaceMembership.Member;
import com.voltcanary.identity.workspace.WorkspaceMembership.MemberRequest;
import com.voltcanary.identity.workspace.WorkspaceMembership.Snapshot;
import com.voltcanary.identity.workspace.WorkspaceMembership.Team;
import com.voltcanary.identity.workspace.WorkspaceMembership.TeamRequest;
import com.voltcanary.identity.workspace.WorkspaceMembership.Workspace;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class WorkspaceAdministration {

    private static final java.util.Set<WorkspaceRole> ASSIGNABLE_ROLES = java.util.Set.of(
        WorkspaceRole.MEMBER,
        WorkspaceRole.MANAGER
    );

    private final WorkspaceRepository repository;

    public List<Workspace> list(UUID actor) {
        require(repository.activeUser(actor), HttpStatus.FORBIDDEN);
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
        require(repository.activeUser(actor), HttpStatus.FORBIDDEN);
        validName(name);
        require(
            repository.list(actor).size() < WorkspaceLimits.MAX_WORKSPACES_PER_USER,
            HttpStatus.UNPROCESSABLE_CONTENT
        );
        UUID id = UUID.randomUUID();
        repository.create(id, name, actor);
        repository.changed(id, actor, WorkspaceAuditAction.CREATED, actor);
        return repository.get(id, false);
    }

    public Snapshot snapshot(UUID actor, UUID workspace) {
        Member member = repository
            .member(workspace, actor)
            .orElseThrow(() -> denied(HttpStatus.FORBIDDEN));
        Workspace value = repository.get(workspace, false);
        require(value != null, HttpStatus.FORBIDDEN);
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
            HttpStatus.UNPROCESSABLE_CONTENT
        );
        require(repository.activeUser(request.userId()), HttpStatus.UNPROCESSABLE_CONTENT);
        require(
            repository.members(workspace).size() < WorkspaceLimits.MAX_WORKSPACE_MEMBERS ||
                repository.member(workspace, request.userId()).isPresent(),
            HttpStatus.UNPROCESSABLE_CONTENT
        );
        require(
            !request.userId().equals(repository.get(workspace, false).ownerUserId()),
            HttpStatus.CONFLICT
        );
        require(
            admin.role() == WorkspaceRole.OWNER || request.role() == WorkspaceRole.MEMBER,
            HttpStatus.FORBIDDEN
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
        require(!user.equals(repository.get(workspace, false).ownerUserId()), HttpStatus.CONFLICT);
        Member target = repository
            .member(workspace, user)
            .orElseThrow(() -> denied(HttpStatus.NOT_FOUND));
        require(
            admin.role() == WorkspaceRole.OWNER || target.role() == WorkspaceRole.MEMBER,
            HttpStatus.FORBIDDEN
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
            HttpStatus.UNPROCESSABLE_CONTENT
        );
        validName(request.name());
        require(
            repository.teams(workspace).size() < WorkspaceLimits.MAX_TEAMS,
            HttpStatus.UNPROCESSABLE_CONTENT
        );
        request.userIds().forEach(user -> snapshot(user, workspace));
        UUID id = repository.addTeam(workspace, request.name(), request.userIds());
        repository.changed(workspace, actor, WorkspaceAuditAction.TEAM_CREATED, id);
        return id;
    }

    @Transactional
    public void transfer(UUID actor, UUID workspace, UUID user, boolean reviewed) {
        Snapshot admin = manager(actor, workspace, true);
        require(reviewed && admin.role() == WorkspaceRole.OWNER, HttpStatus.FORBIDDEN);
        snapshot(user, workspace);
        UUID old = repository.get(workspace, false).ownerUserId();
        require(!old.equals(user), HttpStatus.CONFLICT);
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
        if (lock) require(repository.get(workspace, true) != null, HttpStatus.NOT_FOUND);
        Snapshot snapshot = snapshot(actor, workspace);
        require(snapshot.role().canManage(), HttpStatus.FORBIDDEN);
        return snapshot;
    }

    private void validName(String name) {
        require(
            name != null && !name.isBlank() && name.length() <= WorkspaceLimits.MAX_NAME_LENGTH,
            HttpStatus.UNPROCESSABLE_CONTENT
        );
    }

    private void require(boolean valid, HttpStatus status) {
        if (!valid) throw denied(status);
    }

    private ResponseStatusException denied(HttpStatus status) {
        return new ResponseStatusException(
            status,
            "Workspace operation is unavailable for this actor or input"
        );
    }
}
