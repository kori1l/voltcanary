package com.voltcanary.common.business.dashboard;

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
        if (value == null) throw new IllegalArgumentException("Widget setting type is required");
        return valueOf(value);
    }
}
