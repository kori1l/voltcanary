package com.voltcanary.analytics.observability;

import com.voltcanary.analytics.domain.AnalyticsJobStatus;
import com.voltcanary.common.business.outbox.EventOutboxStatus;
import com.voltcanary.common.web.EventOutboxPolicy;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.EnumSet;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Gauges of the event outbox, background jobs and scheduler locks. */
@Component
public class AnalyticsOperationalMetrics {

    private static final Duration STALE_JOB_THRESHOLD = Duration.ofMinutes(15);

    private final MetricQueries queries;
    private final Clock clock;

    public AnalyticsOperationalMetrics(
        JdbcTemplate jdbcTemplate,
        MeterRegistry meterRegistry,
        Clock clock
    ) {
        this.queries = new MetricQueries(jdbcTemplate);
        this.clock = clock;
        registerOutbox(meterRegistry);
        registerJobs(meterRegistry);
    }

    private void registerOutbox(MeterRegistry meterRegistry) {
        for (EventOutboxStatus status : EnumSet.of(
            EventOutboxStatus.PENDING,
            EventOutboxStatus.PROCESSING,
            EventOutboxStatus.FAILED
        )) {
            Gauge.builder("analytics.outbox.depth", this, ignored ->
                queries.count(
                    """
                    select count(*)
                    from analytics_event_outbox
                    where status = ?
                    """,
                    status.name()
                )
            )
                .tag("status", status.name())
                .register(meterRegistry);
        }
        Gauge.builder("analytics.outbox.oldest.pending.age.seconds", this, ignored ->
            oldestPendingAgeSeconds()
        ).register(meterRegistry);
        Gauge.builder("analytics.outbox.retry.count", this, ignored ->
            queries.count(
                """
                select coalesce(sum(attempts), 0)
                from analytics_event_outbox
                where status in (?,?,?)
                """,
                EventOutboxStatus.PENDING.name(),
                EventOutboxStatus.PROCESSING.name(),
                EventOutboxStatus.FAILED.name()
            )
        ).register(meterRegistry);
        Gauge.builder("analytics.outbox.stuck.processing", this, ignored ->
            queries.count(
                """
                select count(*)
                from analytics_event_outbox
                where status = ?
                  and locked_at < ?
                """,
                EventOutboxStatus.PROCESSING.name(),
                Timestamp.from(clock.instant().minus(EventOutboxPolicy.LEASE_TTL))
            )
        ).register(meterRegistry);
    }

    private void registerJobs(MeterRegistry meterRegistry) {
        for (AnalyticsJobStatus status : EnumSet.of(
            AnalyticsJobStatus.PENDING,
            AnalyticsJobStatus.RUNNING,
            AnalyticsJobStatus.FAILED
        )) {
            Gauge.builder("analytics.jobs.depth", this, ignored ->
                queries.count(
                    """
                    select count(*)
                    from analytics_jobs
                    where status = ?
                    """,
                    status.name()
                )
            )
                .tag("status", status.name())
                .register(meterRegistry);
        }
        Gauge.builder("analytics.jobs.stale.running", this, ignored ->
            queries.count(
                """
                select count(*)
                from analytics_jobs
                where status = ?
                  and locked_at is not null
                  and locked_at < ?
                """,
                AnalyticsJobStatus.RUNNING.name(),
                Timestamp.from(clock.instant().minus(STALE_JOB_THRESHOLD))
            )
        ).register(meterRegistry);
        Gauge.builder("analytics.scheduler.locks.active", this, ignored ->
            queries.count(
                """
                select count(*)
                from scheduler_locks
                where locked_until > ?
                """,
                Timestamp.from(clock.instant())
            )
        ).register(meterRegistry);
    }

    private double oldestPendingAgeSeconds() {
        try {
            Timestamp timestamp = queries.first(
                """
                select created_at
                from analytics_event_outbox
                where status = ?
                order by created_at asc
                limit ?
                """,
                Timestamp.class,
                EventOutboxStatus.PENDING.name(),
                EventOutboxPolicy.OLDEST_PENDING_ROW_COUNT
            );
            return timestamp == null
                ? 0
                : Math.max(0, Duration.between(timestamp.toInstant(), clock.instant()).toSeconds());
        } catch (RuntimeException unavailable) {
            // The gauge reports the failed read as unknown.
            return MetricQueries.UNKNOWN;
        }
    }
}
