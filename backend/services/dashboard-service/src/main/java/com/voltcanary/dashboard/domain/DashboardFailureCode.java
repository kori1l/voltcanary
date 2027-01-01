package com.voltcanary.dashboard.domain;

import com.voltcanary.common.business.failure.FailureCode;
import com.voltcanary.common.business.failure.FailureKind;

/** The names are part of the error format that the console reads. */
public enum DashboardFailureCode implements FailureCode {
    ACTOR_INACTIVE(FailureKind.FORBIDDEN),
    CONFLICT(FailureKind.CONFLICT),
    DEPENDENCY_OWNER_UNAVAILABLE(FailureKind.UNAVAILABLE),
    DEPENDENCY_UNAVAILABLE(FailureKind.UNAVAILABLE),
    INVALID_READ_RESPONSE(FailureKind.UNAVAILABLE),
    LIMIT_EXCEEDED(FailureKind.UNPROCESSABLE),
    NOT_FOUND(FailureKind.NOT_FOUND),
    NO_ACCESS(FailureKind.FORBIDDEN),
    OWNERSHIP_UNAVAILABLE(FailureKind.UNAVAILABLE),
    PRECONDITION_REQUIRED(FailureKind.PRECONDITION_REQUIRED),
    QUOTA_EXCEEDED(FailureKind.UNPROCESSABLE),
    READ_TIMEOUT(FailureKind.UNAVAILABLE),
    SNAPSHOT_EXPIRED(FailureKind.EXPIRED),
    UNAUTHENTICATED(FailureKind.UNAUTHENTICATED),
    VALIDATION_ERROR(FailureKind.UNPROCESSABLE),
    /** Only the state of one panel; a request does not fail with it. */
    MEASURE_UNAVAILABLE(FailureKind.INTERNAL),
    /** Only the state of one panel; a request does not fail with it. */
    UNBOUND_RESOURCE(FailureKind.INTERNAL),
    /** Only the state of one panel; a request does not fail with it. */
    UNSUPPORTED_WIDGET(FailureKind.INTERNAL);

    private final FailureKind kind;

    DashboardFailureCode(FailureKind kind) {
        this.kind = kind;
    }

    @Override
    public FailureKind kind() {
        return kind;
    }
}
