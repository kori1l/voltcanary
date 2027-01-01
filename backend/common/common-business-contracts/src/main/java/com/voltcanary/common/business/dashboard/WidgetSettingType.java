package com.voltcanary.common.business.dashboard;

/** Value shape admitted by an owned widget setting. */
public enum WidgetSettingType {
    BOOLEAN,
    AUTO_BOOLEAN,
    TEXT,
    SELECT,
    FIELD_SET;

    public static WidgetSettingType fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Widget setting type is required");
        }
        return valueOf(value);
    }
}
