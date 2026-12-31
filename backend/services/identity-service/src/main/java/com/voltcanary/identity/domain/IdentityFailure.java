package com.voltcanary.identity.domain;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.business.failure.FailureCode;
import com.voltcanary.common.business.failure.FailureKind;

/** Expected failures of this service that have no exception class of their own. */
public enum IdentityFailure implements FailureCode {
    DEVICE_LIFECYCLE_REQUEST_INVALID(FailureKind.INVALID_REQUEST),
    DEVICE_LIFECYCLE_UNAVAILABLE(FailureKind.UNAVAILABLE),
    INVALID_PAGE(FailureKind.INVALID_REQUEST),
    RECOVERY_ENCRYPTION_UNAVAILABLE(FailureKind.UNAVAILABLE),
    RECOVERY_MAIL_UNAVAILABLE(FailureKind.UNAVAILABLE),
    WORKSPACE_ACCESS_DENIED(FailureKind.FORBIDDEN),
    WORKSPACE_INPUT_INVALID(FailureKind.UNPROCESSABLE),
    WORKSPACE_LIMIT_REACHED(FailureKind.UNPROCESSABLE),
    WORKSPACE_MEMBER_NOT_FOUND(FailureKind.NOT_FOUND),
    WORKSPACE_NOT_FOUND(FailureKind.NOT_FOUND),
    WORKSPACE_OWNER_CONFLICT(FailureKind.CONFLICT);

    private final FailureKind kind;

    IdentityFailure(FailureKind kind) {
        this.kind = kind;
    }

    @Override
    public FailureKind kind() {
        return kind;
    }

    /** @param diagnostic English text without private data; this service returns it to the client */
    public ApplicationFailure because(String diagnostic) {
        return because(diagnostic, null);
    }

    public ApplicationFailure because(String diagnostic, Throwable cause) {
        return new ApplicationFailure(this, diagnostic, cause);
    }
}
