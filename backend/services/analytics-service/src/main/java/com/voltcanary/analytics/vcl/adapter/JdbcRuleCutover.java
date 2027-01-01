package com.voltcanary.analytics.vcl.adapter;

import com.voltcanary.analytics.vcl.KeyedStateStore;
import com.voltcanary.analytics.vcl.RuleDeployment;
import com.voltcanary.analytics.vcl.RuleDeploymentPolicy;
import com.voltcanary.analytics.vcl.RuleDeploymentState;
import com.voltcanary.vcl.VclException;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** Transfers the active slot of a rule to a reviewed epoch inside one transaction. */
@RequiredArgsConstructor
final class JdbcRuleCutover {

    private final DeployedRuleBundles bundles;
    private final JdbcRuleDeployments.CutoverAuthority authority;
    private final RuleDeployment.CutoverStart start;
    private final RuleStartCheckpointRecipe recipe;

    RuleDeployment run(
        Connection connection,
        UUID account,
        UUID nextEpoch,
        boolean finish
    ) throws SQLException {
        require(!nextEpoch.equals(start.predecessor()), "DEPLOYMENT_BOUNDARY_INVALID");
        var inputs = recipe.inputs();
        require(
            start.checkpointDigest().equals(inputs.checkpointDigest()) &&
                start.boundary().equals(inputs.boundary()),
            "START_CHECKPOINT_CHANGED"
        );
        boolean previousFirst =
            start.predecessor() != null && start.predecessor().compareTo(nextEpoch) < 0;
        var previous = previousFirst
            ? RuleDeploymentRows.locked(connection, account, start.predecessor())
            : null;
        var next = RuleDeploymentRows.locked(connection, account, nextEpoch);
        if (!previousFirst && start.predecessor() != null) {
            previous = RuleDeploymentRows.locked(connection, account, start.predecessor());
        }
        var bundle = bundles.verified(next);
        var mode = RuleDeploymentPolicy.cutover(
            previous == null ? null : previous.rule(),
            next,
            start,
            inputs.documentDigest(),
            bundle.json().path("compilation").path("documentDigest").textValue(),
            (next.state() != RuleDeploymentState.ACTIVATING &&
                next.state() != RuleDeploymentState.ACTIVE) ||
                recipe.equals(readStartRecipe(connection, account, nextEpoch)),
            finish
        );
        if (mode == RuleDeploymentPolicy.CutoverMode.REPLAY) {
            authority.verify(previous, next, start);
            return next;
        }
        verifyPredecessor(connection, previous, next, start.boundary());
        authority.verify(previous, next, start);
        if (mode == RuleDeploymentPolicy.CutoverMode.PREPARE) {
            if (next.state() == RuleDeploymentState.STAGED) {
                saveStartRecipe(connection, next, start, recipe);
            }
            return RuleDeploymentRows.locked(connection, account, nextEpoch);
        }
        requireReady(connection, next);
        if (previous != null) {
            requireNoPendingRoutes(connection, previous);
            beginDrain(connection, previous, start.boundary());
        }
        activate(connection, previous, next);
        return RuleDeploymentRows.locked(connection, account, nextEpoch);
    }

    private void requireReady(Connection connection, RuleDeployment next) throws SQLException {
        var ready = EvaluatorReadiness.find(connection, next.account(), next.epoch()).orElseThrow(
            () -> invalid("EVALUATOR_READINESS_UNAVAILABLE")
        );
        RuleDeploymentPolicy.requireReadiness(
            next.bundleDigest(),
            start.checkpointDigest(),
            ready.bundleDigest(),
            ready.checkpointDigest()
        );
    }

