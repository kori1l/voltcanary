package com.voltcanary.analytics.service;

import com.voltcanary.analytics.domain.MlDatasetStatus;
import com.voltcanary.analytics.domain.MlDatasetVersion;
import com.voltcanary.analytics.domain.MlFeatureRow;
import com.voltcanary.analytics.domain.MlFeatureSnapshot;
import com.voltcanary.analytics.domain.MlInferenceStatus;
import com.voltcanary.analytics.domain.MlRuntimeModelType;
import com.voltcanary.analytics.domain.MlTrainingRun;
import com.voltcanary.analytics.domain.MlTrainingRunStatus;
import com.voltcanary.analytics.ml.MlClient;
import com.voltcanary.analytics.ml.MlInferenceModelPreference;
import com.voltcanary.analytics.ml.MlInferenceRecentWindow;
import com.voltcanary.analytics.ml.MlInferenceResponse;
import com.voltcanary.analytics.ml.MlTrainingMetricRow;
import com.voltcanary.analytics.ml.MlTrainingResponse;
import com.voltcanary.analytics.repository.MlDatasetVersionRepository;
import com.voltcanary.analytics.repository.MlTrainingRunRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.lang.management.ManagementFactory;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.ml.training.worker-enabled", havingValue = "true")
@RequiredArgsConstructor
@Slf4j
public class MlTrainingWorker {

    private static final Duration LEASE_DURATION = Duration.ofMinutes(15);

    private static final String FAILED_SUMMARY =
        "Training failed before model artifact registration.";

    private final MlTrainingRunRepository trainingRunRepository;
    private final MlTrainingLeases leases;
    private final MlDatasetVersionRepository datasetVersionRepository;
    private final MlTrainingInput input;
    private final MlCandidateModels candidates;
    private final MlClient mlClient;
    private final MeterRegistry meterRegistry;
    private final Clock clock;
    private final String workerId =
        ManagementFactory.getRuntimeMXBean().getName() + "-" + UUID.randomUUID();

    @Scheduled(fixedDelayString = "${app.ml.training.worker-delay:5000}")
    public void scheduledExecuteNextQueuedRun() {
        executeNextQueuedRun();
    }

    public Optional<MlTrainingRun> executeNextQueuedRun() {
        recoverStaleRuns();
        return leases.claim(workerId + ":" + UUID.randomUUID(), LEASE_DURATION).map(this::execute);
    }

    MlTrainingRun execute(MlTrainingRun run) {
        UUID runId = run.getId();
        Timer.Sample sample = Timer.start(meterRegistry);
        Instant started = run.getStartedAt() == null ? clock.instant() : run.getStartedAt();
        log.info(
            "mlTrainingStarted runId={} accountId={} datasetVersionId={} featureSnapshotId={} modelFamily={} algorithm={}",
            run.getId(),
            run.getAccountId(),
            run.getDatasetVersionId(),
            run.getFeatureSnapshotId(),
            run.getModelFamily(),
            run.getAlgorithm()
        );

        try {
            var prepared = prepare(run);
            MlTrainingResponse trainingResponse = train(run, prepared);
            UUID modelVersionId = UUID.fromString(trainingResponse.modelVersionId());
            var smokeStatus = loadTest(run, prepared, trainingResponse, modelVersionId);
            String metricsJson = candidates.metricsJson(
                run,
                prepared.featureSnapshot(),
                trainingResponse,
                prepared.trainingRows().size(),
                smokeStatus
            );
            run.setMetricsJson(metricsJson);
            run.setArtifactUri(trainingResponse.artifactUri());
            close(
                run,
                MlTrainingRunStatus.SUCCEEDED,
                "Training delegated to ML-service and load-test inference passed."
            );
            run = leases.finish(run, () ->
                candidates.register(
                    runId,
                    prepared.datasetVersion(),
                    prepared.featureSnapshot(),
                    metricsJson,
                    trainingResponse,
                    modelVersionId
                )
            );
            recordDuration(sample, run);
            log.info(
                "mlTrainingSucceeded runId={} accountId={} durationMs={} artifactUri={} trainingRows={}",
                run.getId(),
                run.getAccountId(),
                Duration.between(started, run.getCompletedAt()).toMillis(),
                trainingResponse.artifactUri(),
                prepared.trainingRows().size()
            );
            return run;
        } catch (MlTrainingLeases.Lost lost) {
            return trainingRunRepository.findById(run.getId()).orElse(run);
        } catch (TrainingCanceledException exception) {
            return finishCanceled(run, sample, started);
        } catch (Exception exception) {
            return finishFailed(run, sample, started, exception);
        }
    }

