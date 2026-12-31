package com.voltcanary.common.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.security.OrganizationCapability;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** Only safe, structured values are admitted. Never capture request bodies or free text. */
public final class OrganizationAudit {

    private static final int MAX_RECENT_ENTRIES = 100;

    public enum Action {
        SUPPORT_APPROVED,
        SUPPORT_REVOKED,
        SUPPORT_READ,
        SUPPORT_DENIED,
        CONFIGURATION_RIGHTS,
        DEVICE_CREATED,
        DEVICE_UPDATED,
        DEVICE_STATUS,
        LOCATION_CHANGED,
        SOURCE_CHANGED,
        DASHBOARD_PUBLISHED,
        RULE_CREATED,
        RULE_UPDATED,
        RULE_DELETED,
        CHANNEL_CHANGED,
        CHANNEL_DELETED,
        RESOURCE_READ,
        RESOURCE_DENIED,
    }

    public record Snapshot(
        UUID relatedId,
        Boolean enabled,
        BigDecimal threshold,
        Long revision,
        Instant expiresAt,
        Set<OrganizationCapability> capabilities
    ) {
        public Snapshot(
            UUID relatedId,
            Boolean enabled,
            BigDecimal threshold,
            Long revision,
            Instant expiresAt
        ) {
            this(relatedId, enabled, threshold, revision, expiresAt, null);
        }

        public static Snapshot related(UUID id) {
            return new Snapshot(id, null, null, null, null);
        }

        public static Snapshot revision(long revision) {
            return new Snapshot(null, null, null, revision, null);
        }
    }

    public record Entry(
        UUID id,
        UUID workspaceId,
        UUID accountId,
        UUID actorId,
        UUID targetId,
        Action action,
        Instant occurredAt,
        Snapshot before,
        Snapshot after,
        UUID aiCorrelationId
    ) {}

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public OrganizationAudit(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    public void record(
        UUID workspace,
        UUID account,
        UUID actor,
        UUID target,
        Action action,
        Snapshot before,
        Snapshot after
    ) {
        if (workspace == null) {
            return;
        }
        jdbc.update(
            """
            INSERT INTO organization_change_audit
                (id,workspace_id,account_id,actor_id,target_id,action,before_state,after_state,ai_correlation_id)
            VALUES (?,?,?,?,?,?,?,?,?)
            """,
            UUID.randomUUID(),
            workspace,
            account,
            actor,
            target,
            action.name(),
            encode(before),
            encode(after),
            OrganizationSelection.agentCorrelation()
        );
    }

    public List<Entry> recent(UUID workspace, UUID account) {
        return jdbc.query(
            """
            SELECT * FROM organization_change_audit WHERE workspace_id=? AND account_id=?
            ORDER BY occurred_at DESC, id LIMIT ?
            """,
            (row, index) ->
                new Entry(
                    row.getObject("id", UUID.class),
                    workspace,
                    account,
                    row.getObject("actor_id", UUID.class),
                    row.getObject("target_id", UUID.class),
                    Action.valueOf(row.getString("action")),
                    row.getTimestamp("occurred_at").toInstant(),
                    decode(row.getString("before_state")),
                    decode(row.getString("after_state")),
                    row.getObject("ai_correlation_id", UUID.class)
                ),
            workspace,
            account,
            MAX_RECENT_ENTRIES
        );
    }

    private String encode(Snapshot snapshot) {
        if (snapshot == null) {
            return null;
        }
        try {
            return mapper.writeValueAsString(snapshot);
        } catch (JsonProcessingException invalid) {
            throw new IllegalStateException(invalid);
        }
    }

    private Snapshot decode(String value) {
        if (value == null) {
            return null;
        }
        try {
            return mapper.readValue(value, Snapshot.class);
        } catch (JsonProcessingException invalid) {
            throw new IllegalStateException(invalid);
        }
    }
}
