package com.voltcanary.ingestion.failure;

import com.voltcanary.common.business.failure.FailureCode;
import com.voltcanary.common.business.failure.FailureKind;

/** Expected failures of the ingestion service, one constant for each situation. */
public enum IngestionFailure implements FailureCode {
    BINDING_SCHEMA_UNAVAILABLE(FailureKind.UNAVAILABLE),
    BROKER_UNAVAILABLE(FailureKind.UNAVAILABLE),
    DELIVERY_IN_PROGRESS(FailureKind.UNAVAILABLE),
    DELIVERY_STATE_UNAVAILABLE(FailureKind.UNAVAILABLE),
    INVALID_READING(FailureKind.INVALID_REQUEST),
    PROCESSING_CONFIGURATION_UNAVAILABLE(FailureKind.UNAVAILABLE),
    RATE_LIMIT_EXCEEDED(FailureKind.LIMIT_REACHED),
    RATE_LIMIT_STORE_UNAVAILABLE(FailureKind.UNAVAILABLE),
    SOURCE_CONFIGURATION_CHANGED(FailureKind.CONFLICT),
    SOURCE_IDENTITY_MISMATCH(FailureKind.FORBIDDEN),
    SOURCE_INACTIVE(FailureKind.FORBIDDEN),
    SOURCE_POSITION_NOT_ALLOWED(FailureKind.INVALID_REQUEST),
    SOURCE_PROTOCOL_MISMATCH(FailureKind.INVALID_REQUEST),
    SOURCE_REGISTRY_UNAVAILABLE(FailureKind.UNAVAILABLE),
    SOURCE_TOKEN_INVALID(FailureKind.UNAUTHENTICATED),
    SOURCE_TOKEN_REQUIRED(FailureKind.UNAUTHENTICATED),
    SOURCE_UNKNOWN(FailureKind.NOT_FOUND),
    TOO_MANY_READINESS_SOURCES(FailureKind.INVALID_REQUEST);

    private final FailureKind kind;

    IngestionFailure(FailureKind kind) {
        this.kind = kind;
    }

    @Override
    public FailureKind kind() {
        return kind;
    }
}
