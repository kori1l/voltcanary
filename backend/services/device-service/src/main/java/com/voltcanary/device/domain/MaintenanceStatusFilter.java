package com.voltcanary.device.domain;

import com.voltcanary.common.events.device.MaintenanceStatus;
import java.util.Locale;

public enum MaintenanceStatusFilter {
    ALL(null),
    SCHEDULED(MaintenanceStatus.SCHEDULED),
    ACTIVE(MaintenanceStatus.ACTIVE),
    FINISHED(MaintenanceStatus.FINISHED),
    CANCELLED(MaintenanceStatus.CANCELLED);

    private final MaintenanceStatus selected;

    MaintenanceStatusFilter(MaintenanceStatus selected) {
        this.selected = selected;
    }

    public MaintenanceStatus selected() {
        return selected;
    }

    public static MaintenanceStatusFilter parse(String value) {
        return value == null || value.isBlank()
            ? ALL
            : valueOf(value.trim().toUpperCase(Locale.ROOT));
    }
}
