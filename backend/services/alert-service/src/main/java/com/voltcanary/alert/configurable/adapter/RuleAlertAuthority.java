package com.voltcanary.alert.configurable.adapter;

import com.voltcanary.alert.configurable.application.AutomationGrantReviews;
import com.voltcanary.alert.configurable.application.EvidencePolicyReviews;
import com.voltcanary.alert.configurable.domain.AutomationGrantStatus;
import com.voltcanary.common.security.VclWorkerAssertion;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclException;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.UUID;
import java.util.stream.Collectors;

/** The grant and the evidence policy that allow a proposal, read before and checked under the locks. */
record RuleAlertAuthority(
    AutomationGrantReviews.GrantView grant,
    EvidencePolicyReviews.PolicyView policy
) {
    void lock(Connection connection, VclWorkerAssertion.Scope scope) throws SQLException {
        lockAccount(connection, scope.account());
        try (
            var lock = connection.prepareStatement(
                """
                SELECT g.expires_at,p.expires_at FROM cfg_automation_grant g JOIN cfg_evidence_policy p
                    ON p.account_id=g.account_id AND p.grant_id=g.id AND p.grant_epoch=g.epoch
                    AND p.grant_definition_digest=g.definition_digest
                WHERE g.id=? AND g.account_id=? AND g.actor_id=? AND g.rule_id=? AND g.epoch=? AND g.status=?
                    AND g.definition_digest=? AND p.id=? AND p.actor_id=g.actor_id AND p.rule_id=g.rule_id
                    AND p.definition_digest=? FOR UPDATE
                """
            )
        ) {
            lock.setObject(1, grant.id());
            lock.setObject(2, scope.account());
            lock.setObject(3, scope.actor());
            lock.setObject(4, scope.rule());
            lock.setLong(5, Long.parseLong(grant.epoch()));
            lock.setString(6, AutomationGrantStatus.ACTIVE.name());
            lock.setString(7, grant.definitionDigest());
            lock.setObject(8, policy.id());
            lock.setString(9, policy.definitionDigest());
            try (var rows = lock.executeQuery()) {
                require(rows.next(), "AUTOMATION_GRANT_INACTIVE");
                var now = OwnerDatabaseClock.now(connection);
                require(
                    rows.getObject(1, OffsetDateTime.class).toInstant().equals(grant.expiresAt()) &&
                        rows
                            .getObject(2, OffsetDateTime.class)
                            .toInstant()
                            .equals(policy.expiresAt()) &&
                        now.isBefore(grant.expiresAt()) &&
                        now.isBefore(policy.expiresAt()),
                    "AUTOMATION_GRANT_INACTIVE"
                );
            }
        }
    }

    void requireActive(Instant now) {
        require(
            now.isBefore(grant.expiresAt()) && now.isBefore(policy.expiresAt()),
            "AUTOMATION_GRANT_INACTIVE"
        );
    }

    static void lockAccount(Connection connection, UUID account) throws SQLException {
        try (
            var lock = connection.prepareStatement(
                "SELECT account_id FROM cfg_rule_owner_fence WHERE account_id=? FOR UPDATE"
            )
        ) {
            lock.setObject(1, account);
            try (var rows = lock.executeQuery()) {
                require(rows.next(), "OWNER_ACCESS_REVOKED");
            }
        }
    }

    static boolean policyExpired(
        Connection connection,
        VclWorkerAssertion.Scope worker,
        WindowAlertProposal proposal,
        String grantDefinition,
        Instant now
    ) throws SQLException {
        UUID id = proposal.uuid("policy");
        try (
            var query = connection.prepareStatement(
                """
                SELECT expires_at,definition_digest FROM cfg_evidence_policy
                WHERE id=? AND account_id=? AND actor_id=? AND rule_id=? AND grant_id=?
                    AND grant_epoch=? AND grant_definition_digest=? FOR UPDATE
                """
            )
        ) {
            query.setObject(1, id);
            query.setObject(2, worker.account());
            query.setObject(3, worker.actor());
            query.setObject(4, worker.rule());
            query.setObject(5, worker.grant());
            query.setLong(6, proposal.grantEpoch());
            query.setString(7, grantDefinition);
            try (var rows = query.executeQuery()) {
                if (!rows.next()) {
                    return false;
                }
                var expiry = rows.getObject(1, OffsetDateTime.class).toInstant();
                return (
                    !now.isBefore(expiry) &&
                    proposal
                        .text("policyDigest")
                        .equals(
                            policyDigest(
                                worker,
                                id,
                                Long.toString(proposal.grantEpoch()),
                                grantDefinition,
                                expiry,
                                rows.getString(2)
                            )
                        )
                );
            }
        }
    }

    static String grantDigest(AutomationGrantReviews.GrantView grant) {
        return digest(
            "AUTOMATION_GRANT/1",
            grant.id(),
            grant.accountId(),
            grant.actorId(),
            grant.ruleId(),
            grant.epoch(),
            grant.status(),
            grant.definitionDigest()
        );
    }

    /** The digest that the grant had while the proposal was allowed. */
    static String activeGrantDigest(
        VclWorkerAssertion.Scope worker,
        WindowAlertProposal proposal,
        String definition
    ) {
        return digest(
            "AUTOMATION_GRANT/1",
            worker.grant(),
            worker.account(),
            worker.actor(),
            worker.rule(),
            proposal.grantEpoch(),
            AutomationGrantStatus.ACTIVE,
            definition
        );
    }

    static String policyDigest(
        VclWorkerAssertion.Scope worker,
        UUID id,
        String grantEpoch,
        String grantDefinition,
        Instant expiry,
        String definition
    ) {
        return digest(
            "EVIDENCE_POLICY/1",
            id,
            worker.account(),
            worker.actor(),
            worker.rule(),
            worker.grant(),
            grantEpoch,
            grantDefinition,
            expiry,
            definition
        );
    }

    private static String digest(Object... parts) {
        return VclCanonical.sha256(
            Arrays.stream(parts).map(String::valueOf).collect(Collectors.joining(":"))
        );
    }

    static void require(boolean condition, String code) {
        if (!condition) {
            throw new VclException(code, "");
        }
    }
}
