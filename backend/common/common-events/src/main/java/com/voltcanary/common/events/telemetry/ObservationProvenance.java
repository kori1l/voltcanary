package com.voltcanary.common.events.telemetry;

import java.util.Objects;
import java.util.UUID;

public record ObservationProvenance(
    UUID dataSourceId,
    long configVersion,
    ObservationClock clock,
    boolean historicalImport
) {
    public ObservationProvenance {
        Objects.requireNonNull(dataSourceId);
        Objects.requireNonNull(clock);
    }
}
