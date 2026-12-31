package com.voltcanary.alert.configurable.adapter;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.alert.configurable.application.AutomationGrantReviews;
import com.voltcanary.alert.configurable.application.EvidencePolicyReviews;
import com.voltcanary.alert.configurable.domain.AutomationGrantScope;
import com.voltcanary.alert.configurable.domain.AutomationGrantStatus;
import com.voltcanary.alert.configurable.domain.EvidencePolicyDefinition;
import com.voltcanary.alert.configurable.domain.EvidencePolicyStatus;
import com.voltcanary.alert.configurable.domain.WindowAlertReceipt;
import com.voltcanary.alert.configurable.domain.WindowAlertSettlement;
import com.voltcanary.alert.notification.application.NotificationPreferenceService;
import com.voltcanary.alert.notification.port.AlertNotificationPort;
import com.voltcanary.alert.service.AlertMaintenanceSuppressionService;
import com.voltcanary.alert.service.DeviceHistoryDeletion;
import com.voltcanary.common.security.VclWorkerAssertion;
import com.voltcanary.common.security.VclWorkerOperation;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

class RuleWindowAlertSettlementTest {

    private JdbcTemplate jdbc;
    private RuleWindowAlertEffects effects;
    private ObjectNode proposal;
    private VclWorkerAssertion.Scope worker;
    private final UUID actor = UUID.randomUUID(),
        proposalId = UUID.randomUUID();

    @BeforeEach
    void setup() {
        var source = new DriverManagerDataSource(
            "jdbc:h2:mem:" +
                UUID.randomUUID() +
                ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=false",
            "sa",
            ""
        );
        Flyway.configure().dataSource(source).load().migrate();
        jdbc = new JdbcTemplate(source);
        effects = new RuleWindowAlertEffects(jdbc, null, null, null, null, null, null, null);
        proposal = WindowAlertProposalTest.proposal();
        var parsed = WindowAlertProposal.parse(bytes());
        worker = new VclWorkerAssertion.Scope(
            actor,
            parsed.uuid("account"),
            parsed.uuid("rule"),
            parsed.uuid("epoch"),
            parsed.uuid("grant"),
            proposalId,
            VclWorkerOperation.WINDOW_ALERT_SETTLEMENT,
            "a".repeat(64)
        );
        UUID reservation = UUID.randomUUID(),
            review = UUID.randomUUID();
        var expires = Instant.now().plusSeconds(3600).atOffset(ZoneOffset.UTC);
        jdbc.update("INSERT INTO cfg_rule_owner_fence(account_id) VALUES(?)", worker.account());
        jdbc.update(
            """
            INSERT INTO cfg_rule_review_reservation(id,account_id,actor_id,rule_id,receipt_id,reservation_key_hash,
                reservation_key,request_digest,output_ids_json,status,expires_at) VALUES(?,?,?,?,?,?,?,?,?,'RESERVED',?)
            """,
            reservation,
            worker.account(),
            actor,
            worker.rule(),
            UUID.randomUUID(),
            "a".repeat(64),
            "test",
            "a".repeat(64),
            "{}",
            expires
        );
        jdbc.update(
            """
            INSERT INTO cfg_grant_review(id,account_id,actor_id,rule_review_id,rule_id,grant_id,receipt_id,
                reservation_key_hash,reservation_key,reservation_digest,status,expires_at) VALUES(?,?,?,?,?,?,?,?,?,?,'SUCCEEDED',?)
            """,
            review,
            worker.account(),
            actor,
            reservation,
            worker.rule(),
            worker.grant(),
            UUID.randomUUID(),
            "a".repeat(64),
            "test",
            "a".repeat(64),
            expires
        );
        jdbc.update(
            """
            INSERT INTO cfg_automation_grant(id,account_id,actor_id,rule_id,review_id,canonical_definition,canonical_pins,
                definition_digest,epoch,status,expires_at) VALUES(?,?,?,?,?,'{}','[]',?,1,'ACTIVE',?)
            """,
            worker.grant(),
            worker.account(),
            actor,
            worker.rule(),
            review,
            "b".repeat(64),
            expires
        );
        proposal.put(
            "grantDigest",
            VclCanonical.sha256(
                "AUTOMATION_GRANT/1:" +
                    worker.grant() +
                    ":" +
                    worker.account() +
                    ":" +
                    actor +
                    ":" +
                    worker.rule() +
                    ":1:ACTIVE:" +
                    "b".repeat(64)
            )
        );
    }

