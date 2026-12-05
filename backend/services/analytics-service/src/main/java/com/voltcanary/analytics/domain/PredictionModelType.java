package com.voltcanary.analytics.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Arrays;

/** Trace projection includes the explicit empty type when inference was unavailable. */
public enum PredictionModelType {
    NONE(null),
    BASELINE_HEURISTIC(MlRuntimeModelType.BASELINE_HEURISTIC),
    TRAINED_TABULAR_ANOMALY(MlRuntimeModelType.TRAINED_TABULAR_ANOMALY),
    TRAINED_FAILURE_PREDICTION(MlRuntimeModelType.TRAINED_FAILURE_PREDICTION);

    private final MlRuntimeModelType runtime;

    PredictionModelType(MlRuntimeModelType runtime) {
        this.runtime = runtime;
    }

    @JsonValue
    public String wireValue() {
        return runtime == null ? "" : runtime.wireValue();
    }

    @JsonCreator
    public static PredictionModelType fromWire(String value) {
        return Arrays.stream(values())
            .filter(type -> type.wireValue().equals(value))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException("Unsupported prediction model type"));
    }

    public static PredictionModelType fromRuntime(MlRuntimeModelType type) {
        return switch (type) {
            case BASELINE_HEURISTIC -> BASELINE_HEURISTIC;
            case TRAINED_TABULAR_ANOMALY -> TRAINED_TABULAR_ANOMALY;
            case TRAINED_FAILURE_PREDICTION -> TRAINED_FAILURE_PREDICTION;
        };
    }
}