    private static void activate(
        Connection connection,
        RuleDeployment previous,
        RuleDeployment next
    ) throws SQLException {
        try (
            var activate = JdbcKeyedStateStore.prepare(
                connection,
                """
                UPDATE vcl_rule_deployments SET state='ACTIVE',active_slot=1,resume_from=?,
                revision=revision+1,changed_at=CURRENT_TIMESTAMP
                WHERE account_id=? AND deployment_epoch=?
                """
            )
        ) {
            Instant resumed =
                previous == null && lastPause(connection, next) != null
                    ? JdbcKeyedStateStore.now(connection)
                    : null;
            activate.setObject(1, resumed == null ? null : resumed.atOffset(ZoneOffset.UTC));
            activate.setObject(2, next.account());
            activate.setObject(3, next.epoch());
            require(activate.executeUpdate() == 1, "DEPLOYMENT_REVISION_CHANGED");
        }
    }

    private static void requireFreeSlot(
        Connection connection,
        RuleDeployment next
    ) throws SQLException {
        try (
            var query = JdbcKeyedStateStore.prepare(
                connection,
                """
                SELECT 1 FROM vcl_rule_deployments WHERE account_id=? AND rule_id=? AND active_slot=1
                """
            )
        ) {
            query.setObject(1, next.account());
            query.setObject(2, next.rule());
            try (var rows = query.executeQuery()) {
                require(!rows.next(), "DEPLOYMENT_ACTIVE_SLOT_TAKEN");
            }
        }
    }

    private void verifyPredecessor(
        Connection connection,
        RuleDeployment previous,
        RuleDeployment next,
        Instant boundary
    ) throws SQLException {
        if (previous == null) {
            requireFreeSlot(connection, next);
            Instant pausedAt = lastPause(connection, next);
            RuleDeploymentPolicy.requireResumeBoundary(pausedAt, boundary);
            return;
        }
        RuleDeploymentPolicy.requirePredecessor(previous, boundary);
        var reservation = RuleDeploymentRows.pendingCutover(
            connection,
            previous.account(),
            previous.epoch()
        );
        require(
            reservation.isEmpty() || reservation.get().epoch().equals(next.epoch()),
            "DEPLOYMENT_CUTOVER_PENDING"
        );
        verifyUnopenedBoundary(connection, previous, boundary);
        bundles.verified(previous);
    }

    private static Instant lastPause(
        Connection connection,
        RuleDeployment next
    ) throws SQLException {
        try (
            var query = JdbcKeyedStateStore.prepare(
                connection,
                """
                SELECT MAX(paused_at) FROM vcl_rule_deployments WHERE account_id=? AND rule_id=?
                """
            )
        ) {
            query.setObject(1, next.account());
            query.setObject(2, next.rule());
            try (var rows = query.executeQuery()) {
                if (!rows.next()) {
                    return null;
                }
                var paused = rows.getObject(1, OffsetDateTime.class);
                return paused == null ? null : paused.toInstant();
            }
        }
    }

    private static void requireNoPendingRoutes(
        Connection connection,
        RuleDeployment previous
    ) throws SQLException {
        try (
            var query = JdbcKeyedStateStore.prepare(
                connection,
                """
                SELECT 1 FROM vcl_keyed_state s
                JOIN vcl_keyed_outbox o ON o.account_id=s.account_id AND o.key_digest=s.key_digest
                WHERE s.account_id=? AND s.rule_id=? AND s.deployment_epoch=?
                    AND o.output_kind='REKEY' AND o.acknowledged_at IS NULL
                FETCH FIRST 1 ROW ONLY
                """
            )
        ) {
            query.setObject(1, previous.account());
            query.setObject(2, previous.rule());
            query.setObject(3, previous.epoch());
            try (var rows = query.executeQuery()) {
                require(!rows.next(), "DEPLOYMENT_WINDOW_ROUTE_PENDING");
            }
        }
    }

    private static void beginDrain(
        Connection connection,
        RuleDeployment previous,
        Instant boundary
    ) throws SQLException {
        try (
            var drain = JdbcKeyedStateStore.prepare(
                connection,
                """
                UPDATE vcl_rule_deployments SET state='STAGED',active_slot=NULL,drain_before=?,
                revision=revision+1,changed_at=CURRENT_TIMESTAMP WHERE account_id=? AND deployment_epoch=?
                """
            )
        ) {
            drain.setObject(1, boundary.atOffset(ZoneOffset.UTC));
            drain.setObject(2, previous.account());
            drain.setObject(3, previous.epoch());
            require(drain.executeUpdate() == 1, "DEPLOYMENT_REVISION_CHANGED");
        }
    }

