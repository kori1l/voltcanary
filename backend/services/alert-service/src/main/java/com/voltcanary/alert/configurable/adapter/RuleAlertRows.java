package com.voltcanary.alert.configurable.adapter;

import static com.voltcanary.alert.configurable.adapter.RuleAlertAuthority.require;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.voltcanary.alert.domain.AlertEventType;
import com.voltcanary.alert.domain.AlertStatus;
import com.voltcanary.alert.domain.AlertTypeNames;
import com.voltcanary.alert.notification.domain.NotificationAttemptStatus;
import com.voltcanary.alert.notification.domain.NotificationEventType;
import com.voltcanary.common.security.VclWorkerAssertion;
import com.voltcanary.vcl.VclCanonical;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

/** Writes the alert of one proposal and its events on the connection that holds the locks. */
record RuleAlertRows(
    Connection connection,
    VclWorkerAssertion.Scope worker,
    UUID device,
    UUID proposalId,
    WindowAlertProposal proposal,
    Instant now
) {
    UUID insert(String dedup) throws SQLException {
        UUID alert = UUID.randomUUID();
        try (
            var insert = connection.prepareStatement(
                """
                INSERT INTO alerts(id,account_id,device_id,rule_id,calculation_window_start,
                    calculation_window_end,calculation_input_hash,deduplication_key,alert_type,title,description,
                    severity,status,created_at)
                VALUES (?,?,?,?,?,?,?,?,?,'Rule condition matched','A finalized rule window matched.',?,?,?)
                """
            )
        ) {
            insert.setObject(1, alert);
            insert.setObject(2, worker.account());
            insert.setObject(3, device);
            insert.setString(4, worker.rule().toString());
            insert.setTimestamp(5, Timestamp.from(proposal.start()));
            insert.setTimestamp(6, Timestamp.from(proposal.end()));
            insert.setString(7, proposal.text("measureDigest"));
            insert.setString(8, dedup);
            insert.setString(9, AlertTypeNames.CONFIGURABLE_RULE);
            insert.setString(10, proposal.severity().name());
            insert.setString(11, AlertStatus.OPEN.name());
            insert.setTimestamp(12, Timestamp.from(now));
            insert.executeUpdate();
        }
        return alert;
    }

    UUID appendCreated(UUID alert) throws SQLException {
        UUID eventId = UUID.randomUUID();
        AlertEventType type = AlertEventType.CONFIGURABLE_RULE_MATCHED;
        var payload = JsonNodeFactory.instance
            .objectNode()
            .put("eventId", eventId.toString())
            .put("alertId", alert.toString())
            .putNull("actorId")
            .put("action", type.name())
            .put("timestamp", now.toString())
            .put("status", AlertStatus.OPEN.name())
            .putNull("reason");
        var details = payload
            .putObject("context")
            .put("deviceId", device.toString())
            .put("ruleId", worker.rule().toString())
            .put("calculationWindowStart", proposal.start().toString())
            .put("calculationWindowEnd", proposal.end().toString())
            .putObject("details");
        if (proposal.prefix()) {
            details.put("measuredThrough", proposal.effectEnd().toString());
        }
        try (
            var insert = connection.prepareStatement(
                """
                INSERT INTO alert_events(id,alert_id,event_type,payload_json,created_at) VALUES (?,?,?,?,?)
                """
            )
        ) {
            insert.setObject(1, eventId);
            insert.setObject(2, alert);
            insert.setString(3, type.name());
            insert.setString(4, VclCanonical.encode(payload));
            insert.setTimestamp(5, Timestamp.from(now));
            insert.executeUpdate();
        }
        return eventId;
    }

    void retract(UUID alert) throws SQLException {
        try (
            var update = connection.prepareStatement(
                """
                UPDATE alerts SET status=?,resolved_at=?
                WHERE id=? AND account_id=? AND device_id=? AND rule_id=? AND status IN (?,?)
                """
            )
        ) {
            update.setString(1, AlertStatus.RESOLVED.name());
            update.setTimestamp(2, Timestamp.from(now));
            update.setObject(3, alert);
            update.setObject(4, worker.account());
            update.setObject(5, device);
            update.setString(6, worker.rule().toString());
            update.setString(7, AlertStatus.OPEN.name());
            update.setString(8, AlertStatus.ACKNOWLEDGED.name());
            if (update.executeUpdate() == 0) {
                return;
            }
        }
        appendCorrection(
            alert,
            AlertEventType.CONFIGURABLE_RULE_RETRACTED,
            AlertStatus.RESOLVED,
            proposal.shape().retractionReason()
        );
        try (
            var update = connection.prepareStatement(
                """
                UPDATE notification_attempts SET status=?,provider_response_summary=?,updated_at=?,
                    locked_at=NULL,locked_by=NULL,retry_exhausted=FALSE
                WHERE account_id=? AND alert_id=? AND delivery_event_type=?
                    AND status IN (?,?)
                """
            )
        ) {
            update.setString(1, NotificationAttemptStatus.DISABLED.name());
            update.setString(2, "Configurable rule alert was retracted");
            update.setTimestamp(3, Timestamp.from(now));
            update.setObject(4, worker.account());
            update.setObject(5, alert);
            update.setString(6, NotificationEventType.CONFIGURABLE_RULE_MATCHED.name());
            update.setString(7, NotificationAttemptStatus.PENDING.name());
            update.setString(8, NotificationAttemptStatus.RETRYING.name());
            update.executeUpdate();
        }
    }

    void reopen(UUID alert) throws SQLException {
        try (
            var update = connection.prepareStatement(
                """
                UPDATE alerts SET status=?,resolved_at=NULL
                WHERE id=? AND account_id=? AND device_id=? AND rule_id=? AND status=?
                  AND EXISTS (SELECT 1 FROM alert_events e WHERE e.alert_id=alerts.id
                    AND e.event_type=? AND e.created_at=alerts.resolved_at)
                """
            )
        ) {
            update.setString(1, AlertStatus.OPEN.name());
            update.setObject(2, alert);
            update.setObject(3, worker.account());
            update.setObject(4, device);
            update.setString(5, worker.rule().toString());
            update.setString(6, AlertStatus.RESOLVED.name());
            update.setString(7, AlertEventType.CONFIGURABLE_RULE_RETRACTED.name());
            if (update.executeUpdate() == 0) {
                return;
            }
        }
        appendCorrection(
            alert,
            AlertEventType.CONFIGURABLE_RULE_REOPENED,
            AlertStatus.OPEN,
            proposal.shape().reopeningReason()
        );
    }

    private void appendCorrection(
        UUID alert,
        AlertEventType type,
        AlertStatus status,
        String reason
    ) throws SQLException {
        UUID eventId = UUID.randomUUID();
        var payload = JsonNodeFactory.instance
            .objectNode()
            .put("eventId", eventId.toString())
            .put("alertId", alert.toString())
            .putNull("actorId")
            .put("action", type.name())
            .put("timestamp", now.toString())
            .put("status", status.name())
            .put("reason", reason);
        payload
            .putObject("context")
            .put("deviceId", device.toString())
            .put("ruleId", worker.rule().toString())
            .put("calculationWindowStart", proposal.start().toString())
            .put("calculationWindowEnd", proposal.end().toString())
            .putObject("details")
            .put("proposalId", proposalId.toString())
            .put("measureDigest", proposal.text("measureDigest"));
        try (
            var insert = connection.prepareStatement(
                """
                INSERT INTO alert_events(id,alert_id,event_type,payload_json,created_at)
                SELECT ?,id,?,?,? FROM alerts WHERE id=? AND account_id=? AND device_id=? AND rule_id=?
                """
            )
        ) {
            insert.setObject(1, eventId);
            insert.setString(2, type.name());
            insert.setString(3, VclCanonical.encode(payload));
            insert.setTimestamp(4, Timestamp.from(now));
            insert.setObject(5, alert);
            insert.setObject(6, worker.account());
            insert.setObject(7, device);
            insert.setString(8, worker.rule().toString());
            require(insert.executeUpdate() == 1, "ALERT_PROPOSAL_SCOPE_CHANGED");
        }
    }
}
