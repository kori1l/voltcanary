package com.voltcanary.analytics.vcl.adapter;

import com.voltcanary.analytics.vcl.RuleDeployment;
import com.voltcanary.analytics.vcl.RuleDeploymentState;
import com.voltcanary.vcl.VclException;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** The deployment row and the checks that other transactions make while holding its lock. */
final class RuleDeploymentRows {

    record BoundaryReservation(UUID epoch, Instant boundary) {}

    static void lockExecutable(
        Connection connection,
        RuleDeployment expected,
        boolean continuingWork
    ) throws SQLException {
        require(
            expected.state() == RuleDeploymentState.ACTIVE ||
                (expected.state() == RuleDeploymentState.DRAINING && continuingWork),
            "DEPLOYMENT_CHANGED"
        );
        lockCurrent(connection, expected);
    }

    static void lockCurrent(Connection connection, RuleDeployment expected) throws SQLException {
        require(
            expected.equals(locked(connection, expected.account(), expected.epoch())),
            "DEPLOYMENT_CHANGED"
        );
    }

    static boolean fenceJournalWindow(
        Connection connection,
        UUID account,
        UUID rule,
        UUID epoch,
        Instant openedAt,
        boolean consumingTimer,
        boolean finalizing
    ) throws SQLException {
        var deployment = findLocked(connection, account, epoch);
        if (deployment.isEmpty()) {
            require(!finalizing, "DEPLOYMENT_UNAVAILABLE");
            return false; // Standalone diagnostic epoch.
        }
        var current = deployment.get();
        require(
            current.rule().equals(rule) &&
                current.includesWindow(openedAt) &&
                (consumingTimer || current.state() == RuleDeploymentState.ACTIVE),
            "DEPLOYMENT_CHANGED"
        );
        if (consumingTimer) {
            require((current.start() != null) == finalizing, "WINDOW_FINALIZATION_REQUIRED");
        }
        if (!consumingTimer) {
            var reservation = pendingCutover(connection, account, epoch);
            require(
                reservation.isEmpty() || openedAt.isBefore(reservation.get().boundary()),
                "DEPLOYMENT_CUTOVER_BOUNDARY_RESERVED"
            );
        }
        return true;
    }

    static void fenceSession(
        Connection connection,
        RuleDeployment current,
        Instant openedAt,
        boolean opening
    ) throws SQLException {
        require(current.start() != null && current.includesWindow(openedAt), "DEPLOYMENT_CHANGED");
        if (opening) {
            require(current.state() == RuleDeploymentState.ACTIVE, "DEPLOYMENT_CHANGED");
            var reservation = pendingCutover(connection, current.account(), current.epoch());
            require(
                reservation.isEmpty() || openedAt.isBefore(reservation.get().boundary()),
                "DEPLOYMENT_CUTOVER_BOUNDARY_RESERVED"
            );
        }
    }

    /** Callers hold the predecessor row lock for both reservation and admission. */
    static Optional<BoundaryReservation> pendingCutover(
        Connection connection,
        UUID account,
        UUID predecessor
    ) throws SQLException {
        try (
            var query = JdbcKeyedStateStore.prepare(
                connection,
                """
                SELECT deployment_epoch,starts_at FROM vcl_rule_deployments
                WHERE account_id=? AND predecessor_epoch=? AND state='STAGED' AND drain_before IS NULL
                FETCH FIRST 2 ROWS ONLY
                """
            )
        ) {
            query.setObject(1, account);
            query.setObject(2, predecessor);
            try (var rows = query.executeQuery()) {
                if (!rows.next()) {
                    return Optional.empty();
                }
                var reservation = new BoundaryReservation(
                    rows.getObject(1, UUID.class),
                    rows.getObject(2, OffsetDateTime.class).toInstant()
                );
                require(!rows.next(), "DEPLOYMENT_CUTOVER_PENDING");
                return Optional.of(reservation);
            }
        }
    }

    static RuleDeployment locked(
        Connection connection,
        UUID account,
        UUID epoch
    ) throws SQLException {
        return findLocked(connection, account, epoch).orElseThrow(() ->
            invalid("DEPLOYMENT_UNAVAILABLE")
        );
    }

    private static Optional<RuleDeployment> findLocked(
        Connection connection,
        UUID account,
        UUID epoch
    ) throws SQLException {
        try (
            var query = JdbcKeyedStateStore.prepare(
                connection,
                """
                SELECT *
                FROM vcl_rule_deployments WHERE account_id=? AND deployment_epoch=? FOR UPDATE
                """
            )
        ) {
            query.setObject(1, Objects.requireNonNull(account));
            query.setObject(2, Objects.requireNonNull(epoch));
            try (var rows = query.executeQuery()) {
                return rows.next() ? Optional.of(read(rows)) : Optional.empty();
            }
        }
    }

    static RuleDeployment read(ResultSet row) throws SQLException {
        try {
            var actor = row.getObject("actor_id", UUID.class);
            if (actor == null) {
                throw invalid("DEPLOYMENT_ACTOR_UNAVAILABLE");
            }
            var drain = row.getObject("drain_before", OffsetDateTime.class);
            var starts = row.getObject("starts_at", OffsetDateTime.class);
            var resumed = row.getObject("resume_from", OffsetDateTime.class);
            var start =
                starts == null
                    ? null
                    : new RuleDeployment.CutoverStart(
                          row.getObject("predecessor_epoch", UUID.class),
                          starts.toInstant(),
                          row.getString("start_checkpoint_digest")
                      );
            var state = RuleDeploymentState.valueOf(row.getString("state"));
            if (row.getObject("paused_at") != null) {
                state = RuleDeploymentState.PAUSED;
            } else if (drain != null) {
                state = RuleDeploymentState.DRAINING;
            } else if (state == RuleDeploymentState.STAGED && start != null) {
                state = RuleDeploymentState.ACTIVATING;
            }
            return new RuleDeployment(
                actor,
                row.getObject("account_id", UUID.class),
                row.getObject("rule_id", UUID.class),
                row.getObject("deployment_epoch", UUID.class),
                row.getObject("bundle_id", UUID.class),
                row.getString("bundle_digest"),
                row.getObject("grant_id", UUID.class),
                state,
                row.getLong("revision"),
                drain == null ? null : drain.toInstant(),
                start,
                resumed == null ? null : resumed.toInstant()
            );
        } catch (RuntimeException error) {
            throw invalid("DEPLOYMENT_ROW_INVALID");
        }
    }

    private RuleDeploymentRows() {}

    private static void require(boolean valid, String code) {
        if (!valid) {
            throw invalid(code);
        }
    }

    private static VclException invalid(String code) {
        return new VclException(code, "");
    }
}
