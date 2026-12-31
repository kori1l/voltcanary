package com.voltcanary.device.configurable.domain;

/** Why a row version was copied to the history. */
public enum NativeHistoryCaptureKind {
    BASELINE,
    MUTATION,
    RETIREMENT,
}
