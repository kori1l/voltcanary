from typing import Any, Final

from app.models.tabular_anomaly_model import TabularAnomalyModel
from app.schemas.inference import InferenceRequest, InferenceResponse, PredictionSignal
from app.schemas.inference_states import PredictionStatus
from app.services.inference_responses import InferenceResponseFactory
from app.services.inference_values import recommended_actions, risk_level
from app.services.runtime_metadata import ModelIdentity

MIN_SIGNAL_SCORE: Final = 0.15
SCORE_DECIMAL_PLACES: Final = 4
ANOMALY_DEGRADATION_WEIGHT: Final = 0.75
MAX_CONFIDENCE: Final = 0.95
BASE_CONFIDENCE: Final = 0.7
CONFIDENCE_PER_METRIC: Final = 0.04


class AnomalyModelScorer:
    def __init__(self, response_factory: InferenceResponseFactory | None = None) -> None:
        self.response_factory = response_factory or InferenceResponseFactory()

    def predict(
        self,
        request: InferenceRequest,
        model: ModelIdentity,
        artifact: dict[str, Any],
        pipeline: Any,
        metric_values: dict[str, float],
    ) -> InferenceResponse | None:
        model_scores = TabularAnomalyModel.score_with_pipeline(pipeline, metric_values)
        metric_scores = model_scores["metricScores"]
        scores = list(metric_scores.values())
        signals: list[PredictionSignal] = []
        for metric, score in metric_scores.items():
            value = metric_values[metric]
            stats = artifact.get("metricStats", {}).get(metric)
            if stats is None:
                continue
            if score >= MIN_SIGNAL_SCORE:
                signals.append(
                    PredictionSignal(
                        metric=metric,
                        score=round(score, SCORE_DECIMAL_PLACES),
                        severity=risk_level(score),
                        explanation=f"{metric}={value:g} was scored against trained model {model.version}.",
                    )
                )

        if not scores:
            if request.model_preference and not request.model_preference.allow_baseline_heuristic:
                return self.response_factory.model_incompatible_response(request, model)
            return None

        anomaly_score = min(1.0, max(scores))
        current_risk_level = risk_level(anomaly_score)
        if not signals:
            signals.append(
                PredictionSignal(
                    metric="telemetry",
                    score=round(anomaly_score, SCORE_DECIMAL_PLACES),
                    severity=current_risk_level,
                    explanation=f"Telemetry matched trained model {model.version} within expected range.",
                )
            )
        return InferenceResponse(
            deviceId=request.device_id,
            modelVersionId=model.model_version_id,
            modelName=model.name,
            modelVersion=model.version,
            modelType=model.model_type,
            modelStatus=model.status,
            predictionStatus=PredictionStatus.TRAINED_MODEL,
            anomalyScore=round(anomaly_score, SCORE_DECIMAL_PLACES),
            degradationScore=round(
                anomaly_score * ANOMALY_DEGRADATION_WEIGHT, SCORE_DECIMAL_PLACES
            ),
            riskLevel=current_risk_level,
            confidence=round(
                min(MAX_CONFIDENCE, BASE_CONFIDENCE + CONFIDENCE_PER_METRIC * len(scores)),
                SCORE_DECIMAL_PLACES,
            ),
            signals=signals,
            explanations=[signal.explanation for signal in signals],
            recommendedActions=recommended_actions(current_risk_level, signals),
            inputHash=self.response_factory.input_hash(request),
        )
