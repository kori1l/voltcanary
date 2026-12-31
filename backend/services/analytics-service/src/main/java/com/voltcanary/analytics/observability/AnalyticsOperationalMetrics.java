package com.voltcanary.analytics.observability;

import com.voltcanary.analytics.domain.AnalyticsJobStatus;
import com.voltcanary.analytics.domain.MlDatasetStatus;
import com.voltcanary.analytics.domain.MlLabelType;
import com.voltcanary.analytics.domain.MlModelStatus;
import com.voltcanary.analytics.domain.MlTrainingRunStatus;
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
public class AnalyticsOperationalMetrics {

    private static final Duration STALE_JOB_THRESHOLD = Duration.ofMinutes(15);
    private static final Duration QUALITY_METRIC_WINDOW = Duration.ofDays(30);
    /** Zero would look like a healthy empty queue while the database cannot be read. */
    private static final double UNKNOWN = Double.NaN;

    private final JdbcTemplate jdbcTemplate;

    public AnalyticsOperationalMetrics(JdbcTemplate jdbcTemplate, MeterRegistry meterRegistry) {
        this.jdbcTemplate = jdbcTemplate;
        for (EventOutboxStatus status : java.util.EnumSet.of(
            EventOutboxStatus.PENDING,
            EventOutboxStatus.PROCESSING,
            EventOutboxStatus.FAILED
        )) {
            Gauge.builder("analytics.outbox.depth", this, ignored ->
                count(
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
        for (AnalyticsJobStatus status : java.util.EnumSet.of(
            AnalyticsJobStatus.PENDING,
            AnalyticsJobStatus.RUNNING,
            AnalyticsJobStatus.FAILED
        )) {
            Gauge.builder("analytics.jobs.depth", this, ignored ->
                count(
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
        Gauge.builder("analytics.outbox.oldest.pending.age.seconds", this, ignored ->
            oldestPendingAgeSeconds()
        ).register(meterRegistry);
        Gauge.builder("analytics.outbox.retry.count", this, ignored ->
            count(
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
            count(
                """
                select count(*)
                from analytics_event_outbox
                where status = ?
                  and locked_at < ?
                """,
                EventOutboxStatus.PROCESSING.name(),
                Timestamp.from(Instant.now().minus(EventOutboxPolicy.LEASE_TTL))
            )
        ).register(meterRegistry);
        Gauge.builder("analytics.jobs.stale.running", this, ignored ->
            count(
                """
                select count(*)
                from analytics_jobs
                where status = ?
                  and locked_at is not null
                  and locked_at < ?
                """,
                AnalyticsJobStatus.RUNNING.name(),
                Timestamp.from(Instant.now().minus(STALE_JOB_THRESHOLD))
            )
        ).register(meterRegistry);
        Gauge.builder("analytics.scheduler.locks.active", this, ignored ->
            count(
                """
                select count(*)
                from scheduler_locks
                where locked_until > ?
                """,
                Timestamp.from(Instant.now())
            )
        ).register(meterRegistry);
        for (MlDatasetStatus status : java.util.EnumSet.of(
            MlDatasetStatus.READY,
            MlDatasetStatus.FAILED,
            MlDatasetStatus.VALIDATING,
            MlDatasetStatus.ARCHIVED
        )) {
            Gauge.builder("analytics.ml.dataset.versions", this, ignored ->
                count(
                    """
                    select count(*)
                    from ml_dataset_versions
                    where status = ?
                    """,
                    status.name()
                )
            )
                .tag("status", status.name())
                .register(meterRegistry);
        }
        Gauge.builder("analytics.ml.dataset.validation.rejected.rows", this, ignored ->
            count(
                """
                select coalesce(sum(rejected_rows), 0)
                from ml_validation_reports
                """
            )
        ).register(meterRegistry);
        Gauge.builder("analytics.ml.feature.snapshots.generated", this, ignored ->
            count(
                """
                select count(*)
                from ml_feature_snapshots
                """
            )
        ).register(meterRegistry);
        Gauge.builder("analytics.ml.feature.snapshots.rejected.rows", this, ignored ->
            count(
                """
                select coalesce(sum(rejected_row_count), 0)
                from ml_feature_snapshots
                """
            )
        ).register(meterRegistry);
        for (String status : new String[] {
            "QUEUED",
            "RUNNING",
            "SUCCEEDED",
            "FAILED",
            "CANCELED",
        }) {
            Gauge.builder("analytics.ml.training.runs", this, ignored ->
                count(
                    """
                    select count(*)
                    from ml_training_runs
                    where status = ?
                    """,
                    status
                )
            )
                .tag("status", status)
                .register(meterRegistry);
        }
        Gauge.builder("analytics.ml.inference.fallback.rate", this, ignored ->
            ratio(
                """
                select count(*)
                from prediction_results
                where shadow_prediction = false
                  and fallback_reason is not null
                  and fallback_reason <> ''
                """,
                """
                select count(*)
                from prediction_results
                where shadow_prediction = false
                """
            )
        ).register(meterRegistry);
        for (String reason : new String[] {
            "ML_UNAVAILABLE_OR_BASELINE_FALLBACK",
            "CANARY_NOT_INCLUDED",
            "INCOMPATIBLE_DEVICE_TYPE",
            "INCOMPATIBLE_FEATURE_SCHEMA",
            "MAINTENANCE_SUPPRESSED",
            "POLICY_DISABLED",
        }) {
            Gauge.builder("analytics.ml.inference.fallback.count", this, ignored ->
                count(
                    """
                    select count(*)
                    from prediction_results
                    where shadow_prediction = false
                      and fallback_reason = ?
                    """,
                    reason
                )
            )
                .tag("reason", reason)
                .register(meterRegistry);
        }
        Gauge.builder("analytics.ml.inference.feature_mismatch.count", this, ignored ->
            count(
                """
                select count(*)
                from prediction_results
                where fallback_reason in ('INCOMPATIBLE_DEVICE_TYPE', 'INCOMPATIBLE_FEATURE_SCHEMA')
                """
            )
        ).register(meterRegistry);
        Gauge.builder("analytics.ml.inference.missing_feature.count", this, ignored ->
            count(
                """
                select count(*)
                from prediction_results
                where prediction_json like '%MISSING_REQUIRED_FEATURE:%'
                """
            )
        ).register(meterRegistry);
        Gauge.builder("analytics.ml.inference.shadow.count", this, ignored ->
            count(
                """
                select count(*)
                from prediction_results
                where shadow_prediction = true
                """
            )
        ).register(meterRegistry);
        Gauge.builder("analytics.ml.inference.canary.included.count", this, ignored ->
            count(
                """
                select count(*)
                from prediction_results
                where prediction_json like '%"canaryIncluded":true%'
                """
            )
        ).register(meterRegistry);
        Gauge.builder("analytics.ml.inference.canary.excluded.count", this, ignored ->
            count(
                """
                select count(*)
                from prediction_results
                where prediction_json like '%"canaryIncluded":false%'
                  and prediction_json like '%"deploymentMode":"CANARY"%'
                """
            )
        ).register(meterRegistry);
        Gauge.builder("analytics.ml.drift.active.feature_schema_hashes", this, ignored ->
            count(
                """
                select count(distinct feature_schema_hash)
                from ml_model_versions
                where status = ?
                  and feature_schema_hash is not null
                  and feature_schema_hash <> ''
                """,
                MlModelStatus.ACTIVE.name()
            )
        ).register(meterRegistry);
        Gauge.builder("analytics.ml.quality.false_alerts.count", this, ignored ->
            count(
                """
                select count(*)
                from ml_labels
                where label = ?
                  and label_start_at >= ?
                """,
                MlLabelType.FALSE_POSITIVE.name(),
                Timestamp.from(Instant.now().minus(QUALITY_METRIC_WINDOW))
            )
        ).register(meterRegistry);
        Gauge.builder("analytics.ml.quality.false_alerts.per_device_month", this, ignored ->
            falseAlertsPerDeviceMonth()
        ).register(meterRegistry);
        Gauge.builder("analytics.ml.quality.lead_time.days.avg", this, ignored ->
            average(
                """
                select avg(horizon_days)
                from ml_labels
                where horizon_days is not null
                  and label in (?,?,?)
                """,
                MlLabelType.CONFIRMED_FAILURE.name(),
                MlLabelType.CORRECTIVE_MAINTENANCE.name(),
                MlLabelType.PREVENTIVE_MAINTENANCE.name()
            )
        ).register(meterRegistry);
    }

    private double count(String sql, Object... args) {
        try {
            Long value = jdbcTemplate.queryForObject(sql, Long.class, args);
            return value == null ? 0 : value;
        } catch (RuntimeException unavailable) {
            return UNKNOWN;
        }
    }

    private double oldestPendingAgeSeconds() {
        try {
            Timestamp timestamp = jdbcTemplate.queryForObject(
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
                : Math.max(0, Duration.between(timestamp.toInstant(), Instant.now()).toSeconds());
        } catch (EmptyResultDataAccessException noneWaiting) {
            return 0;
        } catch (RuntimeException unavailable) {
            return UNKNOWN;
        }
    }

    private double ratio(String numeratorSql, String denominatorSql) {
        double denominator = count(denominatorSql);
        if (denominator <= 0) {
            return 0;
        }
        return count(numeratorSql) / denominator;
    }

    private double falseAlertsPerDeviceMonth() {
        Timestamp since = Timestamp.from(Instant.now().minus(QUALITY_METRIC_WINDOW));
        double devices = count(
            """
            select count(distinct device_id)
            from ml_labels
            where device_id is not null
              and label_start_at >= ?
            """,
            since
        );
        if (devices <= 0) {
            return 0;
        }
        return (
            count(
                """
                select count(*)
                from ml_labels
                where label = ?
                  and label_start_at >= ?
                """,
                MlLabelType.FALSE_POSITIVE.name(),
                since
            ) / devices
        );
    }

    private double average(String sql, Object... args) {
        try {
            Number value = jdbcTemplate.queryForObject(sql, Number.class, args);
            return value == null ? 0 : value.doubleValue();
        } catch (RuntimeException unavailable) {
            return UNKNOWN;
        }
    }
}
