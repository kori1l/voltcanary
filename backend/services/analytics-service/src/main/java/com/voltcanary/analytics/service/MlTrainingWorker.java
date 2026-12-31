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
import java.util.Map;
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
            assertNotCanceled(run);
            MlDatasetVersion datasetVersion = datasetVersionRepository
                .findById(run.getDatasetVersionId())
                .orElseThrow(() -> new IllegalStateException("Dataset version is missing"));
            if (datasetVersion.getStatus() != MlDatasetStatus.READY) {
                throw new IllegalStateException("Dataset version is not READY");
            }
            heartbeat(run);
            assertNotCanceled(run);
            MlFeatureSnapshot featureSnapshot = input.snapshot(run.getFeatureSnapshotId());
            List<MlFeatureRow> featureRows = input.rows(featureSnapshot.getId());
            List<MlTrainingMetricRow> trainingRows = input.trainingRows(featureRows);
            if (trainingRows.isEmpty()) {
                throw new IllegalStateException("Feature snapshot has no numeric feature rows");
            }
            heartbeat(run);
            assertNotCanceled(run);

            MlTrainingResponse trainingResponse = mlClient.requestTraining(
                input.request(run, datasetVersion, trainingRows)
            );
            if (
                trainingResponse == null ||
                trainingResponse.status() != MlTrainingRunStatus.SUCCEEDED
            ) {
                throw new IllegalStateException(
                    "ML-service training did not produce a succeeded model artifact"
                );
            }
            heartbeat(run);
            assertNotCanceled(run);
            UUID modelVersionId = UUID.fromString(trainingResponse.modelVersionId());
            Map<String, Object> smokeMetrics = input.smokeMetrics(featureRows);
            MlInferenceResponse smokeResponse = mlClient.requestPrediction(
                UUID.fromString(trainingRows.get(0).deviceId()),
                Instant.parse(trainingRows.get(0).timestamp()),
                smokeMetrics,
                List.of(),
                null,
                MlInferenceRecentWindow.builder().sampleCount(trainingRows.size()).build(),
                MlInferenceModelPreference.builder()
                    .modelVersionId(modelVersionId.toString())
                    .artifactUri(
                        trainingResponse.artifactUri() == null ? "" : trainingResponse.artifactUri()
                    )
                    .manifestUri(
                        trainingResponse.manifestUri() == null ? "" : trainingResponse.manifestUri()
                    )
                    .artifactHash(
                        trainingResponse.artifactHash() == null
                            ? ""
                            : trainingResponse.artifactHash()
                    )
                    .artifactSizeBytes(
                        trainingResponse.artifactSizeBytes() == null
                            ? 0L
                            : trainingResponse.artifactSizeBytes()
                    )
                    .modelFamily(run.getModelFamily().name())
                    .modelVersion(
                        trainingResponse.modelVersion() == null
                            ? ""
                            : trainingResponse.modelVersion()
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
                throw new IllegalStateException(
                    "ML-service model artifact failed load-test inference"
                );
            }
            heartbeat(run);
            assertNotCanceled(run);

            String metricsJson = candidates.metricsJson(
                run,
                featureSnapshot,
                trainingResponse,
                trainingRows.size(),
                smokeResponse.predictionStatus()
            );

            run.setMetricsJson(metricsJson);
            run.setArtifactUri(trainingResponse.artifactUri());
            run.setLogsSummary("Training delegated to ML-service and load-test inference passed.");
            run.setStatus(MlTrainingRunStatus.SUCCEEDED);
            run.setCompletedAt(clock.instant());
            run = leases.finish(run, () ->
                candidates.register(
                    runId,
                    datasetVersion,
                    featureSnapshot,
                    metricsJson,
                    trainingResponse,
                    modelVersionId
                )
            );
            sample.stop(
                meterRegistry.timer(
                    "analytics.ml.training.duration",
                    "status",
                    "succeeded",
                    "algorithm",
                    run.getAlgorithm()
                )
            );
            log.info(
                "mlTrainingSucceeded runId={} accountId={} durationMs={} artifactUri={} trainingRows={}",
                run.getId(),
                run.getAccountId(),
                Duration.between(started, run.getCompletedAt()).toMillis(),
                trainingResponse.artifactUri(),
                trainingRows.size()
            );
            return run;
        } catch (TrainingCanceledException exception) {
            run.setStatus(MlTrainingRunStatus.CANCELED);
            run.setFailureReason(null);
            run.setLogsSummary("Training canceled before candidate model registration.");
            run.setCompletedAt(clock.instant());
            try {
                run = leases.finish(run, () -> {});
            } catch (MlTrainingLeases.Lost lost) {
                return trainingRunRepository.findById(run.getId()).orElse(run);
            }
            sample.stop(
                meterRegistry.timer(
                    "analytics.ml.training.duration",
                    "status",
                    "canceled",
                    "algorithm",
                    run.getAlgorithm()
                )
            );
            log.info(
                "mlTrainingCanceled runId={} accountId={} durationMs={}",
                run.getId(),
                run.getAccountId(),
                Duration.between(started, run.getCompletedAt()).toMillis()
            );
            return run;
        } catch (MlTrainingLeases.Lost lost) {
            return trainingRunRepository.findById(run.getId()).orElse(run);
        } catch (Exception exception) {
            run.setStatus(MlTrainingRunStatus.FAILED);
            run.setFailureReason(publicReason(exception));
            run.setLogsSummary("Training failed before model artifact registration.");
            run.setCompletedAt(clock.instant());
            try {
                run = leases.finish(run, () -> {});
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
            sample.stop(
                meterRegistry.timer(
                    "analytics.ml.training.duration",
                    "status",
                    "failed",
                    "algorithm",
                    run.getAlgorithm()
                )
            );
            log.warn(
                "mlTrainingFailed runId={} accountId={} durationMs={} reason={}",
                run.getId(),
                run.getAccountId(),
                Duration.between(started, run.getCompletedAt()).toMillis(),
                run.getFailureReason()
            );
            return run;
        }
    }

    void recoverStaleRuns() {
        int recovered = leases.recover();
        if (recovered > 0) meterRegistry
            .counter("analytics.ml.training.stale.recovered")
            .increment(recovered);
    }

    private void heartbeat(MlTrainingRun run) {
        leases.heartbeat(run, LEASE_DURATION);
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
        ) return message;
        return "Training failed before model artifact registration.";
    }

    private static class TrainingCanceledException extends RuntimeException {}
}
