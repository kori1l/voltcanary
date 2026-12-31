package com.voltcanary.analytics.ml;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.analytics.config.AnalyticsDownstreamProperties;
import com.voltcanary.analytics.config.AnalyticsInternalProperties;
import com.voltcanary.common.web.InternalServiceToken;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

@Component
@Slf4j
public class MlClient {

    /** The ML service receives times as epoch seconds; the application mapper writes text. */
    private static final ObjectMapper EPOCH_TIME_JSON = new ObjectMapper().findAndRegisterModules();

    private static final String TRAINING_DURATION = "analytics.ml.training.worker.request.duration";
    private static final String TRAINING_FAILURES = "analytics.ml.training.worker.request.failures";
    private static final String INFERENCE_DURATION = "analytics.ml.inference.duration";
    private static final String INFERENCE_FAILURES = "analytics.ml.inference.failures";

    private final RestClient restClient;
    private final RestClient trainingClient;
    private final MeterRegistry meterRegistry;
    private final String internalServiceToken;
    private final String internalServiceName;

    public MlClient(
        @Qualifier("mlRestClientBuilder") RestClient.Builder restClientBuilder,
        @Qualifier("mlTrainingRestClientBuilder") RestClient.Builder trainingBuilder,
        AnalyticsDownstreamProperties downstreamProperties,
        AnalyticsInternalProperties internalProperties,
        MeterRegistry meterRegistry
    ) {
        this.restClient = buildRestClient(restClientBuilder, downstreamProperties);
        this.trainingClient = buildRestClient(trainingBuilder, downstreamProperties);
        this.internalServiceToken = internalProperties.getServiceToken();
        this.internalServiceName = internalProperties.getServiceName();
        this.meterRegistry = meterRegistry;
    }

    private static RestClient buildRestClient(
        RestClient.Builder restClientBuilder,
        AnalyticsDownstreamProperties downstreamProperties
    ) {
        AnalyticsDownstreamProperties.DownstreamService mlService =
            downstreamProperties.getMlService();
        return restClientBuilder.baseUrl(mlService.getBaseUrl()).build();
    }

    public MlInferenceResponse requestPrediction(
        UUID deviceId,
        Instant timestamp,
        Map<String, Object> metrics
    ) {
        return requestPrediction(deviceId, timestamp, metrics, List.of());
    }

    public MlTrainingResponse requestTraining(MlTrainingRequest request) {
        Timer.Sample sample = Timer.start(meterRegistry);
        String correlationId = UUID.randomUUID().toString();
        try {
            String body = EPOCH_TIME_JSON.writeValueAsString(request);
            MlTrainingResponse response = post(
                trainingClient,
                "/train",
                body,
                identity(correlationId),
                MlTrainingResponse.class
            );
            sample.stop(meterRegistry.timer(TRAINING_DURATION, "status", "success"));
            return response;
        } catch (JsonProcessingException exception) {
            trainingFailed(sample, exception);
            log.warn(
                "mlTrainingRequestFailed datasetVersionId={} reason={} phase=serialize runId={} correlationId={}",
                request.datasetVersionId(),
                MlRequestDiagnostics.causes(exception),
                request.trainingRunId(),
                correlationId
            );
        } catch (RestClientResponseException exception) {
            trainingFailed(sample, exception);
            log.warn(
                "mlTrainingRequestFailed datasetVersionId={} status={} phase=request runId={} correlationId={}",
                request.datasetVersionId(),
                exception.getStatusCode(),
                request.trainingRunId(),
                correlationId
            );
        } catch (RestClientException exception) {
            trainingFailed(sample, exception);
            log.warn(
                "mlTrainingRequestFailed datasetVersionId={} reason={} phase=request runId={} correlationId={}",
                request.datasetVersionId(),
                MlRequestDiagnostics.causes(exception),
                request.trainingRunId(),
                correlationId
            );
        }
        return null;
    }

    private void trainingFailed(Timer.Sample sample, Exception exception) {
        meterRegistry
            .counter(TRAINING_FAILURES, "reason", exception.getClass().getSimpleName())
            .increment();
        sample.stop(meterRegistry.timer(TRAINING_DURATION, "status", "failure"));
    }

