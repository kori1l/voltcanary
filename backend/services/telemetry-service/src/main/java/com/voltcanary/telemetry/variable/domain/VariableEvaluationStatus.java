package com.voltcanary.telemetry.variable.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum VariableEvaluationStatus {
    OK,
    INVALID_CONTRACT,
    MISSING_INPUT,
    INVALID_INPUT,
    INPUT_OUT_OF_RANGE,
    OUTPUT_OUT_OF_RANGE,
    UNIT_MISMATCH,
    EXPRESSION_LIMIT,
    INVALID_INPUT_NODE,
    INVALID_CONSTANT,
    INVALID_CONVERSION,
    UNSUPPORTED_CONVERSION,
    INVALID_BINARY_NODE,
    DIVISION_BY_ZERO,
    UNSUPPORTED_OPERATION,
    NONFINITE_OUTPUT,
    UNSUPPORTED_UNIT_COMBINATION;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static VariableEvaluationStatus fromWire(String value) {
        return valueOf(value);
    }
}
