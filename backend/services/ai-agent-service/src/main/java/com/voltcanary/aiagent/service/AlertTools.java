package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.model.AgentAction;
import java.util.Map;
import lombok.RequiredArgsConstructor;

/** Every alert and alert rule action of the assistant. */
@RequiredArgsConstructor
public final class AlertTools {

    private final LegacyAlertOperations rules;
    private final AlertActions actions;
    private final AlertAnswers answers;
    private final AlertExplanation explanation;

    Map<String, Object> run(AgentAction action, String authorization, String idempotencyKey) {
        return switch (action.tool()) {
            case CREATE_ALERT_RULE -> rules.createAlertRule(action, authorization, idempotencyKey);
            case TEST_ALERT_RULE -> rules.testAlertRule(action, authorization);
            case UPDATE_ALERT_RULE -> actions.updateRule(action, authorization);
            case ACKNOWLEDGE_ALERT -> actions.acknowledge(action, authorization);
            case RESOLVE_ALERT -> actions.resolve(action, authorization);
            case LIST_ALERTS -> answers.alerts(action.parameters(), authorization);
            case LIST_ALERT_RULES -> answers.rules(action.parameters(), authorization);
            case EXPLAIN_ALERT -> explanation.read(action.parameters(), authorization);
            default -> throw new IllegalArgumentException("Not an alert action: " + action.tool());
        };
    }
}
