package com.voltcanary.common.business.dashboard;

/** Admitted metadata selections; operator text is not a data choice. */
public enum DashboardDataFamily {
    REGISTERED_NUMERIC_METRIC,
    RECORDED_VEHICLE_FIELD,
    DOMAIN_EVIDENCE;

    public WidgetDataKind widgetKind() {
        return switch (this) {
            case REGISTERED_NUMERIC_METRIC -> WidgetDataKind.REGISTERED_NUMERIC_METRIC;
            case RECORDED_VEHICLE_FIELD -> WidgetDataKind.RECORDED_VEHICLE_FIELD;
            case DOMAIN_EVIDENCE -> WidgetDataKind.DOMAIN_EVIDENCE;
        };
    }
}
