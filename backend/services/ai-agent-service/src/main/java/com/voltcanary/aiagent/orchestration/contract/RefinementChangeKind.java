package com.voltcanary.aiagent.orchestration.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Categories of verified dashboard differences shown to the user. */
public enum RefinementChangeKind {
    DASHBOARD_RENAMED,
    DASHBOARD_PERIOD,
    WIDGET_ADDED,
    WIDGET_REMOVED,
    WIDGET_RENAMED,
    WIDGET_DATA,
    WIDGET_PERIOD,
    WIDGET_DISPLAY,
    WIDGET_TEXT,
    WIDGET_MOVED,
    WIDGET_RESIZED,
    /** Other widgets shifted to make room. */
    LAYOUT_REFLOWED;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static RefinementChangeKind fromWire(String value) {
        return valueOf(value);
    }
}