    /** Input of one run, checked before the training request. */
    private record Prepared(
        MlDatasetVersion datasetVersion,
        MlFeatureSnapshot featureSnapshot,
        List<MlFeatureRow> featureRows,
        List<MlTrainingMetricRow> trainingRows
    ) {}

    private Prepared prepare(MlTrainingRun run) {
        assertNotCanceled(run);
        MlDatasetVersion datasetVersion = datasetVersionRepository
            .findById(run.getDatasetVersionId())
            .orElseThrow(() -> new IllegalStateException("Dataset version is missing"));
        if (datasetVersion.getStatus() != MlDatasetStatus.READY) {
            throw new IllegalStateException("Dataset version is not READY");
        }
        proceed(run);
        MlFeatureSnapshot featureSnapshot = input.snapshot(run.getFeatureSnapshotId());
        List<MlFeatureRow> featureRows = input.rows(featureSnapshot.getId());
        List<MlTrainingMetricRow> trainingRows = input.trainingRows(featureRows);
        if (trainingRows.isEmpty()) {
            throw new IllegalStateException("Feature snapshot has no numeric feature rows");
        }
        proceed(run);
        return new Prepared(datasetVersion, featureSnapshot, featureRows, trainingRows);
    }

    private MlTrainingResponse train(MlTrainingRun run, Prepared prepared) {
        MlTrainingResponse trainingResponse = mlClient.requestTraining(
            input.request(run, prepared.datasetVersion(), prepared.trainingRows())
        );
        if (
            trainingResponse == null || trainingResponse.status() != MlTrainingRunStatus.SUCCEEDED
        ) {
            throw new IllegalStateException(
                "ML-service training did not produce a succeeded model artifact"
            );
        }
        proceed(run);
        return trainingResponse;
    }

    /** One prediction with the new artifact before it may become a candidate. */
    private MlInferenceStatus loadTest(
        MlTrainingRun run,
        Prepared prepared,
        MlTrainingResponse trainingResponse,
        UUID modelVersionId
    ) {
        MlInferenceResponse smokeResponse = mlClient.requestPrediction(
            UUID.fromString(prepared.trainingRows().get(0).deviceId()),
            Instant.parse(prepared.trainingRows().get(0).timestamp()),
            input.smokeMetrics(prepared.featureRows()),
            List.of(),
            null,
            MlInferenceRecentWindow.builder().sampleCount(prepared.trainingRows().size()).build(),
            MlInferenceModelPreference.builder()
                .modelVersionId(modelVersionId.toString())
                .artifactUri(
                    trainingResponse.artifactUri() == null ? "" : trainingResponse.artifactUri()
                )
                .manifestUri(
                    trainingResponse.manifestUri() == null ? "" : trainingResponse.manifestUri()
                )
                .artifactHash(
                    trainingResponse.artifactHash() == null ? "" : trainingResponse.artifactHash()
                )
                .artifactSizeBytes(
                    trainingResponse.artifactSizeBytes() == null
                        ? 0L
                        : trainingResponse.artifactSizeBytes()
                )
                .modelFamily(run.getModelFamily().name())
                .modelVersion(
                    trainingResponse.modelVersion() == null ? "" : trainingResponse.modelVersion()
                )
                .modelType(modelType(run))
                .modelStatus("READY")
                .allowBaselineHeuristic(false)
                .build()
        );
        if (
            smokeResponse == null ||
            smokeResponse.predictionStatus() != MlInferenceStatus.TRAINED_MODEL ||
            !modelVersionId.toString().equals(smokeResponse.modelVersionId())
        ) {
            throw new IllegalStateException("ML-service model artifact failed load-test inference");
        }
        proceed(run);
        return smokeResponse.predictionStatus();
    }

