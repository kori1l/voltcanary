package com.voltcanary.alert.dto;

import com.voltcanary.common.events.alert.AlertSeverity;
import com.voltcanary.common.events.alert.AlertStatus;
import java.time.Instant;
import java.util.UUID;

/** The optional query parameters that every list of alerts accepts. */
public record AlertFilterQuery(
    UUID deviceId,
    AlertStatus status,
    AlertSeverity severity,
    String alertType,
    String ruleId,
    Instant from,
    Instant to
) {
    public AlertListFilters filters(Integer limit) {
        return new AlertListFilters(deviceId, status, severity, alertType, ruleId, from, to, limit);
    }
}
