package com.voltcanary.analytics.variable;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.analytics.dto.AlertRuleSnapshot;
import com.voltcanary.analytics.service.AlertRuleClient;
import com.voltcanary.common.events.telemetry.MeasurementEligibility;
import com.voltcanary.common.events.telemetry.MeasurementsAcceptedEvent;
import com.voltcanary.common.events.telemetry.VariableRuleSelector;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Applies variable rules to accepted measurements. Rules and variables come from other services, so
 * they are read before {@link VariableRuleResults} opens its transaction.
 */
@Service
@RequiredArgsConstructor
public class VariableRuleEvaluation {

    static final String VARIABLE_CONFIG_KEY = "variable";

    private final AlertRuleClient rules;
    private final VariableRuleTelemetry telemetry;
    private final VariableRuleResults results;
    private final ObjectMapper mapper;

    public void evaluate(MeasurementsAcceptedEvent event) {
        if (!results.accepts(event.deviceId())) {
            return;
        }
        if (event.eligibility() != MeasurementEligibility.LIVE) {
            return;
        }
        requireComplete(event);
        List<VariableRule> candidates = rules
            .effectiveRulesStrict(event.deviceId())
            .stream()
            .map(this::variableRule)
            .filter(Objects::nonNull)
            .filter(rule -> rule.selector().dataSourceId().equals(event.dataSourceId()))
            .toList();
        if (candidates.isEmpty()) {
            return;
        }
        var variables = telemetry.variables(event.deviceId());
        List<VariableRule> active = candidates
            .stream()
            .filter(rule -> variables.active(rule.selector()))
            .toList();
        if (!active.isEmpty()) {
            results.record(event, active);
        }
    }

    private static void requireComplete(MeasurementsAcceptedEvent event) {
        if (
            event.measurements() == null ||
            event.measurements().size() > MeasurementsAcceptedEvent.MAX_MEASUREMENTS ||
            event.recordedAt() == null ||
            event.accountId() == null ||
            event.deviceId() == null ||
            event.dataSourceId() == null ||
            event.eventId() == null ||
            event.sourceEventId() == null
        ) {
            throw new IllegalArgumentException("Invalid variable measurement event");
        }
    }

    private VariableRule variableRule(AlertRuleSnapshot rule) {
        if (
            !rule.enabled() ||
            rule.config() == null ||
            !rule.config().containsKey(VARIABLE_CONFIG_KEY)
        ) {
            return null;
        }
        var selector = mapper.convertValue(
            rule.config().get(VARIABLE_CONFIG_KEY),
            VariableRuleSelector.class
        );
        return selector == null || selector.variableId() == null || selector.dataSourceId() == null
            ? null
            : new VariableRule(rule, selector);
    }
}
