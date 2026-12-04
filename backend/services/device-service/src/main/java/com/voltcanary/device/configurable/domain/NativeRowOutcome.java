package com.voltcanary.device.configurable.domain;

import com.voltcanary.common.business.nativeops.NativeReviewStatus;

/** Failure outcomes that may be recorded after dispatch; success requires the actual mutation receipt. */
public enum NativeRowOutcome {
    UNKNOWN(NativeReviewStatus.UNKNOWN),
    FAILED(NativeReviewStatus.FAILED);

    private final NativeReviewStatus status;

    NativeRowOutcome(NativeReviewStatus status) {
        this.status = status;
    }

    public NativeReviewStatus status() {
        return status;
    }
}
