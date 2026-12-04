package com.voltcanary.common.business.nativeops;

/** Shared native review lifecycle. Each operation retains its own transition constraints. */
public enum NativeReviewStatus {
    RESERVED,
    PREPARED,
    APPLYING,
    UNKNOWN,
    SUCCEEDED,
    FAILED,
    EXPIRED,
    CANCELLED,
}
