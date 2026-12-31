package com.voltcanary.analytics.variable;

import com.voltcanary.analytics.domain.Anomaly;
import com.voltcanary.analytics.domain.FindingStatus;
import com.voltcanary.analytics.producer.AnalyticsOutboxService;
import com.voltcanary.analytics.repository.AnomalyRepository;
import com.voltcanary.analytics.service.MaintenanceWindowProjectionService;
import com.voltcanary.common.events.analytics.VariableRuleEvidence;
import com.voltcanary.common.events.telemetry.MeasurementsAcceptedEvent;
import com.voltcanary.common.web.JdbcDeviceFence;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Decides and stores rule results under the device fence. No network I/O. */
@Service
@RequiredArgsConstructor
public class VariableRuleResults {

    private static final String ANOMALY_TYPE = "VARIABLE_THRESHOLD";
    private static final String ACCEPTED_QUALITY = "OK";
    private static final long MAX_LIVE_AGE_SECONDS = Duration.ofDays(1).toSeconds();

    private final JdbcDeviceFence fence;
    private final VariableRuleStateRepository states;
    private final MaintenanceWindowProjectionService maintenance;
    private final AnomalyRepository anomalies;
    private final AnalyticsOutboxService outbox;
    private final Clock clock;

    /** False for a deleted device. Its rules are then not read at all. */
    @Transactional
    public boolean accepts(UUID deviceId) {
        return fence.writable(deviceId);
    }

    /** The device can be deleted while the rules are read, so the fence is checked again. */
    @Transactional
    public void record(MeasurementsAcceptedEvent event, List<VariableRule> rules) {
        if (!fence.writable(event.deviceId())) {
            return;
        }
        for (var rule : rules) {
            for (var measurement : event.measurements()) {
                if (rule.selector().variableId().equals(measurement.variableId())) {
                    record(event, rule, measurement);
                }
            }
        }
    }

    private void record(
        MeasurementsAcceptedEvent event,
        VariableRule rule,
        MeasurementsAcceptedEvent.Measurement measurement
    ) {
        Instant lastMatchedAt = states.lock(rule.rule().id(), event.dataSourceId());
        UUID evaluation = UUID.nameUUIDFromBytes(
            (event.eventId() + ":" + rule.rule().id() + ":" + rule.rule().version()).getBytes(
                StandardCharsets.UTF_8
            )
        );
        if (states.evaluated(evaluation)) {
            return;
        }
        Instant now = clock.instant();
        var outcome = outcome(event, rule, measurement, lastMatchedAt, now);
        if (outcome == VariableRuleOutcome.MATCHED) {
            var anomaly = anomaly(evaluation, event, rule, measurement, now);
            anomalies.save(anomaly);
            outbox.enqueueVariableAnomaly(anomaly, evidence(event, rule, measurement));
            states.matched(rule.rule().id(), event.dataSourceId(), event.recordedAt());
        }
        states.save(evaluation, event, rule.rule(), measurement, outcome, now);
    }

    private VariableRuleOutcome outcome(
        MeasurementsAcceptedEvent event,
        VariableRule rule,
        MeasurementsAcceptedEvent.Measurement measurement,
        Instant lastMatchedAt,
        Instant now
    ) {
        var selector = rule.selector();
        if (
            selector.maxLiveAgeSeconds() < 1 ||
            selector.maxLiveAgeSeconds() > MAX_LIVE_AGE_SECONDS ||
            rule.rule().threshold() == null ||
            !selector.unit().equals(measurement.unit()) ||
            !ACCEPTED_QUALITY.equals(measurement.quality()) ||
            !Double.isFinite(measurement.value())
        ) {
            return VariableRuleOutcome.INVALID;
        }
        if (event.recordedAt().isBefore(now.minusSeconds(selector.maxLiveAgeSeconds()))) {
            return VariableRuleOutcome.STALE;
        }
        if (maintenance.excludesAnalyticsAt(event.deviceId(), event.recordedAt())) {
            return VariableRuleOutcome.MAINTENANCE;
        }
        int quietSeconds = Math.max(rule.cooldownSeconds(), rule.deduplicationWindowSeconds());
        if (
            lastMatchedAt != null &&
            !lastMatchedAt.isBefore(event.recordedAt().minusSeconds(quietSeconds))
        ) {
            return VariableRuleOutcome.COOLDOWN;
        }
        return VariableRulePredicate.matches(
            rule.rule().conditionType(),
            measurement.value(),
            rule.rule().threshold().doubleValue()
        )
            ? VariableRuleOutcome.MATCHED
            : VariableRuleOutcome.NO_MATCH;
    }

    private static Anomaly anomaly(
        UUID id,
        MeasurementsAcceptedEvent event,
        VariableRule variableRule,
        MeasurementsAcceptedEvent.Measurement measurement,
        Instant now
    ) {
        var rule = variableRule.rule();
        var anomaly = new Anomaly();
        anomaly.setId(id);
        anomaly.setDeviceId(event.deviceId());
        anomaly.setAccountId(event.accountId());
        anomaly.setRuleId(rule.id().toString());
        anomaly.setRuleVersion(Integer.toString(rule.version()));
        anomaly.setType(ANOMALY_TYPE);
        anomaly.setSeverity(rule.severity().name());
        anomaly.setScore(1);
        anomaly.setDescription(
            measurement.key() +
                " = " +
                measurement.value() +
                " " +
                measurement.unit() +
                " (" +
                rule.conditionType() +
                " " +
                rule.threshold() +
                ")"
        );
        anomaly.setWindowStart(event.recordedAt());
        anomaly.setWindowEnd(event.recordedAt().plusMillis(1));
        anomaly.setInputHash(id.toString());
        anomaly.setStatus(FindingStatus.ACTIVE);
        anomaly.setDetectedAt(now);
        return anomaly;
    }

    private static VariableRuleEvidence evidence(
        MeasurementsAcceptedEvent event,
        VariableRule rule,
        MeasurementsAcceptedEvent.Measurement measurement
    ) {
        return new VariableRuleEvidence(
            measurement.variableId(),
            measurement.revision(),
            event.dataSourceId(),
            event.sourceEventId(),
            measurement.lineageId(),
            rule.rule().version(),
            measurement.value(),
            measurement.unit(),
            rule.selector().maxLiveAgeSeconds(),
            rule.cooldownSeconds(),
            rule.deduplicationWindowSeconds()
        );
    }
}
