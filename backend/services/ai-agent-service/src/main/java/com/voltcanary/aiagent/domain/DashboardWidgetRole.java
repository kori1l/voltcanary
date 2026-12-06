package com.voltcanary.aiagent.domain;

import java.util.Set;

/** Semantic operation roles and compatible owner widget identifiers, not a complete widget catalogue. */
public enum DashboardWidgetRole {
    MAP(
        Set.of("vehicle-map"),
        DashboardOperationValues.Width.FULL,
        DashboardOperationLimits.MAP_HEIGHT_ROWS
    ),
    CURRENT(
        Set.of("vehicle-value", "latest-value"),
        DashboardOperationValues.Width.THIRD,
        DashboardOperationLimits.CURRENT_HEIGHT_ROWS
    ),
    HISTORY(
        Set.of("vehicle-timeline", "time-series"),
        DashboardOperationValues.Width.FULL,
        DashboardOperationLimits.HISTORY_HEIGHT_ROWS
    );

    private final Set<String> widgetTypes;
    private final DashboardOperationValues.Width width;
    private final int height;

    DashboardWidgetRole(Set<String> widgetTypes, DashboardOperationValues.Width width, int height) {
        this.widgetTypes = widgetTypes;
        this.width = width;
        this.height = height;
    }

    public boolean supports(Object widgetType) {
        return widgetType instanceof String type && widgetTypes.contains(type);
    }

    public DashboardOperationValues.Width defaultWidth() {
        return width;
    }

    public int defaultHeight() {
        return height;
    }
}