    public MlInferenceResponse requestPrediction(
        UUID deviceId,
        Instant timestamp,
        Map<String, Object> metrics,
        List<MlExcludedInterval> excludedIntervals
    ) {
        return requestPrediction(deviceId, timestamp, metrics, excludedIntervals, null, null, null);
    }

    public MlInferenceResponse requestPrediction(
        UUID deviceId,
        Instant timestamp,
        Map<String, Object> metrics,
        List<MlExcludedInterval> excludedIntervals,
        MlInferenceBaseline baseline,
        MlInferenceRecentWindow recentWindow,
        MlInferenceModelPreference modelPreference
    ) {
        Timer.Sample sample = Timer.start(meterRegistry);
        String correlationId = UUID.randomUUID().toString();
        try {
            String body = EPOCH_TIME_JSON.writeValueAsString(
                new MlInferenceRequest(
                    deviceId,
                    timestamp,
                    metrics,
                    excludedIntervals,
                    baseline,
                    recentWindow,
                    modelPreference
                )
            );
            MlInferenceResponse response = post(
                restClient,
                "/inference",
                body,
                identity(correlationId),
                MlInferenceResponse.class
            );
            if (response != null && !deviceId.equals(response.deviceId())) {
                throw new RestClientException(
                    "ML inference response device does not match request"
                );
            }
            sample.stop(
                meterRegistry.timer(
                    INFERENCE_DURATION,
                    "status",
                    response == null || response.predictionStatus() == null
                        ? "success"
                        : response.predictionStatus().name(),
                    "modelVersionId",
                    modelVersionId(modelPreference, response)
                )
            );
            return response;
        } catch (JsonProcessingException exception) {
            inferenceFailed(sample, exception, modelPreference);
            log.warn(
                "mlInferenceFailed deviceId={} reason={} phase=serialize correlationId={}",
                deviceId,
                MlRequestDiagnostics.causes(exception),
                correlationId
            );
        } catch (RestClientResponseException exception) {
            inferenceFailed(sample, exception, modelPreference);
            log.warn(
                "mlInferenceFailed deviceId={} status={} phase=request correlationId={}",
                deviceId,
                exception.getStatusCode(),
                correlationId
            );
        } catch (RestClientException exception) {
            inferenceFailed(sample, exception, modelPreference);
            log.warn(
                "mlInferenceFailed deviceId={} reason={} phase=request correlationId={}",
                deviceId,
                MlRequestDiagnostics.causes(exception),
                correlationId
            );
        }
        return null;
    }

    private void inferenceFailed(
        Timer.Sample sample,
        Exception exception,
        MlInferenceModelPreference modelPreference
    ) {
        String modelVersion = modelVersionId(modelPreference, null);
        meterRegistry
            .counter(
                INFERENCE_FAILURES,
                "reason",
                exception.getClass().getSimpleName(),
                "modelVersionId",
                modelVersion
            )
            .increment();
        sample.stop(
            meterRegistry.timer(
                INFERENCE_DURATION,
                "status",
                "failure",
                "modelVersionId",
                modelVersion
            )
        );
    }

    /** Sends one body with the identity of this service. */
    private static <T> T post(
        RestClient client,
        String path,
        String body,
        Consumer<HttpHeaders> headers,
        Class<T> response
    ) {
        return client
            .post()
            .uri(path)
            .contentType(MediaType.APPLICATION_JSON)
            .headers(headers)
            .body(body)
            .retrieve()
            .body(response);
    }

    private Consumer<HttpHeaders> identity(String correlationId) {
        return headers -> {
            headers.set("X-Correlation-Id", correlationId);
            headers.set("X-Source-Service", internalServiceName);
            headers.set(InternalServiceToken.HEADER, internalServiceToken);
        };
    }

    private String modelVersionId(
        MlInferenceModelPreference modelPreference,
        MlInferenceResponse response
    ) {
        if (
            response != null &&
            response.modelVersionId() != null &&
            !response.modelVersionId().isBlank()
        ) {
            return response.modelVersionId();
        }
        Object value = modelPreference == null ? null : modelPreference.modelVersionId();
        String result = value == null ? "" : value.toString();
        return result.isBlank() ? "none" : result;
    }
}