    private static void saveStartRecipe(
        Connection connection,
        RuleDeployment next,
        RuleDeployment.CutoverStart start,
        RuleStartCheckpointRecipe recipe
    ) throws SQLException {
        try (
            var update = JdbcKeyedStateStore.prepare(
                connection,
                """
                UPDATE vcl_rule_deployments SET starts_at=?,start_checkpoint_digest=?,predecessor_epoch=?,
                revision=revision+1,changed_at=CURRENT_TIMESTAMP WHERE account_id=? AND deployment_epoch=?
                """
            );
            var insert = JdbcKeyedStateStore.prepare(
                connection,
                """
                INSERT INTO vcl_rule_start_checkpoint(account_id,deployment_epoch,recipe_digest,recipe_payload)
                VALUES (?,?,?,?)
                """
            )
        ) {
            update.setObject(1, start.boundary().atOffset(ZoneOffset.UTC));
            update.setString(2, start.checkpointDigest());
            update.setObject(3, start.predecessor());
            update.setObject(4, next.account());
            update.setObject(5, next.epoch());
            require(update.executeUpdate() == 1, "DEPLOYMENT_REVISION_CHANGED");
            insert.setObject(1, next.account());
            insert.setObject(2, next.epoch());
            insert.setString(3, recipe.digest());
            insert.setString(4, recipe.payload());
            require(insert.executeUpdate() == 1, "START_CHECKPOINT_CHANGED");
        }
    }

    static RuleStartCheckpointRecipe readStartRecipe(
        Connection connection,
        UUID account,
        UUID epoch
    ) throws SQLException {
        try (
            var query = JdbcKeyedStateStore.prepare(
                connection,
                """
                SELECT recipe_payload,recipe_digest FROM vcl_rule_start_checkpoint WHERE account_id=? AND deployment_epoch=?
                """
            )
        ) {
            query.setObject(1, account);
            query.setObject(2, epoch);
            try (var rows = query.executeQuery()) {
                if (!rows.next()) {
                    throw invalid("START_CHECKPOINT_UNAVAILABLE");
                }
                return new RuleStartCheckpointRecipe(rows.getString(1), rows.getString(2));
            }
        }
    }

    private static void verifyUnopenedBoundary(
        Connection connection,
        RuleDeployment previous,
        Instant boundary
    ) throws SQLException {
        try (
            var query = JdbcKeyedStateStore.prepare(
                connection,
                """
                SELECT state_payload,state_digest,journal_opened_at FROM vcl_keyed_state
                WHERE account_id=? AND rule_id=? AND deployment_epoch=? AND state_revision>0
                    AND (journal_opened_at>=? OR journal_opened_at IS NULL)
                FETCH FIRST 129 ROWS ONLY
                """
            )
        ) {
            query.setObject(1, previous.account());
            query.setObject(2, previous.rule());
            query.setObject(3, previous.epoch());
            query.setObject(4, boundary.atOffset(ZoneOffset.UTC));
            try (var rows = query.executeQuery()) {
                int scanned = 0;
                while (rows.next()) {
                    require(rows.getObject(3) == null, "DEPLOYMENT_BOUNDARY_ALREADY_OPEN");
                    require(++scanned <= 128, "DEPLOYMENT_BOUNDARY_HISTORY_LIMIT");
                    var state = KeyedStateStore.State.restore(rows.getString(1), rows.getString(2));
                    var recipe = DurableJournalWindow.recipe(state);
                    require(
                        recipe.window().startInclusive().isBefore(boundary),
                        "DEPLOYMENT_BOUNDARY_ALREADY_OPEN"
                    );
                }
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
