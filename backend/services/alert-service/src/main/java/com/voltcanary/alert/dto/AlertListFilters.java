package com.voltcanary.alert.dto;

import com.voltcanary.alert.domain.AlertReadLimits;
import com.voltcanary.common.events.alert.AlertSeverity;
import com.voltcanary.common.events.alert.AlertStatus;
import java.time.Instant;
import java.util.UUID;

public record AlertListFilters(
    UUID deviceId,
    AlertStatus status,
    AlertSeverity severity,
    String alertType,
    String ruleId,
    Instant from,
    Instant to,
    Integer limit
) {
    public int normalizedLimit() {
        if (limit == null) {
            return AlertReadLimits.DEFAULT_LIST_LIMIT;
        }
        return Math.max(
            AlertReadLimits.MIN_RESULT_COUNT,
            Math.min(limit, AlertReadLimits.MAX_LIST_LIMIT)
        );
    }
}
