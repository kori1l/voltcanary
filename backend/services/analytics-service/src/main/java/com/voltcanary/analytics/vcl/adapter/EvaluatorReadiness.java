package com.voltcanary.analytics.vcl.adapter;

import com.voltcanary.analytics.vcl.RuleDeployment;
import com.voltcanary.analytics.vcl.RuleDeploymentState;
import com.voltcanary.vcl.VclException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;

/** The acknowledgement of the evaluator that one exact epoch is prepared for execution. */
record EvaluatorReadiness(String bundleDigest, String checkpointDigest, String readinessDigest) {
    EvaluatorReadiness {
        for (var digest : new String[] { bundleDigest, checkpointDigest, readinessDigest }) {
            if (digest == null || !digest.matches("[0-9a-f]{64}")) {
                throw new VclException("EVALUATOR_READINESS_INVALID", "");
            }
        }
    }

    static Optional<EvaluatorReadiness> find(
        Connection connection,
        UUID account,
        UUID epoch
    ) throws SQLException {
        try (
            var query = JdbcKeyedStateStore.prepare(
                connection,
                """
                SELECT bundle_digest,checkpoint_digest,readiness_digest FROM vcl_rule_evaluator_readiness
                WHERE account_id=? AND deployment_epoch=?
                """
            )
        ) {
            query.setObject(1, account);
            query.setObject(2, epoch);
            try (var rows = query.executeQuery()) {
                return rows.next()
                    ? Optional.of(
                          new EvaluatorReadiness(
                              rows.getString(1),
                              rows.getString(2),
                              rows.getString(3)
                          )
                      )
                    : Optional.empty();
            }
        }
    }

    /** Keeps the first acknowledgement; a repeated one has to be equal. */
    static void acknowledge(
        Connection connection,
        RuleDeployment current,
        EvaluatorReadiness readiness
    ) throws SQLException {
        UUID account = current.account();
        UUID epoch = current.epoch();
        var existing = find(connection, account, epoch);
        if (existing.isPresent()) {
            require(existing.get().equals(readiness), "EVALUATOR_READINESS_CHANGED");
        } else {
            require(current.state() == RuleDeploymentState.ACTIVATING, "DEPLOYMENT_CHANGED");
            require(
                current.start().checkpointDigest().equals(readiness.checkpointDigest()),
                "EVALUATOR_READINESS_CHANGED"
            );
            try (
                var insert = JdbcKeyedStateStore.prepare(
                    connection,
                    """
                    INSERT INTO vcl_rule_evaluator_readiness(account_id,deployment_epoch,bundle_digest,
                    checkpoint_digest,readiness_digest) VALUES (?,?,?,?,?)
                    """
                )
            ) {
                insert.setObject(1, account);
                insert.setObject(2, epoch);
                insert.setString(3, readiness.bundleDigest());
                insert.setString(4, readiness.checkpointDigest());
                insert.setString(5, readiness.readinessDigest());
                require(insert.executeUpdate() == 1, "EVALUATOR_READINESS_CHANGED");
            }
        }
    }

    private static void require(boolean valid, String code) {
        if (!valid) {
            throw invalid(code);
        }
    }

    private static VclException invalid(String code) {
        return new VclException(code, "");
    }
}
