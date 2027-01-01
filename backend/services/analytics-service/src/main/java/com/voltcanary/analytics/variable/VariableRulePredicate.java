package com.voltcanary.analytics.variable;

import com.voltcanary.common.events.alert.AlertRuleConditionType;

public final class VariableRulePredicate {

    private VariableRulePredicate() {}

    public static boolean matches(
        AlertRuleConditionType condition,
        double value,
        double threshold
    ) {
        if (!Double.isFinite(value) || !Double.isFinite(threshold)) {
            return false;
        }
        return switch (condition) {
            case ABOVE_THRESHOLD -> value > threshold;
            case BELOW_THRESHOLD -> value < threshold;
            default -> throw new IllegalArgumentException("Unsupported variable condition");
        };
    }
}
