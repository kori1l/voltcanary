package com.voltcanary.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.voltcanary.analytics.dto.AlertRuleSnapshot;
import com.voltcanary.analytics.service.AlertRuleClient;
import com.voltcanary.analytics.service.MaintenanceWindowProjectionService;
import com.voltcanary.analytics.variable.VariableRuleEvaluation;
import com.voltcanary.analytics.variable.VariableRuleTelemetry;
import com.voltcanary.common.events.alert.AlertRuleConditionType;
import com.voltcanary.common.events.alert.AlertRuleType;
import com.voltcanary.common.events.alert.AlertSeverity;
import com.voltcanary.common.events.telemetry.MeasurementEligibility;
import com.voltcanary.common.events.telemetry.MeasurementsAcceptedEvent;
import com.voltcanary.common.events.telemetry.VariableOrigin;
import com.voltcanary.common.web.JdbcDeviceFence;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(
    properties = {
        "app.kafka.consume-enabled=false",
        "app.kafka.publish-enabled=false",
        "app.analytics.authorization.enabled=false",
        "app.analytics.outbox.reconciliation.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:variable-rules;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=false",
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.flyway.enabled=true",
    }
)
class VariableRuleEvaluationTest {

    private static final long WAIT_SECONDS = 10;

    @Autowired
    TransactionTemplate transactions;

    @Autowired
    JdbcDeviceFence fence;

    @Autowired
    VariableRuleEvaluation evaluation;

    @Autowired
    JdbcTemplate jdbc;

    @MockitoBean
    AlertRuleClient rules;

    @MockitoBean
    VariableRuleTelemetry telemetry;

    @MockitoBean
    MaintenanceWindowProjectionService maintenance;

    @Test
    void exactSpikeCreatesOneTraceableAnomalyAndOutboxOnReplay() {
        var event = event(Instant.now().minusSeconds(1), MeasurementEligibility.LIVE);
        var rule = rule(event);
        when(rules.effectiveRulesStrict(event.deviceId())).thenReturn(List.of(rule));
        declareVariables(event);
        evaluation.evaluate(event);
        evaluation.evaluate(event);
        assertThat(status(event)).isEqualTo("MATCHED");
        assertThat(
            jdbc.queryForObject(
                "select count(*) from anomalies where device_id=?",
                Integer.class,
                event.deviceId()
            )
        ).isEqualTo(1);
        assertThat(
            jdbc.queryForObject(
                "select count(*) from analytics_event_outbox where topic='anomaly.detected.v1' and message_key=?",
                Integer.class,
                event.deviceId().toString()
            )
        ).isEqualTo(1);
    }

    @Test
    void staleBackfillMaintenanceAndMissingCapabilityNeverMatch() {
        var stale = event(Instant.now().minusSeconds(601), MeasurementEligibility.LIVE);
        when(rules.effectiveRulesStrict(stale.deviceId())).thenReturn(List.of(rule(stale)));
        declareVariables(stale);
        evaluation.evaluate(stale);
        assertThat(status(stale)).isEqualTo("STALE");
        var backfill = event(Instant.now(), MeasurementEligibility.BACKFILL);
        evaluation.evaluate(backfill);
        assertThat(
            jdbc.queryForObject(
                "select count(*) from variable_rule_evaluations where event_id=?",
                Integer.class,
                backfill.eventId()
            )
        ).isZero();
        var excluded = event(Instant.now().minusSeconds(2), MeasurementEligibility.LIVE);
        when(rules.effectiveRulesStrict(excluded.deviceId())).thenReturn(List.of(rule(excluded)));
        declareVariables(excluded);
        when(
            maintenance.excludesAnalyticsAt(excluded.deviceId(), excluded.recordedAt())
        ).thenReturn(true);
        evaluation.evaluate(excluded);
        assertThat(status(excluded)).isEqualTo("MAINTENANCE");
    }

    @Test
    void dependencyFailureDoesNotAcknowledgeHealthyEmptyRules() {
        var event = event(Instant.now(), MeasurementEligibility.LIVE);
        when(rules.effectiveRulesStrict(event.deviceId())).thenThrow(
            new IllegalStateException("Unavailable")
        );
        assertThatThrownBy(() -> evaluation.evaluate(event)).isInstanceOf(
            IllegalStateException.class
        );
        assertThat(
            jdbc.queryForObject(
                "select count(*) from variable_rule_evaluations where event_id=?",
                Integer.class,
                event.eventId()
            )
        ).isZero();
        doReturn(List.of(rule(event)))
            .when(rules)
            .effectiveRulesStrict(event.deviceId());
        declareVariables(event);
        evaluation.evaluate(event);
        assertThat(status(event)).isEqualTo("MATCHED");
    }

