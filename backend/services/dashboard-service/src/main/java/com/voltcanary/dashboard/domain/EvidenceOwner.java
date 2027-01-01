package com.voltcanary.dashboard.domain;

import java.util.EnumSet;
import java.util.Set;

/** Reads that can supply a panel. The wire value is the key of the read in the panel sources. */
public enum EvidenceOwner {
    POSITIONS("positions"),
    TELEMETRY("telemetry"),
    ENERGY("energy"),
    ENERGY_VALIDATION("energy-validation"),
    ANALYTICS("analytics"),
    INCIDENTS("incidents"),
    MAINTENANCE("maintenance"),
    COST("cost"),
    OPERATIONS("operations"),
    CONFIGURED("configured");

    private static final Set<EvidenceOwner> PAGED = EnumSet.of(INCIDENTS, MAINTENANCE);
    private static final Set<EvidenceOwner> METERED = EnumSet.of(
        ENERGY,
        ENERGY_VALIDATION,
        COST,
        OPERATIONS
    );

    private final String wireValue;

    EvidenceOwner(String wireValue) {
        this.wireValue = wireValue;
    }

    public String wireValue() {
        return wireValue;
    }

    /** The owner returns one page of records. */
    public boolean paged() {
        return PAGED.contains(this);
    }

    /** The answer depends on the confirmation that the physical meters are independent. */
    public boolean metered() {
        return METERED.contains(this);
    }
}
