package com.voltcanary.dashboard.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Value shape admitted by an owned widget setting. */
public enum WidgetSettingType {
    BOOLEAN,
    AUTO_BOOLEAN,
    TEXT,
    SELECT,
    FIELD_SET;

    @JsonCreator
    public static WidgetSettingType fromWire(String value) {
        return valueOf(value);
    }
}
