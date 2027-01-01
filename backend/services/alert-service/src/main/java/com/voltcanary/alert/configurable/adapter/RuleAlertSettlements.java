package com.voltcanary.alert.configurable.adapter;

import static com.voltcanary.alert.configurable.adapter.RuleAlertAuthority.require;

import com.voltcanary.alert.configurable.domain.AutomationGrantStatus;
import com.voltcanary.alert.configurable.domain.WindowAlertSettlement;
import com.voltcanary.common.security.VclWorkerAssertion;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Tells a worker that its proposal is recorded, or that nobody can apply it any more. */
final class RuleAlertSettlements {

    private RuleAlertSettlements() {}

    static WindowAlertSettlement settle(
        Connection connection,
        VclWorkerAssertion.Scope worker,
        UUID proposalId,
        WindowAlertProposal proposal
    ) throws SQLException {
        RuleAlertAuthority.lockAccount(connection, worker.account());
        var grant = lockGrant(connection, worker);
        var existing = RuleAlertReceipts.find(connection, worker.account(), proposalId);
        if (existing != null) {
            RuleAlertReceipts.requireSame(existing, proposal);
            return new WindowAlertSettlement(
                proposalId,
                proposal.digest(),
                existing.alertId(),
                existing.receiptId(),
                WindowAlertSettlement.Outcome.RECORDED
            );
        }
        require(
            RuleAlertAuthority.activeGrantDigest(worker, proposal, grant.definition()).equals(
                proposal.text("grantDigest")
            ),
            "GRANT_CHANGED"
        );
        require(closed(connection, worker, proposal, grant), "ALERT_EFFECT_RECEIPT_UNAVAILABLE");
        return new WindowAlertSettlement(
            proposalId,
            proposal.digest(),
            null,
            closedReceipt(worker, proposalId, proposal),
            WindowAlertSettlement.Outcome.GRANT_CLOSED
        );
    }

    private record GrantState(
        long epoch,
        AutomationGrantStatus status,
        Instant expiresAt,
        String definition
    ) {}

    private static GrantState lockGrant(
        Connection connection,
        VclWorkerAssertion.Scope worker
    ) throws SQLException {
        try (
            var grant = connection.prepareStatement(
                """
                SELECT epoch,status,expires_at,definition_digest FROM cfg_automation_grant
                WHERE id=? AND account_id=? AND actor_id=? AND rule_id=? FOR UPDATE
                """
            )
        ) {
            grant.setObject(1, worker.grant());
            grant.setObject(2, worker.account());
            grant.setObject(3, worker.actor());
            grant.setObject(4, worker.rule());
            try (var rows = grant.executeQuery()) {
                require(rows.next(), "ALERT_EFFECT_RECEIPT_UNAVAILABLE");
                return new GrantState(
                    rows.getLong(1),
                    AutomationGrantStatus.valueOf(rows.getString(2)),
                    rows.getObject(3, OffsetDateTime.class).toInstant(),
                    rows.getString(4)
                );
            }
        }
    }

    /** No worker can apply the proposal any more. */
    private static boolean closed(
        Connection connection,
        VclWorkerAssertion.Scope worker,
        WindowAlertProposal proposal,
        GrantState grant
    ) throws SQLException {
        if (grant.status() == AutomationGrantStatus.REVOKED) {
            return grant.epoch() > proposal.grantEpoch();
        }
        if (
            grant.status() != AutomationGrantStatus.ACTIVE || grant.epoch() != proposal.grantEpoch()
        ) {
            return false;
        }
        var now = OwnerDatabaseClock.now(connection);
        return (
            !now.isBefore(grant.expiresAt()) ||
            RuleAlertAuthority.policyExpired(connection, worker, proposal, grant.definition(), now)
        );
    }

    /** Identifies the proposal, independent of which authority closed first. */
    private static UUID closedReceipt(
        VclWorkerAssertion.Scope worker,
        UUID proposalId,
        WindowAlertProposal proposal
    ) {
        String identity = String.join(
            "\n",
            "VCL_ALERT_GRANT_CLOSED/1",
            worker.account().toString(),
            proposalId.toString(),
            proposal.digest()
        );
        return UUID.nameUUIDFromBytes(identity.getBytes(StandardCharsets.UTF_8));
    }
}
