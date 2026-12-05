package com.voltcanary.analytics.ml;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.analytics.config.AnalyticsDownstreamProperties;
import com.voltcanary.analytics.config.AnalyticsInternalProperties;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

@Component
@Slf4j
public class MlClient {

    private final RestClient restClient;
    private final RestClient trainingClient;
    private final MeterRegistry meterRegistry;
    private final String internalServiceToken;
    private final String internalServiceName;
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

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
            String body = objectMapper.writeValueAsString(request);
            MlTrainingResponse response = trainingClient
                .post()
                .uri("/train")
                .contentType(MediaType.APPLICATION_JSON)
                .headers(headers -> {
                    headers.set("X-Correlation-Id", correlationId);
                    headers.set("X-Source-Service", internalServiceName);
                    if (!internalServiceToken.isBlank()) {
                        headers.set("X-Internal-Service-Token", internalServiceToken);
                    }
                })
                .body(body)
                .retrieve()
                .body(MlTrainingResponse.class);
            sample.stop(
                meterRegistry.timer(
                    "analytics.ml.training.worker.request.duration",
                    "status",
                    "success"
                )
            );
            return response;
        } catch (JsonProcessingException exception) {
            meterRegistry
                .counter(
                    "analytics.ml.training.worker.request.failures",
                    "reason",
                    exception.getClass().getSimpleName()
                )
                .increment();
            sample.stop(
                meterRegistry.timer(
                    "analytics.ml.training.worker.request.duration",
                    "status",
                    "failure"
                )
            );
            log.warn(
                "mlTrainingRequestFailed datasetVersionId={} reason={} phase=serialize runId={} correlationId={}",
                request.datasetVersionId(),
                MlRequestDiagnostics.causes(exception),
                request.trainingRunId(),
                correlationId
            );
            return null;
        } catch (RestClientResponseException exception) {
            meterRegistry
                .counter(
                    "analytics.ml.training.worker.request.failures",
                    "reason",
                    exception.getClass().getSimpleName()
                )
                .increment();
            sample.stop(
                meterRegistry.timer(
                    "analytics.ml.training.worker.request.duration",
                    "status",
                    "failure"
                )
            );
            log.warn(
                "mlTrainingRequestFailed datasetVersionId={} status={} phase=request runId={} correlationId={}",
                request.datasetVersionId(),
                exception.getStatusCode(),
                request.trainingRunId(),
                correlationId
            );
            return null;
        } catch (RestClientException exception) {
            meterRegistry
                .counter(
                    "analytics.ml.training.worker.request.failures",
                    "reason",
                    exception.getClass().getSimpleName()
                )
                .increment();
            sample.stop(
                meterRegistry.timer(
                    "analytics.ml.training.worker.request.duration",
                    "status",
                    "failure"
                )
            );
            log.warn(
                "mlTrainingRequestFailed datasetVersionId={} reason={} phase=request runId={} correlationId={}",
                request.datasetVersionId(),
                MlRequestDiagnostics.causes(exception),
                request.trainingRunId(),
                correlationId
            );
            return null;
        }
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
            String body = objectMapper.writeValueAsString(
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
            MlInferenceResponse response = restClient
                .post()
                .uri("/inference")
                .contentType(MediaType.APPLICATION_JSON)
                .headers(headers -> {
                    headers.set("X-Correlation-Id", correlationId);
                    headers.set("X-Source-Service", internalServiceName);
                    if (!internalServiceToken.isBlank()) {
                        headers.set("X-Internal-Service-Token", internalServiceToken);
                    }
                })
                .body(body)
                .retrieve()
                .body(MlInferenceResponse.class);
            if (response != null && !deviceId.equals(response.deviceId())) {
                throw new RestClientException(
                    "ML inference response device does not match request"
                );
            }
            sample.stop(
                meterRegistry.timer(
                    "analytics.ml.inference.duration",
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
            meterRegistry
                .counter(
                    "analytics.ml.inference.failures",
                    "reason",
                    exception.getClass().getSimpleName(),
                    "modelVersionId",
                    modelVersionId(modelPreference, null)
                )
                .increment();
            sample.stop(
                meterRegistry.timer(
                    "analytics.ml.inference.duration",
                    "status",
                    "failure",
                    "modelVersionId",
                    modelVersionId(modelPreference, null)
                )
            );
            log.warn(
                "mlInferenceFailed deviceId={} reason={} phase=serialize correlationId={}",
                deviceId,
                MlRequestDiagnostics.causes(exception),
                correlationId
            );
            return null;
        } catch (RestClientResponseException exception) {
            meterRegistry
                .counter(
                    "analytics.ml.inference.failures",
                    "reason",
                    exception.getClass().getSimpleName(),
                    "modelVersionId",
                    modelVersionId(modelPreference, null)
                )
                .increment();
            sample.stop(
                meterRegistry.timer(
                    "analytics.ml.inference.duration",
                    "status",
                    "failure",
                    "modelVersionId",
                    modelVersionId(modelPreference, null)
                )
            );
            log.warn(
                "mlInferenceFailed deviceId={} status={} phase=request correlationId={}",
                deviceId,
                exception.getStatusCode(),
                correlationId
            );
            return null;
        } catch (RestClientException exception) {
            meterRegistry
                .counter(
                    "analytics.ml.inference.failures",
                    "reason",
                    exception.getClass().getSimpleName(),
                    "modelVersionId",
                    modelVersionId(modelPreference, null)
                )
                .increment();
            sample.stop(
                meterRegistry.timer(
                    "analytics.ml.inference.duration",
                    "status",
                    "failure",
                    "modelVersionId",
                    modelVersionId(modelPreference, null)
                )
            );
            log.warn(
                "mlInferenceFailed deviceId={} reason={} phase=request correlationId={}",
                deviceId,
                MlRequestDiagnostics.causes(exception),
                correlationId
            );
            return null;
        }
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
