package com.voltcanary.common.business.dashboard;

import java.util.Arrays;

/** Provenance of an owner's measurement interval; not the widget's effective threshold. */
public enum DashboardCadenceSource {
    SOURCE_CONFIGURATION("source_configuration"),
    DASHBOARD_DEFAULT("dashboard_default");

    private final String wireValue;

    DashboardCadenceSource(String wireValue) {
        this.wireValue = wireValue;
    }

    public String wireValue() {
        return wireValue;
    }

    public static DashboardCadenceSource fromWire(String value) {
        return Arrays.stream(values())
            .filter(source -> source.wireValue.equals(value))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException("Unknown cadence source: " + value));
    }
}
