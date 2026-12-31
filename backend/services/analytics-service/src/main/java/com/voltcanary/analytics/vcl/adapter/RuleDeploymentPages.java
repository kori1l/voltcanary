package com.voltcanary.analytics.vcl.adapter;

import com.voltcanary.analytics.vcl.RuleDeployment;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Reads of deployment rows without a lock. */
final class RuleDeploymentPages {

    static Optional<RuleDeployment> find(
        Connection connection,
        UUID account,
        UUID epoch
    ) throws SQLException {
        try (
            var query = connection.prepareStatement(
                """
                SELECT *
                FROM vcl_rule_deployments WHERE account_id=? AND deployment_epoch=?
                """
            )
        ) {
            query.setObject(1, Objects.requireNonNull(account));
            query.setObject(2, Objects.requireNonNull(epoch));
            return rows(query).stream().findFirst();
        }
    }

    static List<RuleDeployment> page(
        Connection connection,
        int limit,
        int offset,
        boolean includeDraining,
        boolean requireSessionTimer
    ) throws SQLException {
        String sessionCondition = requireSessionTimer
            ? """
              AND EXISTS (
                  SELECT 1 FROM vcl_keyed_state s
                  JOIN vcl_keyed_timers t ON t.account_id=s.account_id AND t.key_digest=s.key_digest
                  WHERE s.account_id=d.account_id AND s.rule_id=d.rule_id AND s.deployment_epoch=d.deployment_epoch
                      AND t.timer_kind IN ('SESSION_TIMEOUT','WAIT_TIMEOUT')
              )
              """
            : "";
        String sql =
            """
            SELECT d.* FROM vcl_rule_deployments d
            WHERE d.state='ACTIVE' OR (? AND d.drain_before IS NOT NULL
            """ +
            sessionCondition +
            """
            )
            ORDER BY d.account_id,d.rule_id,d.deployment_epoch LIMIT ? OFFSET ?
            """;
        try (var query = connection.prepareStatement(sql)) {
            query.setBoolean(1, includeDraining);
            query.setInt(2, limit);
            query.setInt(3, offset);
            return rows(query);
        }
    }

    /** Pending epochs whose evaluator has not acknowledged its preparation yet. */
    static List<RuleDeployment> withoutReadiness(
        Connection connection,
        int limit,
        int offset
    ) throws SQLException {
        try (
            var query = JdbcKeyedStateStore.prepare(
                connection,
                """
                SELECT d.* FROM vcl_rule_deployments d WHERE d.state='STAGED' AND d.starts_at IS NOT NULL
                    AND d.drain_before IS NULL AND NOT EXISTS (
                        SELECT 1 FROM vcl_rule_evaluator_readiness r WHERE r.account_id=d.account_id
                            AND r.deployment_epoch=d.deployment_epoch)
                ORDER BY d.account_id,d.deployment_epoch LIMIT ? OFFSET ?
                """
            )
        ) {
            query.setInt(1, limit);
            query.setInt(2, offset);
            return rows(query);
        }
    }

    private static List<RuleDeployment> rows(PreparedStatement query) throws SQLException {
        try (var rows = query.executeQuery()) {
            var result = new ArrayList<RuleDeployment>();
            while (rows.next()) {
                result.add(RuleDeploymentRows.read(rows));
            }
            return List.copyOf(result);
        }
    }

    private RuleDeploymentPages() {}
}
