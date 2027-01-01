package com.voltcanary.common.business.failure;

import java.util.Objects;

/** Expected failure of a service or domain operation. It does not know how it was called. */
public class ApplicationFailure extends RuntimeException {

    private final transient FailureCode code;

    /** @param diagnostic English text for logs and operators; must not contain private data */
    public ApplicationFailure(FailureCode code, String diagnostic) {
        this(code, diagnostic, null);
    }

    public ApplicationFailure(FailureCode code, String diagnostic, Throwable cause) {
        super(diagnostic, cause);
        this.code = Objects.requireNonNull(code);
    }

    public FailureCode code() {
        return code;
    }

    public FailureKind kind() {
        return code.kind();
    }
}
