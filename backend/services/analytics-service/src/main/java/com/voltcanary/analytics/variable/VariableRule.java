package com.voltcanary.analytics.variable;

import com.voltcanary.analytics.dto.AlertRuleSnapshot;
import com.voltcanary.common.events.telemetry.VariableRuleSelector;

/** An alert rule together with the variable it watches. */
record VariableRule(AlertRuleSnapshot rule, VariableRuleSelector selector) {
    private static final int DEFAULT_COOLDOWN_SECONDS = 900;
    private static final int DEFAULT_DEDUPLICATION_WINDOW_SECONDS = 900;

    int cooldownSeconds() {
        return rule.cooldownSeconds() == null ? DEFAULT_COOLDOWN_SECONDS : rule.cooldownSeconds();
    }

    int deduplicationWindowSeconds() {
        return rule.deduplicationWindowSeconds() == null
            ? DEFAULT_DEDUPLICATION_WINDOW_SECONDS
            : rule.deduplicationWindowSeconds();
    }
}
