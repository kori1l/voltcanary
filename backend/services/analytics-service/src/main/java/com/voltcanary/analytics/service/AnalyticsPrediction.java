package com.voltcanary.analytics.service;

import com.voltcanary.analytics.baseline.BaselineStats;
import com.voltcanary.analytics.domain.MaintenanceMlBehavior;
import com.voltcanary.analytics.domain.MaintenanceWindowReadModel;
import com.voltcanary.analytics.domain.MlDeploymentMode;
import com.voltcanary.analytics.domain.PredictionAvailability;
import com.voltcanary.analytics.domain.PredictionFallbackReason;
import com.voltcanary.analytics.domain.PredictionMode;
import com.voltcanary.analytics.domain.PredictionResult;
import com.voltcanary.analytics.domain.PredictionStatus;
import com.voltcanary.analytics.ml.MlClient;
import com.voltcanary.analytics.ml.MlExcludedInterval;
import com.voltcanary.analytics.ml.MlInferenceBaseline;
import com.voltcanary.analytics.ml.MlInferenceRecentWindow;
import com.voltcanary.analytics.ml.MlInferenceRequest;
import com.voltcanary.analytics.ml.MlInferenceResponse;
import com.voltcanary.analytics.telemetry.TelemetryChartResponse;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AnalyticsPrediction {

    public record PreparedPrediction(PredictionResult primary, List<PredictionResult> all) {}

    private final MlClient mlClient;
    private final PredictionModelSelection models;
    private final AnalyticsPredictionTraceService predictionTraceService;
    private final AnalyticsBaselineFeatureService baselineFeatureService;

    /** Decides before the inference call whether the model may answer. */
    private record Gate(
        PredictionModelSelection.Selection selection,
        boolean disabled,
        boolean maintenanceOverlap,
        MaintenanceMlBehavior maintenanceBehavior
    ) {
        private boolean suppressed() {
            return (
                disabled ||
                (maintenanceOverlap && maintenanceBehavior == MaintenanceMlBehavior.SUPPRESS_ML) ||
                !selection.canaryIncluded() ||
                selection.incompatibility() != PredictionFallbackReason.NONE
            );
        }

        private PredictionAvailability availability(MlInferenceResponse response) {
            if (disabled) {
                return PredictionAvailability.DISABLED;
            }
            if (!selection.canaryIncluded()) {
                return PredictionAvailability.CANARY_NOT_INCLUDED;
            }
            if (selection.incompatibility() != PredictionFallbackReason.NONE) {
                return PredictionAvailability.INCOMPATIBLE_MODEL;
            }
            if (suppressed()) {
                return PredictionAvailability.SUPPRESSED_MAINTENANCE;
            }
            return response == null
                ? PredictionAvailability.UNAVAILABLE
                : PredictionAvailability.AVAILABLE;
        }

        private String reason() {
            if (disabled) {
                return "disabled";
            }
            return suppressed() ? "maintenance" : "";
        }
    }

    public PreparedPrediction prepare(
        AnalyticsInputReader.Input input,
        AnalyticsComputation.Computed calculated
    ) {
        var context = input.context();
        var policy = context.policy();
        var request = request(input, calculated);
        var gate = gate(context, request.selection());
        List<PredictionResult> computedPredictions = new ArrayList<>();
        MlInferenceResponse response = gate.suppressed() ? null : infer(input, request);
        if (policy.mode() == MlDeploymentMode.SHADOW && response != null) {
            computedPredictions.add(
                predictionTraceService.buildPredictionResult(
                    input.device(),
                    response,
                    input.now(),
                    input.inputHash(),
                    PredictionStatus.SHADOW,
                    policy,
                    true,
                    PredictionFallbackReason.NONE,
                    context.deviceType(),
                    request.selection().canaryIncluded()
                )
            );
            response = policy.fallbackEnabled() ? null : response;
        }
        PredictionResult result = primary(input, request, gate, response);
        computedPredictions.add(result);
        return new PreparedPrediction(result, List.copyOf(computedPredictions));
    }

    private record Request(
        Map<String, Object> metrics,
        List<MlExcludedInterval> excludedIntervals,
        MlInferenceBaseline baseline,
        MlInferenceRecentWindow recentWindow,
        PredictionModelSelection.Selection selection
    ) {}

    private Request request(
        AnalyticsInputReader.Input input,
        AnalyticsComputation.Computed calculated
    ) {
        var context = input.context();
        TelemetryChartResponse chart = calculated.primaryChart();
        BaselineStats baseline = calculated.primaryBaseline();
        String metric = chart == null ? "" : chart.metric();
        var excluded = context
            .windows()
            .stream()
            .filter(MaintenanceWindowReadModel::isExcludeFromMl)
            .toList();
        return new Request(
            metrics(calculated, metric, context.deviceType(), excluded),
            excluded
                .stream()
                .map(window ->
                    new MlExcludedInterval(
                        window.getMaintenanceWindowId(),
                        window.getStartAt(),
                        window.getEndAt(),
                        "MAINTENANCE"
                    )
                )
                .toList(),
            new MlInferenceBaseline(
                metric,
                baseline.sampleCount(),
                baseline.mean(),
                baseline.median(),
                baseline.p90(),
                baseline.min(),
                baseline.max()
            ),
            new MlInferenceRecentWindow(
                baseline.sampleCount(),
                (long) excluded.size(),
                input.from().toString(),
                input.to().toString()
            ),
            models.select(input.device(), context, metric)
        );
    }

    private MlInferenceResponse infer(AnalyticsInputReader.Input input, Request request) {
        return mlClient.requestPrediction(
            input.device(),
            input.now(),
            request.metrics(),
            request.excludedIntervals(),
            request.baseline(),
            request.recentWindow(),
            request.selection().preference()
        );
    }

    private Map<String, Object> metrics(
        AnalyticsComputation.Computed calculated,
        String metric,
        String deviceType,
        List<MaintenanceWindowReadModel> excluded
    ) {
        BaselineStats baseline = calculated.primaryBaseline();
        double latest = baselineFeatureService.latestValue(calculated.primaryChart());
        Map<String, Object> metrics = new HashMap<>();
        metrics.put("metric", metric);
        metrics.put("sampleCount", baseline.sampleCount());
        metrics.put("mean", baseline.mean());
        metrics.put("median", baseline.median());
        metrics.put("p90", baseline.p90());
        metrics.put("min", baseline.min());
        metrics.put("max", baseline.max());
        metrics.put("riskScore", calculated.risk().getScore());
        metrics.put("latestValue", latest);
        metrics.put("deviceType", deviceType == null ? "" : deviceType.trim());
        if (!metric.isBlank()) {
            metrics.put(metric, latest);
        }
        metrics.put(
            "maintenanceExcludedWindowIds",
            excluded
                .stream()
                .map(MaintenanceWindowReadModel::getMaintenanceWindowId)
                .map(UUID::toString)
                .toList()
        );
        return metrics;
    }

    private static Gate gate(
        AnalyticsResourceContext.Context context,
        PredictionModelSelection.Selection selection
    ) {
        var settings = context.settings();
        return new Gate(
            selection,
            !settings.mlEnabled() || settings.predictionMode() == PredictionMode.RULE_BASED_ONLY,
            context.windows().stream().anyMatch(MaintenanceWindowReadModel::isExcludeFromMl),
            settings.maintenanceBehavior()
        );
    }

    /** The answer that the device shows; the payload keeps how it came about. */
    private PredictionResult primary(
        AnalyticsInputReader.Input input,
        Request request,
        Gate gate,
        MlInferenceResponse response
    ) {
        var context = input.context();
        var policy = context.policy();
        boolean canaryIncluded = gate.selection().canaryIncluded();
        PredictionAvailability availability = gate.availability(response);
        PredictionFallbackReason fallbackReason = availability.fallbackReason(
            gate.selection().incompatibility(),
            policy.fallbackReason()
        );
        PredictionStatus predictionStatus =
            response == null || response.predictionStatus() == null
                ? PredictionStatus.fromAvailability(availability)
                : PredictionStatus.fromInference(response.predictionStatus());
        String responseInputHash =
            response == null || response.inputHash() == null || response.inputHash().isBlank()
                ? input.inputHash()
                : response.inputHash();
        PredictionResult result = predictionTraceService.buildPredictionResult(
            input.device(),
            response,
            input.now(),
            responseInputHash,
            predictionStatus,
            policy,
            false,
            fallbackReason,
            context.deviceType(),
            canaryIncluded
        );
        result.setStatus(predictionStatus);
        Map<String, Object> payload = predictionTraceService.predictionPayload(
            response,
            policy,
            predictionStatus,
            fallbackReason,
            false,
            responseInputHash,
            context.deviceType(),
            canaryIncluded
        );
        payload.put("availabilityStatus", availability);
        var generated = new MlInferenceRequest(
            input.device(),
            input.now(),
            request.metrics(),
            request.excludedIntervals(),
            request.baseline(),
            request.recentWindow(),
            request.selection().preference()
        );
        payload.put("generatedFeatureContract", generated.featureContract());
        payload.put("featureGenerationStatus", generated.featureGenerationStatus());
        payload.put("featureGenerationErrors", generated.featureGenerationErrors());
        payload.put(
            "requiredFeatureSchemaHash",
            string(gate.selection().preference().requiredFeatureSchemaHash())
        );
        payload.put(
            "requiredFeatureContractMetadataHash",
            string(gate.selection().preference().requiredFeatureContractMetadataHash())
        );
        payload.put(
            "generatedFeatureContractMetadataHash",
            string(generated.featureContract().get("contractMetadataHash"))
        );
        payload.put("confidence", response == null ? 0 : confidence(response, gate, context));
        payload.put("reason", gate.reason());
        payload.put("status", availability);
        result.setPredictionJson(predictionTraceService.writeJson(payload));
        return result;
    }

    private static double confidence(
        MlInferenceResponse response,
        Gate gate,
        AnalyticsResourceContext.Context context
    ) {
        boolean reduced =
            gate.maintenanceOverlap() &&
            gate.maintenanceBehavior() == MaintenanceMlBehavior.REDUCE_CONFIDENCE;
        return reduced
            ? response.confidence() * context.settings().confidenceWarningThreshold()
            : response.confidence();
    }

    private static String string(Object value) {
        return value == null ? "" : value.toString();
    }
}
