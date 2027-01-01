package com.voltcanary.alert.configurable.adapter;

import static com.voltcanary.alert.configurable.adapter.RuleAlertAuthority.require;

import com.voltcanary.alert.configurable.application.AutomationGrantReviews;
import com.voltcanary.alert.configurable.application.EvidencePolicyReviews;
import com.voltcanary.alert.configurable.domain.AutomationGrantScope;
import com.voltcanary.alert.configurable.domain.WindowAlertReceipt;
import com.voltcanary.alert.configurable.domain.WindowAlertSettlement;
import com.voltcanary.alert.configurable.port.WindowAlertEffects;
import com.voltcanary.alert.domain.AlertTypeNames;
import com.voltcanary.alert.domain.SuppressedEventType;
import com.voltcanary.alert.notification.application.NotificationPreferenceService;
import com.voltcanary.alert.notification.domain.NotificationAlertStatus;
import com.voltcanary.alert.notification.domain.NotificationEventType;
import com.voltcanary.alert.notification.port.AlertNotificationPort;
import com.voltcanary.alert.notification.port.AlertNotificationRequest;
import com.voltcanary.alert.service.AlertMaintenanceSuppressionService;
import com.voltcanary.alert.service.DeviceHistoryDeletion;
import com.voltcanary.common.security.VclWorkerAssertion;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Alert-owner admission with grant fencing and a durable receipt for each exact proposal. */
@Service
@RequiredArgsConstructor
public class RuleWindowAlertEffects implements WindowAlertEffects {

    private final JdbcTemplate jdbc;
    private final AutomationGrantReviews grants;
    private final EvidencePolicyReviews policies;
    private final WorkerGrantScopeAuthority sources;
    private final AlertMaintenanceSuppressionService suppression;
    private final DeviceHistoryDeletion deviceHistory;
    private final NotificationPreferenceService notificationPreferences;
    private final AlertNotificationPort notifications;

    @Override
    @Transactional
    public WindowAlertReceipt apply(
        VclWorkerAssertion.Scope worker,
        UUID proposalId,
        byte[] bytes
    ) {
        var proposal = scopedProposal(worker, proposalId, bytes);
        var authority = authority(worker, proposal);
        return jdbc.execute(
            (ConnectionCallback<WindowAlertReceipt>) connection ->
                admit(connection, worker, proposalId, proposal, authority)
        );
    }

    private RuleAlertAuthority authority(
        VclWorkerAssertion.Scope worker,
        WindowAlertProposal proposal
    ) {
        var grant = grants.machineGrant(retarget(worker, worker.grant()), proposal.grantEpoch());
        var scope = AutomationGrantScope.parse(grant.definition());
        require(
            scope
                .sourceBindings()
                .stream()
                .anyMatch(
                    binding ->
                        binding.id().equals(proposal.binding()) &&
                        binding.schemaRevision() == proposal.schemaRevision()
                ),
            "ALERT_PROPOSAL_SCOPE_CHANGED"
        );
        require(
            RuleAlertAuthority.grantDigest(grant).equals(proposal.text("grantDigest")),
            "GRANT_CHANGED"
        );
        var policy = policies.machinePolicy(
            retarget(worker, proposal.uuid("policy")),
            proposal.uuid("policy")
        );
        String policyDigest = RuleAlertAuthority.policyDigest(
            worker,
            policy.id(),
            policy.grantEpoch(),
            policy.grantDefinitionDigest(),
            policy.expiresAt(),
            policy.definitionDigest()
        );
        require(policyDigest.equals(proposal.text("policyDigest")), "EVIDENCE_POLICY_CHANGED");
        require(
            proposal.observationReferences().size() <=
                policy.definition().path("maxObservationReferences").intValue(),
            "EVIDENCE_POLICY_LIMIT_INVALID"
        );
        return new RuleAlertAuthority(grant, policy);
    }

    private WindowAlertReceipt admit(
        Connection connection,
        VclWorkerAssertion.Scope worker,
        UUID proposalId,
        WindowAlertProposal proposal,
        RuleAlertAuthority authority
    ) throws SQLException {
        authority.lock(connection, worker);
        var existing = RuleAlertReceipts.find(connection, worker.account(), proposalId);
        if (existing != null) {
            RuleAlertReceipts.requireSame(existing, proposal);
            return existing;
        }
        UUID device = sources.verifyWindowSource(worker, proposal);
        require(deviceHistory.writable(device), "OWNER_ACCESS_REVOKED");
        var now = OwnerDatabaseClock.now(connection);
        authority.requireActive(now);
        var rows = new RuleAlertRows(connection, worker, device, proposalId, proposal, now);
        var result = new WindowAlertReceipt(
            proposalId,
            proposal.digest(),
            applyEffect(rows),
            UUID.randomUUID()
        );
        RuleAlertReceipts.record(connection, worker.account(), result);
        RuleAlertEvidence.append(
            connection,
            worker.account(),
            device,
            proposalId,
            proposal,
            authority.policy().definition().path("retentionDays").intValue(),
            now
        );
        require(
            device.equals(sources.verifyWindowSource(worker, proposal)),
            "ALERT_EVIDENCE_CHANGED"
        );
        authority.requireActive(OwnerDatabaseClock.now(connection));
        return result;
    }

