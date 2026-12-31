package com.voltcanary.simulator.domain;

import com.voltcanary.common.business.failure.FailureCode;
import com.voltcanary.common.business.failure.FailureKind;

/** Expected failures of the simulator service, one constant for each situation. */
public enum SimulationFailure implements FailureCode {
    CONFIG_NOT_FOUND(FailureKind.NOT_FOUND),
    DEVICE_NOT_FOUND(FailureKind.NOT_FOUND),
    RUN_NOT_FOUND(FailureKind.NOT_FOUND),
    RUNNING_SIMULATION_NOT_FOUND(FailureKind.NOT_FOUND),
    DEVICE_DELETED(FailureKind.EXPIRED),
    ALREADY_RUNNING(FailureKind.CONFLICT),

    CONFIG_INVALID(FailureKind.INVALID_REQUEST),
    CONFIG_DOES_NOT_MATCH_YAML(FailureKind.INVALID_REQUEST),
    PRESET_INCOMPATIBLE(FailureKind.INVALID_REQUEST),
    PROTOCOL_UNSUPPORTED(FailureKind.INVALID_REQUEST),
    RUN_PAGE_INVALID(FailureKind.INVALID_REQUEST),
    SOURCE_TOKEN_MISSING(FailureKind.INVALID_REQUEST),
    VEHICLE_SOURCE_INVALID(FailureKind.INVALID_REQUEST),

    VEHICLE_ACCESS_DENIED(FailureKind.FORBIDDEN),
    DEVICE_AUTHORITY_UNAVAILABLE(FailureKind.UNAVAILABLE);

    private final FailureKind kind;

    SimulationFailure(FailureKind kind) {
        this.kind = kind;
    }

    @Override
    public FailureKind kind() {
        return kind;
    }
}
