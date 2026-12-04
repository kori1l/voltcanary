package com.voltcanary.telemetry.observability;

import com.voltcanary.common.business.outbox.EventOutboxStatus;
import com.voltcanary.common.web.EventOutboxPolicy;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class TelemetryOperationalMetrics {

    private final JdbcTemplate jdbcTemplate;

    public TelemetryOperationalMetrics(JdbcTemplate jdbcTemplate, MeterRegistry meterRegistry) {
        this.jdbcTemplate = jdbcTemplate;
        for (EventOutboxStatus status : java.util.EnumSet.of(
            EventOutboxStatus.PENDING,
            EventOutboxStatus.PROCESSING,
            EventOutboxStatus.FAILED
        )) {
            Gauge.builder("telemetry.outbox.depth", this, ignored ->
                count(
                    """
                    select count(*)
                    from telemetry_event_outbox
                    where status = ?
                    """,
                    status.name()
                )
            )
                .tag("status", status.name())
                .register(meterRegistry);
        }
        Gauge.builder("telemetry.outbox.oldest.pending.age.seconds", this, ignored ->
            oldestPendingAgeSeconds()
        ).register(meterRegistry);
        Gauge.builder("telemetry.outbox.retry.count", this, ignored ->
            count(
                """
                select coalesce(sum(attempts), 0)
                from telemetry_event_outbox
                where status in (?,?,?)
                """,
                EventOutboxStatus.PENDING.name(),
                EventOutboxStatus.PROCESSING.name(),
                EventOutboxStatus.FAILED.name()
            )
        ).register(meterRegistry);
        Gauge.builder("telemetry.outbox.stuck.processing", this, ignored ->
            count(
                """
                select count(*)
                from telemetry_event_outbox
                where status = ?
                  and locked_at < ?
                """,
                EventOutboxStatus.PROCESSING.name(),
                Timestamp.from(Instant.now().minus(EventOutboxPolicy.LEASE_TTL))
            )
        ).register(meterRegistry);
    }

    private double count(String sql, Object... args) {
        try {
            Long value = jdbcTemplate.queryForObject(sql, Long.class, args);
            return value == null ? 0 : value;
        } catch (RuntimeException ignored) {
            return Double.NaN;
        }
    }

    private double oldestPendingAgeSeconds() {
        try {
            Timestamp timestamp = jdbcTemplate.queryForObject(
                """
                select created_at
                from telemetry_event_outbox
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
                : Math.max(0, Duration.between(timestamp.toInstant(), Instant.now()).toSeconds());
        } catch (EmptyResultDataAccessException empty) {
            return 0;
        } catch (RuntimeException unavailable) {
            return Double.NaN;
        }
    }
}
