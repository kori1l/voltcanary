package com.voltcanary.alert.service;

import com.voltcanary.alert.config.AlertEscalationProperties;
import com.voltcanary.common.events.alert.AlertSeverity;
import com.voltcanary.common.web.SchedulerLockService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
public class AlertEscalationService {

    private static final String LOCK_NAME = "alert.escalation-scan";
    private static final Duration LOCK_LEASE = Duration.ofMinutes(5);
    private final AlertEscalationProperties properties;
    private final SchedulerLockService schedulerLockService;
    private final AlertEscalationWrites writes;
    private final Clock clock;

    @Scheduled(
        initialDelayString = "${app.alert.escalation.initial-delay-ms:60000}",
        fixedDelayString = "${app.alert.escalation.scan-interval-ms:60000}"
    )
    public void scheduledEscalationScan() {
        if (!properties.isEnabled()) {
            return;
        }
        try {
            if (!schedulerLockService.acquire(LOCK_NAME, LOCK_LEASE)) {
                return;
            }
            try {
                escalateDueAlerts(clock.instant());
            } finally {
                schedulerLockService.release(LOCK_NAME);
            }
        } catch (DataAccessException exception) {
            log.warn(
                "alertEscalationScanFailed reasonCode={}",
                exception.getClass().getSimpleName()
            );
        }
    }

    public int escalateDueAlerts(Instant now) {
        if (!properties.isEnabled()) {
            return 0;
        }
        return (
            escalate(AlertSeverity.WARNING, properties.getWarningAfter(), now) +
            escalate(AlertSeverity.HIGH, properties.getHighAfter(), now) +
            escalate(AlertSeverity.CRITICAL, properties.getCriticalAfter(), now)
        );
    }

    /** An escalated alert leaves the result of the next query, so the pages reach every alert. */
    private int escalate(AlertSeverity severity, Duration threshold, Instant now) {
        int escalated = 0;
        AlertEscalationWrites.Page page;
        do {
            page = writes.escalatePage(severity, threshold, now);
            escalated += page.escalated();
        } while (page.more());
        return escalated;
    }
}
