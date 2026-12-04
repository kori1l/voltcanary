package com.voltcanary.dashboard.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Editor section owning a setting; independent of its display group. */
public enum WidgetSettingSection {
    GENERAL,
    APPEARANCE;

    @JsonCreator
    public static WidgetSettingSection fromWire(String value) {
        return valueOf(value);
    }
}