    @Test
    void activeGrantCannotBeAcknowledgedAsClosed() {
        assertCode("ALERT_EFFECT_RECEIPT_UNAVAILABLE");
        jdbc.update("UPDATE cfg_automation_grant SET status='REVOKED' WHERE id=?", worker.grant());
        assertCode("ALERT_EFFECT_RECEIPT_UNAVAILABLE");
    }

    @Test
    void revocationProducesAStableReadOnlySettlementForTheExactProposal() {
        jdbc.update(
            "UPDATE cfg_automation_grant SET status='REVOKED',epoch=2 WHERE id=?",
            worker.grant()
        );
        var first = effects.settle(worker, proposalId, bytes());
        assertEquals(WindowAlertSettlement.Outcome.GRANT_CLOSED, first.outcome());
        assertNull(first.alertId());
        assertEquals(first, effects.settle(worker, proposalId, bytes()));
        assertEquals(
            0,
            jdbc.queryForObject("SELECT COUNT(*) FROM cfg_rule_alert_effect_receipt", Integer.class)
        );
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM alerts", Integer.class));
        proposal.put("grantDigest", "c".repeat(64));
        assertCode("GRANT_CHANGED");
    }

    @Test
    void expiredExactGrantIsTerminalWithoutAnExternalOwnerRead() {
        jdbc.update(
            "UPDATE cfg_automation_grant SET expires_at=? WHERE id=?",
            Instant.EPOCH.atOffset(ZoneOffset.UTC),
            worker.grant()
        );
        assertEquals(
            WindowAlertSettlement.Outcome.GRANT_CLOSED,
            effects.settle(worker, proposalId, bytes()).outcome()
        );
    }

    @Test
    void anExistingReceiptWinsAndRejectsConflictingProposalBytes() {
        UUID receipt = UUID.randomUUID();
        jdbc.update(
            """
            INSERT INTO cfg_rule_alert_effect_receipt(account_id,proposal_id,proposal_digest,alert_id,original_alert_id,receipt_id)
            VALUES(?,?,?,NULL,NULL,?)
            """,
            worker.account(),
            proposalId,
            VclCanonical.sha256(VclCanonical.encode(proposal)),
            receipt
        );
        var result = effects.settle(worker, proposalId, bytes());
        assertEquals(WindowAlertSettlement.Outcome.RECORDED, result.outcome());
        assertEquals(receipt, result.receiptId());
        proposal.put("severity", "CRITICAL");
        assertCode("ALERT_PROPOSAL_CONFLICT");
    }

    @Test
    void changedSourceBeforeCommitRollsBackAlertReceiptAndEvidence() {
        var fixture = effectFixture();
        Mockito.when(
            fixture.sources().verifyWindowSource(ArgumentMatchers.any(), ArgumentMatchers.any())
        )
            .thenReturn(fixture.device())
            .thenThrow(new VclException("ALERT_EVIDENCE_CHANGED", ""));
        assertEquals(
            "ALERT_EVIDENCE_CHANGED",
            assertThrows(VclException.class, () -> apply(fixture.effects())).code()
        );
        assertNoEffect();
    }

    @Test
    void freshMachineViewCannotOverrideRevocationAtTheWriteFence() {
        var fixture = effectFixture();
        jdbc.update(
            "UPDATE cfg_automation_grant SET status='REVOKED',epoch=2 WHERE id=?",
            worker.grant()
        );
        assertEquals(
            "AUTOMATION_GRANT_INACTIVE",
            assertThrows(VclException.class, () -> apply(fixture.effects())).code()
        );
        Mockito.verifyNoInteractions(fixture.sources());
        assertNoEffect();
    }

