package com.voltcanary.alert.observability;

import com.voltcanary.alert.domain.AlertAnalyticsEventInboxStatus;
import com.voltcanary.alert.notification.domain.NotificationAttemptStatus;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Queue sizes and ages for the operational gauges. */
@Repository
@RequiredArgsConstructor
public class OperationalCountRepository {

    private final JdbcTemplate jdbcTemplate;

    public long attempts(NotificationAttemptStatus status) {
        return count(
            """
            select count(*)
            from notification_attempts
            where status = ?
            """,
            status.name()
        );
    }

    public long inboxEntries(AlertAnalyticsEventInboxStatus status) {
        return count(
            """
            select count(*)
            from alert_analytics_event_inbox
            where status = ?
            """,
            status.name()
        );
    }

    public long retries() {
        return count(
            """
            select coalesce(sum(retry_count), 0)
            from notification_attempts
            where status in (?, ?, ?, ?)
            """,
            NotificationAttemptStatus.PENDING.name(),
            NotificationAttemptStatus.RETRYING.name(),
            NotificationAttemptStatus.PROCESSING.name(),
            NotificationAttemptStatus.FAILED.name()
        );
    }

    public long attemptsProcessingSince(Instant before) {
        return count(
            """
            select count(*)
            from notification_attempts
            where status = ?
              and locked_at < ?
            """,
            NotificationAttemptStatus.PROCESSING.name(),
            Timestamp.from(before)
        );
    }

    public long inboxEntriesProcessingSince(Instant before) {
        return count(
            """
            select count(*)
            from alert_analytics_event_inbox
            where status = ?
              and processing_started_at < ?
            """,
            AlertAnalyticsEventInboxStatus.PROCESSING.name(),
            Timestamp.from(before)
        );
    }

    public long activeSchedulerLocks(Instant now) {
        return count(
            """
            select count(*)
            from scheduler_locks
            where locked_until > ?
            """,
            Timestamp.from(now)
        );
    }

    public Optional<Instant> oldestWaitingAttempt() {
        try {
            return Optional.ofNullable(
                jdbcTemplate.queryForObject(
                    """
                    select created_at
                    from notification_attempts
                    where status in (?, ?)
                    order by created_at asc
                    limit 1
                    """,
                    Timestamp.class,
                    NotificationAttemptStatus.PENDING.name(),
                    NotificationAttemptStatus.RETRYING.name()
                )
            ).map(Timestamp::toInstant);
        } catch (EmptyResultDataAccessException noneWaiting) {
            return Optional.empty();
        }
    }

    private long count(String sql, Object... args) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class, args);
        return value == null ? 0 : value;
    }
}