    @Test
    void remoteReadsHoldNoTransactionAndOneVariableReadServesAllRules() {
        var event = event(Instant.now().minusSeconds(1), MeasurementEligibility.LIVE);
        when(rules.effectiveRulesStrict(event.deviceId())).thenAnswer(call -> {
            assertNoOpenTransaction(event);
            return List.of(rule(event), rule(event), rule(event));
        });
        var declared = variables(event);
        when(telemetry.variables(event.deviceId())).thenAnswer(call -> {
            assertNoOpenTransaction(event);
            return declared;
        });
        evaluation.evaluate(event);
        verify(telemetry, times(1)).variables(event.deviceId());
        assertThat(evaluations(event)).isEqualTo(3);
    }

    @Test
    void parallelWorkersStoreOneResultOfTheSameEvent() throws Exception {
        var event = event(Instant.now().minusSeconds(1), MeasurementEligibility.LIVE);
        var rule = rule(event);
        var bothRead = new CyclicBarrier(2);
        when(rules.effectiveRulesStrict(event.deviceId())).thenAnswer(call -> {
            bothRead.await(WAIT_SECONDS, TimeUnit.SECONDS);
            return List.of(rule);
        });
        declareVariables(event);
        var first = CompletableFuture.runAsync(() -> evaluation.evaluate(event));
        var second = CompletableFuture.runAsync(() -> evaluation.evaluate(event));
        CompletableFuture.allOf(first, second).get(WAIT_SECONDS, TimeUnit.SECONDS);
        assertThat(evaluations(event)).isEqualTo(1);
        assertThat(status(event)).isEqualTo("MATCHED");
        assertThat(anomalies(event)).isEqualTo(1);
    }

    @Test
    void deviceDeletedWhileRulesAreReadKeepsNoResult() {
        var event = event(Instant.now().minusSeconds(1), MeasurementEligibility.LIVE);
        when(rules.effectiveRulesStrict(event.deviceId())).thenAnswer(call -> {
            transactions.executeWithoutResult(status -> fence.close(event.deviceId()));
            return List.of(rule(event));
        });
        declareVariables(event);
        evaluation.evaluate(event);
        assertThat(evaluations(event)).isZero();
        assertThat(anomalies(event)).isZero();
        evaluation.evaluate(event);
        verify(rules, times(1)).effectiveRulesStrict(event.deviceId());
    }

    private void assertNoOpenTransaction(MeasurementsAcceptedEvent event) {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
        // Another worker can take the fence of the device while the other service answers.
        assertThat(
            CompletableFuture.supplyAsync(() ->
                transactions.execute(status -> fence.writable(event.deviceId()))
            ).join()
        ).isTrue();
    }

    private void declareVariables(MeasurementsAcceptedEvent event) {
        when(telemetry.variables(event.deviceId())).thenReturn(variables(event));
    }

    private static VariableRuleTelemetry.Variables variables(MeasurementsAcceptedEvent event) {
        return new VariableRuleTelemetry.Variables(
            event
                .measurements()
                .stream()
                .map(measurement ->
                    new VariableRuleTelemetry.Variable(
                        measurement.variableId(),
                        event.dataSourceId(),
                        measurement.unit(),
                        true
                    )
                )
                .toList()
        );
    }

    private int evaluations(MeasurementsAcceptedEvent event) {
        return jdbc.queryForObject(
            "select count(*) from variable_rule_evaluations where event_id=?",
            Integer.class,
            event.eventId()
        );
    }

    private int anomalies(MeasurementsAcceptedEvent event) {
        return jdbc.queryForObject(
            "select count(*) from anomalies where device_id=?",
            Integer.class,
            event.deviceId()
        );
    }

    private String status(MeasurementsAcceptedEvent event) {
        return jdbc.queryForObject(
            "select status from variable_rule_evaluations where event_id=?",
            String.class,
            event.eventId()
        );
    }

    private AlertRuleSnapshot rule(MeasurementsAcceptedEvent event) {
        return new AlertRuleSnapshot(
            UUID.randomUUID(),
            AlertRuleType.THRESHOLD,
            true,
            "var_example",
            AlertRuleConditionType.ABOVE_THRESHOLD,
            BigDecimal.valueOf(8),
            null,
            null,
            AlertSeverity.WARNING,
            900,
            900,
            1,
            "C",
            Map.of(
                "variable",
                Map.of(
                    "variableId",
                    event.measurements().getFirst().variableId(),
                    "dataSourceId",
                    event.dataSourceId(),
                    "unit",
                    "C",
                    "maxLiveAgeSeconds",
                    600
                )
            ),
            null
        );
    }

    private MeasurementsAcceptedEvent event(Instant at, MeasurementEligibility eligibility) {
        return new MeasurementsAcceptedEvent(
            UUID.randomUUID(),
            "v1",
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            "source",
            at,
            Instant.now(),
            null,
            eligibility,
            List.of(
                new MeasurementsAcceptedEvent.Measurement(
                    UUID.randomUUID(),
                    1,
                    "chamber",
                    VariableOrigin.DERIVED,
                    9,
                    "C",
                    "OK",
                    UUID.randomUUID()
                )
            ),
            Instant.now(),
            "telemetry-service"
        );
    }
}
