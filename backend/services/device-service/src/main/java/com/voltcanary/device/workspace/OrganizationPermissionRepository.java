package com.voltcanary.device.workspace;

import com.voltcanary.common.security.OrganizationCapability;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class OrganizationPermissionRepository {

    private final JdbcTemplate jdbc;

    public Set<OrganizationCapability> list(UUID workspace, UUID subject) {
        return Set.copyOf(
            jdbc.query(
                "SELECT capability FROM organization_capabilities WHERE workspace_id=? AND user_id=?",
                (row, index) -> OrganizationCapability.valueOf(row.getString("capability")),
                workspace,
                subject
            )
        );
    }

    public void replace(
        UUID workspace,
        UUID account,
        UUID subject,
        Set<OrganizationCapability> values
    ) {
        jdbc.update(
            "DELETE FROM organization_capabilities WHERE workspace_id=? AND user_id=?",
            workspace,
            subject
        );
        for (var capability : values) {
            jdbc.update(
                "INSERT INTO organization_capabilities(workspace_id, account_id, user_id, capability) VALUES (?,?,?,?)",
                workspace,
                account,
                subject,
                capability.name()
            );
        }
    }
}
