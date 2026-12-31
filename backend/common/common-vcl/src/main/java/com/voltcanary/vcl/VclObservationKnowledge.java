package com.voltcanary.vcl;

/** Supplied field-value knowledge, never upstream coverage or runtime readiness. */
public enum VclObservationKnowledge {
    KNOWN,
    UNKNOWN;

    public static VclObservationKnowledge fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Observation knowledge is required");
        }
        return valueOf(value);
    }
}
