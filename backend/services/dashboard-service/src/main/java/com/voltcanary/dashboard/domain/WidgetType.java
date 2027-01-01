package com.voltcanary.dashboard.domain;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Registered widgets. A saved definition may still name a type that this release does not know. */
public enum WidgetType {
    CONFIGURED_RECORDS("configured-records"),
    RULE_WINDOW_RESULT("rule-window-result"),
    VEHICLE_VALUE("vehicle-value"),
    VEHICLE_TIMELINE("vehicle-timeline"),
    VEHICLE_MAP("vehicle-map"),
    FLEET_COUNT("fleet-count"),
    LATEST_VALUE("latest-value"),
    TIME_SERIES("time-series"),
    METRIC_SUMMARY("metric-summary"),
    INCIDENT_LIST("incident-list"),
    MAINTENANCE_AGENDA("maintenance-agenda"),
    RISK_LIST("risk-list"),
    QUALITY_AND_FRESHNESS("quality-and-freshness"),
    LOCATION_MATRIX("location-matrix"),
    PREDICTION_EVIDENCE("prediction-evidence"),
    CONTEXT_NOTE("context-note"),
    ENERGY_PERIOD("energy-period"),
    PEAK_AND_RANKING("peak-and-ranking"),
    ESTIMATED_COST("estimated-cost"),
    UPTIME_OR_CYCLE("uptime-or-cycle"),
    UNREGISTERED("unregistered");

    private static final Map<String, WidgetType> BY_WIRE_VALUE = Arrays.stream(values()).collect(
        Collectors.toUnmodifiableMap(WidgetType::wireValue, Function.identity())
    );
    private static final Set<WidgetType> POSITIONS = EnumSet.of(
        VEHICLE_VALUE,
        VEHICLE_TIMELINE,
        VEHICLE_MAP
    );
    private static final Set<WidgetType> REGISTERED_METRICS = EnumSet.of(
        LATEST_VALUE,
        TIME_SERIES,
        METRIC_SUMMARY
    );
    private static final Set<WidgetType> CONFIGURED_EVIDENCE = EnumSet.of(
        CONFIGURED_RECORDS,
        RULE_WINDOW_RESULT
    );

    private final String wireValue;

    WidgetType(String wireValue) {
        this.wireValue = wireValue;
    }

    public static WidgetType of(String wireValue) {
        return wireValue == null
            ? UNREGISTERED
            : BY_WIRE_VALUE.getOrDefault(wireValue, UNREGISTERED);
    }

    public String wireValue() {
        return wireValue;
    }

    /** Backed by the authorized source-bound position evidence. */
    public boolean showsPositions() {
        return POSITIONS.contains(this);
    }

    /** Shows one or more metrics of the telemetry registry. */
    public boolean showsRegisteredMetric() {
        return REGISTERED_METRICS.contains(this);
    }

    /** Shows a table or a rule result that its owner has already configured. */
    public boolean showsConfiguredEvidence() {
        return CONFIGURED_EVIDENCE.contains(this);
    }
}
