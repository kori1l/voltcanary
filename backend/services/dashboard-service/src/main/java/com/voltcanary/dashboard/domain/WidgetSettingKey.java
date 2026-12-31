package com.voltcanary.dashboard.domain;

/** Presentation settings of the catalogue. The wire value is the field name in a definition. */
public enum WidgetSettingKey {
    SHOW_TITLE("showTitle"),
    SHOW_DETAILS("showDetails"),
    SHOW_LEGEND("showLegend"),
    SHOW_AXES("showAxes"),
    SHOW_CALCULATION("showCalculation"),
    SHOW_COMPARISON("showComparison"),
    COMPACT("compact"),
    FOLLOW("follow"),
    SHOW_MAP_DETAILS("showMapDetails"),
    SHOW_MAP_NOTICES("showMapNotices"),
    MAP_FIELDS("mapFields"),
    TRUE_LABEL("trueLabel"),
    FALSE_LABEL("falseLabel"),
    SHOW_RECORD_TIME("showRecordTime"),
    SHOW_MAINTENANCE_FLAGS("showMaintenanceFlags"),
    COMPACT_OPERATIONS("compactOperations"),
    PREDICTION_SORT("predictionSort"),
    SHOW_PREDICTION_MODEL("showPredictionModel"),
    SHOW_PREDICTION_TIME("showPredictionTime");

    private final String wireValue;

    WidgetSettingKey(String wireValue) {
        this.wireValue = wireValue;
    }

    public String wireValue() {
        return wireValue;
    }
}
