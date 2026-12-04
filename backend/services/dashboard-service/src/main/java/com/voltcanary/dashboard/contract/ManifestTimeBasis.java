package com.voltcanary.dashboard.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Time interpretation advertised by a widget manifest, not a comparison interval. */
public enum ManifestTimeBasis {
    LIVE,
    WINDOW,
    SNAPSHOT,
    SNAPSHOT_AND_INTERVAL,
    INTERVAL,
    SNAPSHOT_OR_CREATED_INTERVAL,
    EXPLICIT_INTERVAL,
    COLUMN_TIME_BASIS,
    NONE,
    CONFIRMED_INTERVAL;

    @JsonCreator
    public static ManifestTimeBasis fromWire(String value) {
        return valueOf(value);
    }
}
