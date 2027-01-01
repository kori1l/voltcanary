package com.voltcanary.alert.configurable.adapter;

import static com.voltcanary.alert.configurable.adapter.RuleAlertAuthority.require;

import com.voltcanary.alert.configurable.domain.WindowAlertReceipt;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;

/** Durable answers: one receipt for a proposal and one outcome for an occurrence. */
final class RuleAlertReceipts {

    private RuleAlertReceipts() {}

    record Occurrence(UUID alert) {}

    static Occurrence occurrence(
        Connection connection,
        UUID account,
        String dedup
    ) throws SQLException {
        try (
            var query = connection.prepareStatement(
                """
                SELECT alert_id FROM cfg_rule_alert_occurrence_outcome WHERE account_id=? AND deduplication_key=?
                """
            )
        ) {
            query.setObject(1, account);
            query.setString(2, dedup);
            try (var rows = query.executeQuery()) {
                return rows.next() ? new Occurrence(rows.getObject(1, UUID.class)) : null;
            }
        }
    }

    static void recordOccurrence(
        Connection connection,
        UUID account,
        String dedup,
        Occurrence occurrence
    ) throws SQLException {
        try (
            var insert = connection.prepareStatement(
                """
                INSERT INTO cfg_rule_alert_occurrence_outcome(account_id,deduplication_key,alert_id) VALUES (?,?,?)
                """
            )
        ) {
            insert.setObject(1, account);
            insert.setString(2, dedup);
            insert.setObject(3, occurrence.alert());
            insert.executeUpdate();
        }
    }

    static WindowAlertReceipt find(
        Connection connection,
        UUID account,
        UUID proposalId
    ) throws SQLException {
        try (
            var query = connection.prepareStatement(
                """
                SELECT proposal_digest,original_alert_id,receipt_id FROM cfg_rule_alert_effect_receipt WHERE account_id=? AND proposal_id=?
                """
            )
        ) {
            query.setObject(1, account);
            query.setObject(2, proposalId);
            try (var rows = query.executeQuery()) {
                return rows.next()
                    ? new WindowAlertReceipt(
                          proposalId,
                          rows.getString(1),
                          rows.getObject(2, UUID.class),
                          rows.getObject(3, UUID.class)
                      )
                    : null;
            }
        }
    }

    static void record(
        Connection connection,
        UUID account,
        WindowAlertReceipt receipt
    ) throws SQLException {
        try (
            var insert = connection.prepareStatement(
                """
                INSERT INTO cfg_rule_alert_effect_receipt(account_id,proposal_id,proposal_digest,original_alert_id,receipt_id)
                VALUES (?,?,?,?,?)
                """
            )
        ) {
            insert.setObject(1, account);
            insert.setObject(2, receipt.proposalId());
            insert.setString(3, receipt.proposalDigest());
            insert.setObject(4, receipt.alertId());
            insert.setObject(5, receipt.receiptId());
            insert.executeUpdate();
        }
    }

    static void requireSame(WindowAlertReceipt existing, WindowAlertProposal proposal) {
        require(existing.proposalDigest().equals(proposal.digest()), "ALERT_PROPOSAL_CONFLICT");
    }
}
