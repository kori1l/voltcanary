package com.voltcanary.aiagent.service;

import com.voltcanary.common.events.alert.AlertStatus;
import java.util.List;

/** Which alerts a question is about. Current alerts still need somebody's attention. */
enum AlertSelection {
    CURRENT(AlertStatus.OPEN, AlertStatus.ACKNOWLEDGED),
    OPEN(AlertStatus.OPEN),
    ACKNOWLEDGED(AlertStatus.ACKNOWLEDGED),
    RESOLVED(AlertStatus.RESOLVED),
    ALL(AlertStatus.values());

    private final List<AlertStatus> statuses;

    AlertSelection(AlertStatus... statuses) {
        this.statuses = List.of(statuses);
    }

    List<AlertStatus> statuses() {
        return statuses;
    }
}
