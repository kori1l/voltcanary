package com.voltcanary.dashboard.sharing;

import com.voltcanary.dashboard.domain.DashboardCapability;
import com.voltcanary.dashboard.domain.DashboardRecipientKind;
import com.voltcanary.dashboard.domain.DashboardSharingAuditAction;
import com.voltcanary.dashboard.domain.DashboardSharingPolicy;
import com.voltcanary.dashboard.domain.DashboardStatus;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class DashboardAudienceRepository {

    public record Audience(
        UUID subjectId,
        DashboardRecipientKind subjectKind,
        List<DashboardCapability> capabilities
    ) {}

    public record Collaboration(
        UUID dashboardId,
        UUID workspaceId,
        long version,
        boolean organizationOwned
    ) {}

    private final JdbcTemplate jdbc;

    public Collaboration collaboration(UUID dashboard) {
        return jdbc
            .query(
                "SELECT * FROM dashboard_workspaces WHERE dashboard_id=?",
                (r, i) ->
                    new Collaboration(
                        dashboard,
                        r.getObject("workspace_id", UUID.class),
                        r.getLong("version"),
                        r.getBoolean("organization_owned")
                    ),
                dashboard
            )
            .stream()
            .findFirst()
            .orElse(null);
    }

    public void lock(UUID dashboard) {
        jdbc.query(
            "SELECT id FROM dashboards WHERE id=? FOR UPDATE",
            (r, i) -> r.getObject("id", UUID.class),
            dashboard
        );
    }

    public void attachOrganization(UUID dashboard, UUID workspace) {
        jdbc.update(
            "INSERT INTO dashboard_workspaces(dashboard_id,workspace_id,organization_owned) VALUES (?,?,true)",
            dashboard,
            workspace
        );
    }

    public void attach(UUID dashboard, UUID workspace) {
        jdbc.update(
            "INSERT INTO dashboard_workspaces(dashboard_id,workspace_id) VALUES (?,?)",
            dashboard,
            workspace
        );
    }

    public List<Audience> audience(UUID dashboard) {
        var rows = jdbc.queryForList(
            "SELECT subject_id,subject_kind,capability FROM dashboard_grants WHERE dashboard_id=? ORDER BY subject_kind,subject_id,capability",
            dashboard
        );
        Map<AudienceKey, Audience> result = new LinkedHashMap<>();
        rows.forEach(row -> {
            UUID subject = (UUID) row.get("subject_id");
            DashboardRecipientKind kind = DashboardRecipientKind.valueOf(
                (String) row.get("subject_kind")
            );
            Audience entry = result.computeIfAbsent(new AudienceKey(kind, subject), key ->
                new Audience(subject, kind, new ArrayList<>())
            );
            entry.capabilities().add(DashboardCapability.valueOf((String) row.get("capability")));
        });
        return List.copyOf(result.values());
    }

    public void audience(UUID dashboard, List<Audience> audience) {
        jdbc.update("DELETE FROM dashboard_grants WHERE dashboard_id=?", dashboard);
        List<Object[]> grants = audience
            .stream()
            .flatMap(recipient ->
                recipient
                    .capabilities()
                    .stream()
                    .map(capability -> new Object[] {
                        dashboard,
                        recipient.subjectId(),
                        recipient.subjectKind().name(),
                        capability.name(),
                    })
            )
            .toList();
        jdbc.batchUpdate(
            "INSERT INTO dashboard_grants(dashboard_id,subject_id,subject_kind,capability) VALUES (?,?,?,?)",
            grants
        );
        jdbc.update(
            "UPDATE dashboard_workspaces SET version=version+? WHERE dashboard_id=?",
            DashboardSharingPolicy.REVISION_INCREMENT,
            dashboard
        );
    }

    public List<UUID> candidates(UUID user) {
        return jdbc.query(
            "SELECT DISTINCT w.dashboard_id FROM dashboard_workspaces w JOIN dashboards d ON d.id=w.dashboard_id LEFT JOIN dashboard_grants g ON g.dashboard_id=w.dashboard_id WHERE d.status=? AND (d.owner_user_id=? OR g.subject_kind=? AND g.subject_id=? OR g.subject_kind=?) ORDER BY w.dashboard_id LIMIT ?",
            (r, i) -> r.getObject("dashboard_id", UUID.class),
            DashboardStatus.ACTIVE.name(),
            user,
            DashboardRecipientKind.USER.name(),
            user,
            DashboardRecipientKind.TEAM.name(),
            DashboardSharingPolicy.MAX_TEAM_CANDIDATES
        );
    }

    public void transfer(UUID dashboard, UUID user) {
        jdbc.update(
            "UPDATE dashboards SET owner_user_id=?,updated_at=now() WHERE id=?",
            user,
            dashboard
        );
        jdbc.update(
            "UPDATE dashboard_workspaces SET version=version+? WHERE dashboard_id=?",
            DashboardSharingPolicy.REVISION_INCREMENT,
            dashboard
        );
    }

    public void audit(
        UUID dashboard,
        UUID actor,
        DashboardSharingAuditAction action,
        UUID subject
    ) {
        jdbc.update(
            "INSERT INTO dashboard_sharing_audit(id,dashboard_id,actor_id,action,subject_id) VALUES (?,?,?,?,?)",
            UUID.randomUUID(),
            dashboard,
            actor,
            action.name(),
            subject
        );
    }

    public List<Map<String, Object>> audit(UUID dashboard) {
        return jdbc.queryForList(
            "SELECT actor_id,action,subject_id,occurred_at FROM dashboard_sharing_audit WHERE dashboard_id=? ORDER BY occurred_at DESC LIMIT ?",
            dashboard,
            DashboardSharingPolicy.MAX_AUDIT_ROWS
        );
    }

    private record AudienceKey(DashboardRecipientKind kind, UUID subject) {}
}
