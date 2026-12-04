package com.voltcanary.alert.domain;

import com.voltcanary.common.events.alert.AlertRuleType;
import java.util.Locale;

public enum AlertRuleTypeFilter {
    ALL(null),
    POWER_SPIKE(AlertRuleType.POWER_SPIKE),
    CONSUMPTION_GROWTH(AlertRuleType.CONSUMPTION_GROWTH),
    LONG_CYCLE(AlertRuleType.LONG_CYCLE),
    OFFLINE(AlertRuleType.OFFLINE),
    THRESHOLD(AlertRuleType.THRESHOLD),
    CUSTOM(AlertRuleType.CUSTOM);

    private final AlertRuleType selected;

    AlertRuleTypeFilter(AlertRuleType selected) {
        this.selected = selected;
    }

    public AlertRuleType selected() {
        return selected;
    }

    public static AlertRuleTypeFilter parse(String value) {
        return value == null || value.isBlank()
            ? ALL
            : valueOf(value.trim().toUpperCase(Locale.ROOT));
    }
}
