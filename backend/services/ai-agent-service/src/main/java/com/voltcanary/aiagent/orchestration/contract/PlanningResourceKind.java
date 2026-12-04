package com.voltcanary.aiagent.orchestration.contract;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Arrays;

/** Resource identity vocabulary shared by reviewed plans and confirmed outputs. */
public enum PlanningResourceKind {
    DEVICE("device"),
    LOCATION("location"),
    ALERT("alert"),
    RULE("rule"),
    TYPE("type"),
    TEMPLATE("template"),
    METRIC("metric"),
    WIDGET_DESCRIPTOR("widget-descriptor"),
    DASHBOARD_DATA("dashboard-data"),
    SOURCE("source"),
    DASHBOARD("dashboard"),
    DATASET("dataset"),
    NATIVE_REVIEW("native-review");

    private final String wireValue;

    PlanningResourceKind(String wireValue) {
        this.wireValue = wireValue;
    }

    @JsonValue
    public String wireValue() {
        return wireValue;
    }

    @JsonCreator
    public static PlanningResourceKind fromWire(String value) {
        return Arrays.stream(values())
            .filter(kind -> kind.wireValue.equals(value))
            .findFirst()
            .orElseThrow(() ->
                new IllegalArgumentException("Unknown planning resource kind: " + value)
            );
    }
}
