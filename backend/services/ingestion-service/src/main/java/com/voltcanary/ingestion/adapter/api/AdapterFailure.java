package com.voltcanary.ingestion.adapter.api;

/** Only the code may cross the connector health boundary. */
public final class AdapterFailure extends IllegalStateException {

    public enum Code {
        ACCESS_DENIED,
        ADDRESS_NOT_ALLOWED,
        TIMEOUT,
        INVALID_CONFIGURATION_OR_DATA,
        ENDPOINT_REJECTED,
        RESPONSE_TOO_LARGE,
        SUBSCRIPTION_LOST,
        OPERATION_FAILED,
    }

    private final Code code;

    public AdapterFailure(Code code, Throwable cause) {
        super(code.name(), cause);
        this.code = code;
    }

    public static Code classify(RuntimeException failure) {
        if (failure instanceof AdapterFailure known) {
            return known.code;
        }
        if (failure instanceof IllegalArgumentException) {
            return Code.INVALID_CONFIGURATION_OR_DATA;
        }
        if (failure instanceof SecurityException) {
            return Code.ACCESS_DENIED;
        }
        return Code.OPERATION_FAILED;
    }
}
