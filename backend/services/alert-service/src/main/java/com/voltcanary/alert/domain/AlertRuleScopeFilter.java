package com.voltcanary.alert.domain;

import com.voltcanary.common.events.alert.AlertRuleScopeType;
import java.util.Locale;

public enum AlertRuleScopeFilter {
    ALL(null),
    FLEET(AlertRuleScopeType.FLEET),
    LOCATION(AlertRuleScopeType.LOCATION),
    DEVICE_TYPE(AlertRuleScopeType.DEVICE_TYPE),
    DEVICE(AlertRuleScopeType.DEVICE);

    private final AlertRuleScopeType selected;

    AlertRuleScopeFilter(AlertRuleScopeType selected) {
        this.selected = selected;
    }

    public AlertRuleScopeType selected() {
        return selected;
    }

    public static AlertRuleScopeFilter parse(String value) {
        return value == null || value.isBlank()
            ? ALL
            : valueOf(value.trim().toUpperCase(Locale.ROOT));
    }
}
