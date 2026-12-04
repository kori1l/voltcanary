package com.voltcanary.device.configurable.domain;

/** Durable sharing audit/outbox events, independent of workspace membership audit actions. */
public enum NativeAccessEvent {
    NATIVE_ACCESS_GRANTED,
    NATIVE_ACCESS_REVOKED,
}
