package com.voltcanary.alert.observability;

import com.voltcanary.alert.domain.AlertAnalyticsEventInboxStatus;
import com.voltcanary.alert.notification.domain.NotificationAttemptStatus;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.util.EnumSet;
import java.util.Set;
import java.util.function.DoubleSupplier;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

@Component
public class AlertOperationalMetrics {

    /** Zero would look like a healthy empty queue while the database cannot be read. */
    private static final double UNKNOWN = Double.NaN;
    private static final Duration STUCK_AFTER = Duration.ofMinutes(2);
    private static final Set<NotificationAttemptStatus> ATTEMPT_STATUSES = EnumSet.of(
        NotificationAttemptStatus.PENDING,
        NotificationAttemptStatus.RETRYING,
        NotificationAttemptStatus.PROCESSING,
        NotificationAttemptStatus.FAILED,
        NotificationAttemptStatus.DISABLED
    );
    private static final Set<AlertAnalyticsEventInboxStatus> INBOX_STATUSES = EnumSet.of(
        AlertAnalyticsEventInboxStatus.RECEIVED,
        AlertAnalyticsEventInboxStatus.PROCESSING,
        AlertAnalyticsEventInboxStatus.FAILED,
        AlertAnalyticsEventInboxStatus.PROCESSED
    );

    private final OperationalCountRepository counts;
    private final Clock clock;

    public AlertOperationalMetrics(
        OperationalCountRepository counts,
        Clock clock,
        MeterRegistry meterRegistry
    ) {
        this.counts = counts;
        this.clock = clock;
        for (var status : ATTEMPT_STATUSES) {
            gauge("alert.notifications.attempts.depth", () -> counts.attempts(status))
                .tag("status", status.name())
                .register(meterRegistry);
        }
        for (var status : INBOX_STATUSES) {
            gauge("alert.analytics.inbox.depth", () -> counts.inboxEntries(status))
                .tag("status", status.name())
                .register(meterRegistry);
        }
        gauge(
            "alert.notifications.oldest.pending.age.seconds",
            this::oldestWaitingAgeSeconds
        ).register(meterRegistry);
        gauge("alert.notifications.retry.count", counts::retries).register(meterRegistry);
        gauge("alert.notifications.stuck.processing", () ->
            counts.attemptsProcessingSince(clock.instant().minus(STUCK_AFTER))
        ).register(meterRegistry);
        gauge("alert.analytics.inbox.stuck.processing", () ->
            counts.inboxEntriesProcessingSince(clock.instant().minus(STUCK_AFTER))
        ).register(meterRegistry);
        gauge("alert.scheduler.locks.active", () ->
            counts.activeSchedulerLocks(clock.instant())
        ).register(meterRegistry);
    }

    private Gauge.Builder<AlertOperationalMetrics> gauge(String name, DoubleSupplier value) {
        return Gauge.builder(name, this, ignored -> knownOrNaN(value));
    }

    private static double knownOrNaN(DoubleSupplier value) {
        try {
            return value.getAsDouble();
        } catch (DataAccessException unavailable) {
            return UNKNOWN;
        }
    }

    private double oldestWaitingAgeSeconds() {
        return counts
            .oldestWaitingAttempt()
            .map(createdAt -> Math.max(0, Duration.between(createdAt, clock.instant()).toSeconds()))
            .orElse(0L);
    }
}
