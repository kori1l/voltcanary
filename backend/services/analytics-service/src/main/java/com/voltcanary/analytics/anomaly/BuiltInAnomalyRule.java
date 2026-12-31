package com.voltcanary.analytics.anomaly;

import java.util.Arrays;
import java.util.Optional;

/** Rules that the service evaluates itself. Anomalies of user rules carry other types. */
public enum BuiltInAnomalyRule {
    POWER_SPIKE,
    CONSUMPTION_GROWTH,
    LONG_CYCLE;

    public static Optional<BuiltInAnomalyRule> of(String anomalyType) {
        return Arrays.stream(values())
            .filter(rule -> rule.name().equals(anomalyType))
            .findFirst();
    }
}
