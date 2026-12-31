package com.voltcanary.analytics.variable;

/** Result of one rule for one measurement, kept for every evaluation. */
public enum VariableRuleOutcome {
    MATCHED,
    NO_MATCH,
    INVALID,
    STALE,
    MAINTENANCE,
    COOLDOWN,
}
