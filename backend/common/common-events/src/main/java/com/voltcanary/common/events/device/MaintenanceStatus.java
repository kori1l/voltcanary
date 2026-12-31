package com.voltcanary.common.events.device;

import com.fasterxml.jackson.annotation.JsonCreator;
import java.time.Instant;

/** Derived interval state, shared by maintenance windows and operations. */
public enum MaintenanceStatus {
    SCHEDULED,
    ACTIVE,
    FINISHED,
    CANCELLED;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static MaintenanceStatus fromWire(String value) {
        return valueOf(value);
    }

    public static MaintenanceStatus at(
        Instant start,
        Instant end,
        Instant cancelledAt,
        Instant now
    ) {
        if (cancelledAt != null) {
            return CANCELLED;
        }
        return now.isBefore(start) ? SCHEDULED : now.isBefore(end) ? ACTIVE : FINISHED;
    }
}
