package com.voltcanary.analytics.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Arrays;

/** Runtime implementations supported by the ML service, independent of model family or status. */
public enum MlRuntimeModelType {
    BASELINE_HEURISTIC("baseline_heuristic"),
    TRAINED_TABULAR_ANOMALY("trained_tabular_anomaly"),
    TRAINED_FAILURE_PREDICTION("trained_failure_prediction");

    private final String wireValue;

    MlRuntimeModelType(String wireValue) {
        this.wireValue = wireValue;
    }

    @JsonValue
    public String wireValue() {
        return wireValue;
    }

    @JsonCreator
    public static MlRuntimeModelType fromWire(String value) {
        return Arrays.stream(values())
            .filter(type -> type.wireValue.equals(value))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException("Unsupported runtime model type"));
    }

    public static MlRuntimeModelType fromFamily(MlModelFamily family) {
        return switch (family) {
            case FAILURE_PREDICTION -> TRAINED_FAILURE_PREDICTION;
            case ANOMALY_DETECTION, DEGRADATION_SCORING, FORECASTING -> TRAINED_TABULAR_ANOMALY;
        };
    }
}