    /** One occurrence has at most one alert. Later proposals only resolve or reopen that alert. */
    private UUID applyEffect(RuleAlertRows rows) throws SQLException {
        var proposal = rows.proposal();
        UUID account = rows.worker().account();
        String dedup = "vcl:" + account + ":" + proposal.text("dedup");
        var occurrence = RuleAlertReceipts.occurrence(rows.connection(), account, dedup);
        if (occurrence == null) {
            if (proposal.retraction()) {
                return null;
            }
            UUID alert = suppressed(rows, proposal.effectEnd()) ? null : open(rows, dedup);
            RuleAlertReceipts.recordOccurrence(
                rows.connection(),
                account,
                dedup,
                new RuleAlertReceipts.Occurrence(alert)
            );
            return alert;
        }
        UUID alert = occurrence.alert();
        if (alert == null) {
            return null;
        }
        if (proposal.retraction()) {
            rows.retract(alert);
        } else if (proposal.correction() && !suppressed(rows, proposal.end())) {
            rows.reopen(alert);
        }
        return alert;
    }

    private boolean suppressed(RuleAlertRows rows, Instant end) {
        return suppression.suppressesEvent(
            rows.device(),
            rows.proposalId(),
            SuppressedEventType.CONFIGURABLE_RULE_MATCHED,
            rows.proposal().start(),
            end,
            end
        );
    }

    private UUID open(RuleAlertRows rows, String dedup) throws SQLException {
        UUID alert = rows.insert(dedup);
        UUID event = rows.appendCreated(alert);
        var worker = rows.worker();
        if (!notificationPreferences.configurableRuleDeliveryEnabled(worker.account())) {
            return alert;
        }
        var proposal = rows.proposal();
        notifications.alertCreated(
            new AlertNotificationRequest(
                alert,
                event,
                worker.account(),
                rows.device(),
                null,
                null,
                null,
                worker.rule().toString(),
                proposal.start(),
                proposal.end(),
                proposal.text("measureDigest"),
                NotificationEventType.CONFIGURABLE_RULE_MATCHED,
                AlertTypeNames.CONFIGURABLE_RULE,
                proposal.severity().name(),
                NotificationAlertStatus.OPEN,
                "Rule condition matched",
                "A rule condition matched.",
                rows.now(),
                event + ":" + NotificationEventType.CONFIGURABLE_RULE_MATCHED
            )
        );
        return alert;
    }

    @Override
    @Transactional(readOnly = true)
    public WindowAlertReceipt reconcile(
        VclWorkerAssertion.Scope worker,
        UUID proposalId,
        byte[] bytes
    ) {
        var proposal = scopedProposal(worker, proposalId, bytes);
        return jdbc.execute(
            (ConnectionCallback<WindowAlertReceipt>) connection -> {
                try (
                    var owner = connection.prepareStatement(
                        """
                        SELECT id FROM cfg_automation_grant WHERE id=? AND account_id=? AND actor_id=? AND rule_id=?
                        """
                    )
                ) {
                    owner.setObject(1, worker.grant());
                    owner.setObject(2, worker.account());
                    owner.setObject(3, worker.actor());
                    owner.setObject(4, worker.rule());
                    try (var rows = owner.executeQuery()) {
                        require(rows.next(), "ALERT_EFFECT_RECEIPT_UNAVAILABLE");
                    }
                }
                var existing = RuleAlertReceipts.find(connection, worker.account(), proposalId);
                require(existing != null, "ALERT_EFFECT_RECEIPT_UNAVAILABLE");
                RuleAlertReceipts.requireSame(existing, proposal);
                return existing;
            }
        );
    }

    @Override
    @Transactional
    public WindowAlertSettlement settle(
        VclWorkerAssertion.Scope worker,
        UUID proposalId,
        byte[] bytes
    ) {
        var proposal = scopedProposal(worker, proposalId, bytes);
        return jdbc.execute(
            (ConnectionCallback<WindowAlertSettlement>) connection ->
                RuleAlertSettlements.settle(connection, worker, proposalId, proposal)
        );
    }

    private static WindowAlertProposal scopedProposal(
        VclWorkerAssertion.Scope worker,
        UUID proposalId,
        byte[] bytes
    ) {
        var proposal = WindowAlertProposal.parse(bytes);
        require(
            proposalId.equals(worker.target()) &&
                worker.account().equals(proposal.uuid("account")) &&
                worker.rule().equals(proposal.uuid("rule")) &&
                worker.epoch().equals(proposal.uuid("epoch")) &&
                worker.grant().equals(proposal.uuid("grant")),
            "ALERT_PROPOSAL_SCOPE_CHANGED"
        );
        return proposal;
    }

    private static VclWorkerAssertion.Scope retarget(VclWorkerAssertion.Scope scope, UUID target) {
        return new VclWorkerAssertion.Scope(
            scope.actor(),
            scope.account(),
            scope.rule(),
            scope.epoch(),
            scope.grant(),
            target,
            scope.operation(),
            scope.requestDigest()
        );
    }
}
