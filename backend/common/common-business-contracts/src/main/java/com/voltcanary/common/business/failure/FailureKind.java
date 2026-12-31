package com.voltcanary.common.business.failure;

/** What went wrong for the caller. Transports translate it, for example into an HTTP status. */
public enum FailureKind {
    INVALID_REQUEST,
    UNAUTHENTICATED,
    FORBIDDEN,
    NOT_FOUND,
    CONFLICT,
    EXPIRED,
    TOO_LARGE,
    UNPROCESSABLE,
    PRECONDITION_REQUIRED,
    LIMIT_REACHED,
    INTERNAL,
    BAD_DEPENDENCY_RESPONSE,
    UNAVAILABLE,
}