    private MlTrainingRun finishCanceled(MlTrainingRun run, Timer.Sample sample, Instant started) {
        run.setFailureReason(null);
        close(
            run,
            MlTrainingRunStatus.CANCELED,
            "Training canceled before candidate model registration."
        );
        MlTrainingRun finished;
        try {
            finished = leases.finish(run, () -> {});
        } catch (MlTrainingLeases.Lost lost) {
            return trainingRunRepository.findById(run.getId()).orElse(run);
        }
        recordDuration(sample, finished);
        log.info(
            "mlTrainingCanceled runId={} accountId={} durationMs={}",
            finished.getId(),
            finished.getAccountId(),
            Duration.between(started, finished.getCompletedAt()).toMillis()
        );
        return finished;
    }

    private MlTrainingRun finishFailed(
        MlTrainingRun run,
        Timer.Sample sample,
        Instant started,
        Exception exception
    ) {
        run.setFailureReason(publicReason(exception));
        close(run, MlTrainingRunStatus.FAILED, FAILED_SUMMARY);
        MlTrainingRun finished;
        try {
            finished = leases.finish(run, () -> {});
        } catch (MlTrainingLeases.Lost lost) {
            return trainingRunRepository.findById(run.getId()).orElse(run);
        }
        meterRegistry
            .counter(
                "analytics.ml.training.failures",
                "reason",
                exception.getClass().getSimpleName()
            )
            .increment();
        recordDuration(sample, finished);
        log.warn(
            "mlTrainingFailed runId={} accountId={} durationMs={} reason={}",
            finished.getId(),
            finished.getAccountId(),
            Duration.between(started, finished.getCompletedAt()).toMillis(),
            finished.getFailureReason()
        );
        return finished;
    }

    private void close(MlTrainingRun run, MlTrainingRunStatus status, String summary) {
        run.setLogsSummary(summary);
        run.setStatus(status);
        run.setCompletedAt(clock.instant());
    }

    private void recordDuration(Timer.Sample sample, MlTrainingRun run) {
        sample.stop(
            meterRegistry.timer(
                "analytics.ml.training.duration",
                "status",
                run.getStatus().name().toLowerCase(Locale.ROOT),
                "algorithm",
                run.getAlgorithm()
            )
        );
    }

    void recoverStaleRuns() {
        int recovered = leases.recover();
        if (recovered > 0) {
            meterRegistry.counter("analytics.ml.training.stale.recovered").increment(recovered);
        }
    }

    /** Between two steps: keeps the lease and stops a canceled run. */
    private void proceed(MlTrainingRun run) {
        leases.heartbeat(run, LEASE_DURATION);
        assertNotCanceled(run);
    }

    private void assertNotCanceled(MlTrainingRun run) {
        MlTrainingRun latest = trainingRunRepository.findById(run.getId()).orElse(run);
        if (
            latest.isCancellationRequested() || latest.getStatus() == MlTrainingRunStatus.CANCELED
        ) {
            run.setCancellationRequested(true);
            throw new TrainingCanceledException();
        }
    }

    private MlRuntimeModelType modelType(MlTrainingRun run) {
        return MlRuntimeModelType.fromFamily(run.getModelFamily());
    }

    private String publicReason(Exception exception) {
        String message = exception.getMessage();
        if (
            exception instanceof IllegalStateException &&
            Set.of(
                "Dataset version is not READY",
                "Feature snapshot has no rows",
                "Feature snapshot has no numeric feature rows",
                "ML-service training did not produce a succeeded model artifact",
                "ML-service model artifact failed load-test inference",
                "Could not parse feature row values",
                "Could not parse feature row label values",
                "Could not serialize training metrics"
            ).contains(message == null ? "" : message)
        ) {
            return message;
        }
        return FAILED_SUMMARY;
    }

    private static class TrainingCanceledException extends RuntimeException {}
}
