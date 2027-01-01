package com.voltcanary.device.workspace;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.voltcanary.common.security.ResourceAction;
import com.voltcanary.common.web.ResourceActionJsonSerializer;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class SupportGrantRepository {

    public record Grant(
        UUID id,
        UUID approver,
        UUID support,
        UUID deviceId,
        @JsonSerialize(using = ResourceActionJsonSerializer.class) ResourceAction action,
        Instant expiresAt,
        Instant revokedAt
    ) {}

    private final JdbcTemplate jdbc;

    public void save(UUID workspace, UUID account, Grant grant, String reason) {
        jdbc.update(
            """
            INSERT INTO organization_support_access
                (id,workspace_id,account_id,approver_id,support_id,device_id,action,expires_at,reason)
            VALUES (?,?,?,?,?,?,?,?,?)
            """,
            grant.id(),
            workspace,
            account,
            grant.approver(),
            grant.support(),
            grant.deviceId(),
            grant.action().wireValue(),
            Timestamp.from(grant.expiresAt()),
            reason
        );
    }

    public List<Grant> list(UUID workspace, UUID account) {
        return jdbc.query(
            """
            SELECT id,approver_id,support_id,device_id,action,expires_at,revoked_at
            FROM organization_support_access WHERE workspace_id=? AND account_id=?
            ORDER BY approved_at DESC, id
            """,
            (row, index) ->
                new Grant(
                    row.getObject("id", UUID.class),
                    row.getObject("approver_id", UUID.class),
                    row.getObject("support_id", UUID.class),
                    row.getObject("device_id", UUID.class),
                    ResourceAction.fromWire(row.getString("action")),
                    row.getTimestamp("expires_at").toInstant(),
                    row.getTimestamp("revoked_at") == null
                        ? null
                        : row.getTimestamp("revoked_at").toInstant()
                ),
            workspace,
            account
        );
    }

    public boolean revoke(UUID workspace, UUID account, UUID id) {
        return (
            jdbc.update(
                """
                UPDATE organization_support_access SET revoked_at=clock_timestamp()
                WHERE workspace_id=? AND account_id=? AND id=? AND revoked_at IS NULL
                """,
                workspace,
                account,
                id
            ) > 0
        );
    }

    public boolean permits(
        UUID workspace,
        UUID account,
        UUID support,
        UUID device,
        ResourceAction action
    ) {
        return Boolean.TRUE.equals(
            jdbc.queryForObject(
                """
                SELECT EXISTS(SELECT 1 FROM organization_support_access s
                    JOIN devices d ON d.account_id=s.account_id AND d.id=s.device_id
                    WHERE s.workspace_id=? AND s.account_id=? AND s.support_id=? AND s.device_id=?
                    AND s.action=? AND s.revoked_at IS NULL AND s.expires_at>clock_timestamp()
                    AND d.deleted_at IS NULL)
                """,
                Boolean.class,
                workspace,
                account,
                support,
                device,
                action.wireValue()
            )
        );
    }
}
