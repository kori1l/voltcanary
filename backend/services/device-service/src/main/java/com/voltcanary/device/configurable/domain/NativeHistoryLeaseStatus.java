package com.voltcanary.device.configurable.domain;

/** Derived from the release and expiry times; the state itself is not stored. */
public enum NativeHistoryLeaseStatus {
    ACTIVE,
    RELEASED,
    EXPIRED,
}