    @Test
    void competingDeliveriesReturnOneReceiptWithoutSchedulingNotifications() throws Exception {
        var fixture = effectFixture();
        Mockito.when(
            fixture.sources().verifyWindowSource(ArgumentMatchers.any(), ArgumentMatchers.any())
        ).thenReturn(fixture.device());
        try (var executor = Executors.newFixedThreadPool(2)) {
            var start = new CyclicBarrier(2);
            Callable<WindowAlertReceipt> deliver = () -> {
                start.await(10, TimeUnit.SECONDS);
                return apply(fixture.effects());
            };
            var first = executor.submit(deliver);
            var second = executor.submit(deliver);
            var receipt = first.get(10, TimeUnit.SECONDS);
            assertNotNull(receipt.alertId());
            assertEquals(receipt, second.get(10, TimeUnit.SECONDS));
        }
        assertEquals(
            1,
            jdbc.queryForObject("SELECT COUNT(*) FROM cfg_rule_alert_effect_receipt", Integer.class)
        );
        assertEquals(
            1,
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM cfg_rule_alert_private_evidence",
                Integer.class
            )
        );
        Mockito.verifyNoInteractions(fixture.notifications());
    }

    @Test
    void aRetractionResolvesTheAlertAndACorrectionReopensIt() {
        proposal
            .put("profile", "VCL_INTERVAL_WINDOW_ALERT_PROPOSAL/1")
            .remove("coverageProofDigest");
        var fixture = effectFixture();
        Mockito.when(
            fixture.sources().verifyWindowSource(ArgumentMatchers.any(), ArgumentMatchers.any())
        ).thenReturn(fixture.device());
        UUID alert = apply(fixture.effects()).alertId();
        assertEquals("OPEN", alertStatus(alert));

        UUID retraction = UUID.randomUUID();
        proposal.put("profile", "VCL_INTERVAL_WINDOW_ALERT_RETRACTION/1");
        assertEquals(alert, apply(fixture.effects(), retraction).alertId());
        assertEquals("RESOLVED", alertStatus(alert));
        assertCorrection("CONFIGURABLE_RULE_RETRACTED", "RESOLVED", fixture.device(), retraction);

        UUID correction = UUID.randomUUID();
        proposal.put("profile", "VCL_INTERVAL_WINDOW_ALERT_CORRECTION/1");
        assertEquals(alert, apply(fixture.effects(), correction).alertId());
        assertEquals("OPEN", alertStatus(alert));
        assertCorrection("CONFIGURABLE_RULE_REOPENED", "OPEN", fixture.device(), correction);
    }

    private String alertStatus(UUID alert) {
        return jdbc.queryForObject("SELECT status FROM alerts WHERE id=?", String.class, alert);
    }

    private void assertCorrection(String type, String status, UUID device, UUID source) {
        var event = GrantJson.read(
            jdbc.queryForObject(
                "SELECT payload_json FROM alert_events WHERE event_type=?",
                String.class,
                type
            )
        );
        assertEquals(type, event.path("action").asText());
        assertEquals(status, event.path("status").asText());
        assertFalse(event.path("reason").asText().isBlank());
        assertEquals(device.toString(), event.at("/context/deviceId").asText());
        assertEquals(worker.rule().toString(), event.at("/context/ruleId").asText());
        assertEquals(source.toString(), event.at("/context/details/proposalId").asText());
    }

    private WindowAlertReceipt apply(RuleWindowAlertEffects writer, UUID id) {
        var scope = new VclWorkerAssertion.Scope(
            worker.actor(),
            worker.account(),
            worker.rule(),
            worker.epoch(),
            worker.grant(),
            id,
            worker.operation(),
            worker.requestDigest()
        );
        return new TransactionTemplate(
            new DataSourceTransactionManager(jdbc.getDataSource())
        ).execute(status -> writer.apply(scope, id, bytes()));
    }

    private void assertNoEffect() {
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM alerts", Integer.class));
        assertEquals(
            0,
            jdbc.queryForObject("SELECT COUNT(*) FROM cfg_rule_alert_effect_receipt", Integer.class)
        );
        assertEquals(
            0,
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM cfg_rule_alert_private_evidence",
                Integer.class
            )
        );
    }

    private WindowAlertReceipt apply(RuleWindowAlertEffects writer) {
        var transaction = new TransactionTemplate(
            new DataSourceTransactionManager(jdbc.getDataSource())
        );
        return transaction.execute(status -> writer.apply(worker, proposalId, bytes()));
    }

    private record EffectFixture(
        RuleWindowAlertEffects effects,
        WorkerGrantScopeAuthority sources,
        UUID device,
        AlertNotificationPort notifications
    ) {}

    private EffectFixture effectFixture() {
        var grantOwner = Mockito.mock(AutomationGrantReviews.class);
        var policyOwner = Mockito.mock(EvidencePolicyReviews.class);
        var sources = Mockito.mock(WorkerGrantScopeAuthority.class);
        var suppression = Mockito.mock(AlertMaintenanceSuppressionService.class);
        var deletion = Mockito.mock(DeviceHistoryDeletion.class);
        var preferences = Mockito.mock(NotificationPreferenceService.class);
        var notifications = Mockito.mock(AlertNotificationPort.class);
        var parsed = WindowAlertProposal.parse(bytes());
        UUID policy = parsed.uuid("policy"),
            review = UUID.randomUUID(),
            device = UUID.randomUUID();
        var expiry = Instant.now().plusSeconds(300).truncatedTo(ChronoUnit.MICROS);
        var grantDefinition = new AutomationGrantScope(
            List.of(
                new AutomationGrantScope.Resource(
                    parsed.binding(),
                    parsed.schemaRevision(),
                    List.of(UUID.randomUUID())
                )
            ),
            List.of(),
            expiry
        ).json();
        var policyDefinition = new EvidencePolicyDefinition(1, 4).json();
        String grantDigest = VclCanonical.sha256(VclCanonical.encode(grantDefinition));
        String policyDigest = VclCanonical.sha256(VclCanonical.encode(policyDefinition));
        jdbc.update(
            "UPDATE cfg_automation_grant SET canonical_definition=?,definition_digest=?,expires_at=? WHERE id=?",
            VclCanonical.encode(grantDefinition),
            grantDigest,
            expiry.atOffset(ZoneOffset.UTC),
            worker.grant()
        );
        jdbc.update(
            """
            INSERT INTO cfg_evidence_policy_review(id,account_id,actor_id,grant_id,rule_id,grant_epoch,grant_definition_digest,
                policy_id,receipt_id,key_hash,reservation_key,status,expires_at) VALUES(?,?,?,?,?,1,?,?,?,?,?,'SUCCEEDED',?)
            """,
            review,
            worker.account(),
            actor,
            worker.grant(),
            worker.rule(),
            grantDigest,
            policy,
            UUID.randomUUID(),
            "a".repeat(64),
            "test",
            expiry.atOffset(ZoneOffset.UTC)
        );
        jdbc.update(
            """
            INSERT INTO cfg_evidence_policy(id,account_id,actor_id,rule_id,grant_id,grant_epoch,grant_definition_digest,
                review_id,canonical_definition,definition_digest,expires_at) VALUES(?,?,?,?,?,1,?,?,?,?,?)
            """,
            policy,
            worker.account(),
            actor,
            worker.rule(),
            worker.grant(),
            grantDigest,
            review,
            VclCanonical.encode(policyDefinition),
            policyDigest,
            expiry.atOffset(ZoneOffset.UTC)
        );
        proposal.put(
            "grantDigest",
            VclCanonical.sha256(
                "AUTOMATION_GRANT/1:" +
                    worker.grant() +
                    ":" +
                    worker.account() +
                    ":" +
                    actor +
                    ":" +
                    worker.rule() +
                    ":1:ACTIVE:" +
                    grantDigest
            )
        );
        proposal.put(
            "policyDigest",
            VclCanonical.sha256(
                "EVIDENCE_POLICY/1:" +
                    policy +
                    ":" +
                    worker.account() +
                    ":" +
                    actor +
                    ":" +
                    worker.rule() +
                    ":" +
                    worker.grant() +
                    ":1:" +
                    grantDigest +
                    ":" +
                    expiry +
                    ":" +
                    policyDigest
            )
        );
        var grant = new AutomationGrantReviews.GrantView(
            worker.grant(),
            worker.account(),
            actor,
            worker.rule(),
            "source-native-fields-grant-1",
            "1",
            AutomationGrantStatus.ACTIVE,
            expiry,
            grantDigest,
            grantDefinition,
            List.of(),
            List.of()
        );
        var evidence = new EvidencePolicyReviews.PolicyView(
            policy,
            worker.account(),
            actor,
            worker.rule(),
            worker.grant(),
            "1",
            grantDigest,
            "private-reference-evidence-1",
            1,
            EvidencePolicyStatus.ACTIVE,
            true,
            expiry,
            policyDigest,
            policyDefinition
        );
        Mockito.when(
            grantOwner.machineGrant(ArgumentMatchers.any(), ArgumentMatchers.eq(1L))
        ).thenReturn(grant);
        Mockito.when(
            policyOwner.machinePolicy(ArgumentMatchers.any(), ArgumentMatchers.eq(policy))
        ).thenReturn(evidence);
        Mockito.when(deletion.writable(device)).thenReturn(true);
        return new EffectFixture(
            new RuleWindowAlertEffects(
                jdbc,
                grantOwner,
                policyOwner,
                sources,
                suppression,
                deletion,
                preferences,
                notifications
            ),
            sources,
            device,
            notifications
        );
    }

    private byte[] bytes() {
        return VclCanonical.encode(proposal).getBytes(StandardCharsets.UTF_8);
    }

    private void assertCode(String code) {
        assertEquals(
            code,
            assertThrows(VclException.class, () ->
                effects.settle(worker, proposalId, bytes())
            ).code()
        );
    }
}
