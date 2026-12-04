package com.voltcanary.common.business.position;

/** Measurement availability as known by the position owner; no adapter UNKNOWN state. */
public enum PositionFreshness {
    FRESH,
    STALE,
    NO_DATA,
}
