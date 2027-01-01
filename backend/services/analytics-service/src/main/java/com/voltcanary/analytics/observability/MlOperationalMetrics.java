package com.voltcanary.analytics.observability;

import com.voltcanary.analytics.domain.MlDatasetStatus;
import com.voltcanary.analytics.domain.MlLabelType;
import com.voltcanary.analytics.domain.MlModelStatus;
import com.voltcanary.analytics.domain.MlTrainingRunStatus;
import com.voltcanary.analytics.domain.PredictionFallbackReason;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Gauges of datasets, training, inference and label quality. */
@Component
public class MlOperationalMetrics {

    private static final Duration QUALITY_METRIC_WINDOW = Duration.ofDays(30);

    private final MetricQueries queries;
    private final Clock clock;

    public MlOperationalMetrics(
        JdbcTemplate jdbcTemplate,
        MeterRegistry meterRegistry,
        Clock clock
    ) {
        this.queries = new MetricQueries(jdbcTemplate);
        this.clock = clock;
        registerDatasets(meterRegistry);
        registerTraining(meterRegistry);
        registerFallbacks(meterRegistry);
        registerDeployments(meterRegistry);
        registerQuality(meterRegistry);
    }

    private void registerDatasets(MeterRegistry meterRegistry) {
        for (MlDatasetStatus status : java.util.EnumSet.of(
            MlDatasetStatus.READY,
            MlDatasetStatus.FAILED,
            MlDatasetStatus.VALIDATING,
            MlDatasetStatus.ARCHIVED
        )) {
            Gauge.builder("analytics.ml.dataset.versions", this, ignored ->
                queries.count(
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
            queries.count(
                """
                select coalesce(sum(rejected_rows), 0)
                from ml_validation_reports
                """
            )
        ).register(meterRegistry);
        Gauge.builder("analytics.ml.feature.snapshots.generated", this, ignored ->
            queries.count(
                """
                select count(*)
                from ml_feature_snapshots
                """
            )
        ).register(meterRegistry);
        Gauge.builder("analytics.ml.feature.snapshots.rejected.rows", this, ignored ->
            queries.count(
                """
                select coalesce(sum(rejected_row_count), 0)
                from ml_feature_snapshots
                """
            )
        ).register(meterRegistry);
    }

    private void registerTraining(MeterRegistry meterRegistry) {
        for (MlTrainingRunStatus status : java.util.EnumSet.of(
            MlTrainingRunStatus.QUEUED,
            MlTrainingRunStatus.RUNNING,
            MlTrainingRunStatus.SUCCEEDED,
            MlTrainingRunStatus.FAILED,
            MlTrainingRunStatus.CANCELED
        )) {
            Gauge.builder("analytics.ml.training.runs", this, ignored ->
                queries.count(
                    """
                    select count(*)
                    from ml_training_runs
                    where status = ?
                    """,
                    status.name()
                )
            )
                .tag("status", status.name())
                .register(meterRegistry);
        }
    }

    private void registerFallbacks(MeterRegistry meterRegistry) {
        Gauge.builder("analytics.ml.inference.fallback.rate", this, ignored ->
            queries.ratio(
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
        for (PredictionFallbackReason reason : java.util.EnumSet.of(
            PredictionFallbackReason.ML_UNAVAILABLE_OR_BASELINE_FALLBACK,
            PredictionFallbackReason.CANARY_NOT_INCLUDED,
            PredictionFallbackReason.INCOMPATIBLE_DEVICE_TYPE,
            PredictionFallbackReason.INCOMPATIBLE_FEATURE_SCHEMA,
            PredictionFallbackReason.MAINTENANCE_SUPPRESSED,
            PredictionFallbackReason.POLICY_DISABLED
        )) {
            Gauge.builder("analytics.ml.inference.fallback.count", this, ignored ->
                queries.count(
                    """
                    select count(*)
                    from prediction_results
                    where shadow_prediction = false
                      and fallback_reason = ?
                    """,
                    reason.name()
                )
            )
                .tag("reason", reason.name())
                .register(meterRegistry);
        }
        Gauge.builder("analytics.ml.inference.feature_mismatch.count", this, ignored ->
            queries.count(
                """
                select count(*)
                from prediction_results
                where fallback_reason in ('INCOMPATIBLE_DEVICE_TYPE', 'INCOMPATIBLE_FEATURE_SCHEMA')
                """
            )
        ).register(meterRegistry);
        Gauge.builder("analytics.ml.inference.missing_feature.count", this, ignored ->
            queries.count(
                """
                select count(*)
                from prediction_results
                where prediction_json like '%MISSING_REQUIRED_FEATURE:%'
                """
            )
        ).register(meterRegistry);
    }

    private void registerDeployments(MeterRegistry meterRegistry) {
        Gauge.builder("analytics.ml.inference.shadow.count", this, ignored ->
            queries.count(
                """
                select count(*)
                from prediction_results
                where shadow_prediction = true
                """
            )
        ).register(meterRegistry);
        Gauge.builder("analytics.ml.inference.canary.included.count", this, ignored ->
            queries.count(
                """
                select count(*)
                from prediction_results
                where prediction_json like '%"canaryIncluded":true%'
                """
            )
        ).register(meterRegistry);
        Gauge.builder("analytics.ml.inference.canary.excluded.count", this, ignored ->
            queries.count(
                """
                select count(*)
                from prediction_results
                where prediction_json like '%"canaryIncluded":false%'
                  and prediction_json like '%"deploymentMode":"CANARY"%'
                """
            )
        ).register(meterRegistry);
        Gauge.builder("analytics.ml.drift.active.feature_schema_hashes", this, ignored ->
            queries.count(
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
    }

    private void registerQuality(MeterRegistry meterRegistry) {
        Gauge.builder("analytics.ml.quality.false_alerts.count", this, ignored ->
            queries.count(
                """
                select count(*)
                from ml_labels
                where label = ?
                  and label_start_at >= ?
                """,
                MlLabelType.FALSE_POSITIVE.name(),
                Timestamp.from(clock.instant().minus(QUALITY_METRIC_WINDOW))
            )
        ).register(meterRegistry);
        Gauge.builder("analytics.ml.quality.false_alerts.per_device_month", this, ignored ->
            falseAlertsPerDeviceMonth()
        ).register(meterRegistry);
        Gauge.builder("analytics.ml.quality.lead_time.days.avg", this, ignored ->
            queries.average(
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

    private double falseAlertsPerDeviceMonth() {
        Timestamp since = Timestamp.from(clock.instant().minus(QUALITY_METRIC_WINDOW));
        double devices = queries.count(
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
            queries.count(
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
}
