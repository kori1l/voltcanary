package com.voltcanary.alert.domain;

/** Which incidents a dashboard list shows. */
public enum IncidentMode {
    ACTIVE("CURRENT_STATUS_AT_OWNER_READ"),
    CREATED("CREATED_IN_HALF_OPEN_INTERVAL");

    private final String listTimeBasis;

    IncidentMode(String listTimeBasis) {
        this.listTimeBasis = listTimeBasis;
    }

    /** Tells the reader of the answer which time the list depends on. */
    public String listTimeBasis() {
        return listTimeBasis;
    }

    /** The dashboard leaves the mode out for a panel that only counts. */
    public static IncidentMode parse(String wireValue) {
        return wireValue == null ? ACTIVE : valueOf(wireValue);
    }
}
