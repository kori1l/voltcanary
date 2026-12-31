package com.voltcanary.device.workspace;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.common.security.ResourceAction;
import com.voltcanary.common.web.ResourceActionJsonDeserializer;
import com.voltcanary.common.web.ResourceActionJsonSerializer;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class ResourceGrantRepository {

    public record Grant(
        UUID id,
        UUID accountId,
        UUID subjectId,
        ResourceSubjectKind subjectKind,
        @JsonDeserialize(using = ResourceActionJsonDeserializer.class)
        @JsonSerialize(using = ResourceActionJsonSerializer.class)
        ResourceAction action,
        ResourceScopeKind scopeKind,
        UUID resourceId
    ) {}

    public record Association(UUID accountId, boolean active, long version) {}

    private static final String DEVICES_GRANTED_DIRECTLY =
        "SELECT id FROM devices WHERE account_id=:account AND id IN (:resources) LIMIT :limit";
    private static final String DEVICES_GRANTED_BY_LOCATION = """
    WITH RECURSIVE tree(id) AS (
      SELECT id FROM locations WHERE account_id=:account AND id IN (:resources)
      UNION SELECT l.id FROM locations l JOIN tree t ON l.parent_id=t.id WHERE l.account_id=:account
    ) SELECT d.id FROM devices d JOIN tree t ON d.location_id=t.id WHERE d.account_id=:account LIMIT :limit
    """;

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    public boolean insertOrganization(UUID id, UUID workspace, String name) {
        return (
            jdbc.update(
                """
                INSERT INTO accounts(id, organization_workspace_id, name, status, created_at, updated_at)
                VALUES (?, ?, ?, ?, now(), now())
                ON CONFLICT (organization_workspace_id) DO NOTHING
                """,
                id,
                workspace,
                name,
                AccountStatus.ACTIVE.name()
            ) > 0
        );
    }

    public boolean organization(UUID workspace, UUID account) {
        return Boolean.TRUE.equals(
            jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM accounts WHERE id=? AND organization_workspace_id=? AND status=?)",
                Boolean.class,
                account,
                workspace,
                AccountStatus.ACTIVE.name()
            )
        );
    }

    public boolean owner(UUID account, UUID actor) {
        return Boolean.TRUE.equals(
            jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM accounts WHERE id=? AND user_id=? AND status=?)",
                Boolean.class,
                account,
                actor,
                AccountStatus.ACTIVE.name()
            )
        );
    }

    public List<Association> associations(UUID workspace) {
        return jdbc.query(
            "SELECT account_id,active,version FROM workspace_resource_accounts WHERE workspace_id=? ORDER BY account_id",
            (r, i) ->
                new Association(
                    r.getObject("account_id", UUID.class),
                    r.getBoolean("active"),
                    r.getLong("version")
                ),
            workspace
        );
    }

    public Long version(UUID workspace, UUID account, boolean lock) {
        return jdbc
            .query(
                "SELECT a.version FROM workspace_resource_accounts a JOIN accounts c ON c.id=a.account_id WHERE workspace_id=? AND account_id=? AND a.active=true AND c.status=?" +
                    (lock ? " FOR UPDATE OF a" : ""),
                (r, i) -> r.getLong("version"),
                workspace,
                account,
                AccountStatus.ACTIVE.name()
            )
            .stream()
            .findFirst()
            .orElse(null);
    }

    public void associate(UUID workspace, UUID account, UUID actor, boolean active) {
        jdbc.update(
            "INSERT INTO workspace_resource_accounts(workspace_id,account_id,consented_by,active) VALUES (?,?,?,?) ON CONFLICT(workspace_id,account_id) DO UPDATE SET active=excluded.active,version=workspace_resource_accounts.version+?",
            workspace,
            account,
            actor,
            active,
            ResourceGrantPolicy.REVISION_INCREMENT
        );
    }

    public boolean associated(UUID workspace, UUID account) {
        return Boolean.TRUE.equals(
            jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM workspace_resource_accounts WHERE workspace_id=? AND account_id=?)",
                Boolean.class,
                workspace,
                account
            )
        );
    }

    public boolean resourceOwned(UUID account, ResourceScopeKind kind, UUID resource) {
        String table = switch (kind) {
            case DEVICE -> "devices";
            case LOCATION -> "locations";
        };
        return Boolean.TRUE.equals(
            jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM " + table + " WHERE account_id=? AND id=?)",
                Boolean.class,
                account,
                resource
            )
        );
    }

    public List<Grant> grants(UUID workspace, UUID account) {
        return jdbc.query(
            "SELECT * FROM workspace_resource_grants WHERE workspace_id=? AND account_id=? ORDER BY id LIMIT ?",
            (r, i) ->
                new Grant(
                    r.getObject("id", UUID.class),
                    account,
                    r.getObject("subject_id", UUID.class),
                    ResourceSubjectKind.valueOf(r.getString("subject_kind")),
                    ResourceAction.fromWire(r.getString("action")),
                    ResourceScopeKind.valueOf(r.getString("scope_kind")),
                    r.getObject("resource_id", UUID.class)
                ),
            workspace,
            account,
            ResourceGrantPolicy.MAX_GRANTS_PER_ACCOUNT
        );
    }

    public void insert(UUID workspace, Grant grant) {
        jdbc.update(
            "INSERT INTO workspace_resource_grants(id,workspace_id,account_id,subject_id,subject_kind,action,scope_kind,resource_id) VALUES (?,?,?,?,?,?,?,?) ON CONFLICT(workspace_id,account_id,subject_id,subject_kind,action,scope_kind,resource_id) DO NOTHING",
            grant.id(),
            workspace,
            grant.accountId(),
            grant.subjectId(),
            grant.subjectKind().name(),
            grant.action().wireValue(),
            grant.scopeKind().name(),
            grant.resourceId()
        );
    }

    public boolean remove(UUID workspace, UUID account, UUID grantId) {
        return (
            jdbc.update(
                "DELETE FROM workspace_resource_grants WHERE workspace_id=? AND account_id=? AND id=?",
                workspace,
                account,
                grantId
            ) > 0
        );
    }

    /** Stops one device after the limit, so the caller can recognise a scope that is too large. */
    public Set<UUID> devices(UUID account, List<Grant> allowed) {
        Set<UUID> ids = new HashSet<>();
        for (ResourceScopeKind kind : ResourceScopeKind.values()) {
            List<UUID> resources = allowed
                .stream()
                .filter(grant -> grant.scopeKind() == kind)
                .map(Grant::resourceId)
                .distinct()
                .toList();
            if (resources.isEmpty()) {
                continue;
            }
            ids.addAll(
                named.queryForList(
                    switch (kind) {
                        case DEVICE -> DEVICES_GRANTED_DIRECTLY;
                        case LOCATION -> DEVICES_GRANTED_BY_LOCATION;
                    },
                    Map.of(
                        "account",
                        account,
                        "resources",
                        resources,
                        "limit",
                        ResourceGrantPolicy.DEVICE_OVERFLOW_PROBE_ROWS
                    ),
                    UUID.class
                )
            );
        }
        return Set.copyOf(ids);
    }

    public boolean activeActor(UUID user) {
        return Boolean.TRUE.equals(
            jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM accounts WHERE user_id=? AND status=?)",
                Boolean.class,
                user,
                AccountStatus.ACTIVE.name()
            )
        );
    }

    public void changed(
        UUID workspace,
        UUID account,
        UUID actor,
        ResourceAuditAction action,
        UUID subject
    ) {
        jdbc.update(
            "UPDATE workspace_resource_accounts SET version=version+? WHERE workspace_id=? AND account_id=?",
            ResourceGrantPolicy.REVISION_INCREMENT,
            workspace,
            account
        );
        jdbc.update(
            "INSERT INTO workspace_resource_audit(id,workspace_id,account_id,actor_id,action,subject_id) VALUES (?,?,?,?,?,?)",
            UUID.randomUUID(),
            workspace,
            account,
            actor,
            action.name(),
            subject
        );
    }

    public List<Map<String, Object>> audit(UUID workspace, UUID account) {
        return jdbc.queryForList(
            "SELECT actor_id,action,subject_id,occurred_at FROM workspace_resource_audit WHERE workspace_id=? AND account_id=? ORDER BY occurred_at DESC LIMIT ?",
            workspace,
            account,
            ResourceGrantPolicy.MAX_AUDIT_ROWS
        );
    }
}
