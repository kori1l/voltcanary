from collections.abc import Callable
from dataclasses import dataclass
from typing import Final

from app.schemas.inference import InferenceRequest, InferenceResponse, PredictionSignal
from app.schemas.inference_states import PredictionStatus, RiskLevel
from app.services.inference_responses import InferenceResponseFactory
from app.services.inference_values import MetricValueExtractor, recommended_actions, risk_level
from app.services.model_registry_service import MODEL_NAME, MODEL_STATUS, MODEL_TYPE, MODEL_VERSION

NORMAL_SIGNAL_SCORE: Final = 0.05
SCORE_DECIMAL_PLACES: Final = 4
MIN_SIGNAL_SCORE: Final = 0.15
MIN_SAFE_VOLTAGE_VOLTS: Final = 180
MAX_SAFE_VOLTAGE_VOLTS: Final = 260
HIGH_ABSOLUTE_SIGNAL_SCORE: Final = 0.85
MIN_WARNING_VOLTAGE_VOLTS: Final = 210
MAX_WARNING_VOLTAGE_VOLTS: Final = 245
WARNING_ABSOLUTE_SIGNAL_SCORE: Final = 0.45
HIGH_CURRENT_AMPS: Final = 32
WARNING_CURRENT_AMPS: Final = 20
HIGH_POWER_WATTS: Final = 5000
HIGH_POWER_SIGNAL_SCORE: Final = 0.9
WARNING_POWER_WATTS: Final = 2500
POWER_WARNING_SCORE: Final = 0.5
HIGH_ENERGY_GROWTH: Final = 3
HIGH_BASELINE_SIGNAL_SCORE: Final = 0.8
WARNING_ENERGY_GROWTH: Final = 1.5
ENERGY_WARNING_SCORE: Final = 0.4
WEAK_CONNECTIVITY_SCORE: Final = 0.55
INVALID_RELAY_SCORE: Final = 0.6
LOW_BASELINE_SCORE: Final = 0.6
BASELINE_MAX_MULTIPLIER: Final = 1.75
LARGE_BASELINE_DEVIATION_SCORE: Final = 0.75
MODERATE_BASELINE_DEVIATION_SCORE: Final = 0.35
ANOMALY_DEGRADATION_WEIGHT: Final = 0.7
MIN_RECENT_SAMPLES: Final = 5
SPARSE_SAMPLE_DEGRADATION_PENALTY: Final = 0.1
RISK_PERCENT_SCALE: Final = 100.0
BASE_CONFIDENCE: Final = 0.82
MISSING_BASELINE_CONFIDENCE_PENALTY: Final = 0.18
MISSING_CONTEXT_CONFIDENCE_PENALTY: Final = 0.08
MAX_EXCLUSION_CONFIDENCE_PENALTY: Final = 0.25
MAX_CONFIDENCE: Final = 0.95
MIN_RSSI_DBM: Final = -90
BASELINE_MIN_MULTIPLIER: Final = 0.5
MODERATE_BASELINE_DEVIATION_RATIO: Final = 0.5
MIN_CONFIDENCE: Final = 0.15
MIN_CONFIDENT_METRICS: Final = 3
EXCLUSION_DEGRADATION_PENALTY: Final = 0.05


@dataclass(frozen=True)
class AbsoluteSignalRule:
    applies_to: Callable[[str], bool]
    is_breached: Callable[[float], bool]
    score: float
    explanation: str


def _named(*parts: str) -> Callable[[str], bool]:
    return lambda metric: any(part in metric for part in parts)


def _is_energy_growth(metric: str) -> bool:
    return "energy" in metric and ("growth" in metric or "delta" in metric)


# The first breached rule wins, so the severe limit of a metric precedes its warning limit.
ABSOLUTE_SIGNAL_RULES: Final = (
    AbsoluteSignalRule(
        _named("voltage"),
        lambda value: value < MIN_SAFE_VOLTAGE_VOLTS or value > MAX_SAFE_VOLTAGE_VOLTS,
        HIGH_ABSOLUTE_SIGNAL_SCORE,
        "is outside the safe voltage range.",
    ),
    AbsoluteSignalRule(
        _named("voltage"),
        lambda value: value < MIN_WARNING_VOLTAGE_VOLTS or value > MAX_WARNING_VOLTAGE_VOLTS,
        WARNING_ABSOLUTE_SIGNAL_SCORE,
        "is near the voltage warning range.",
    ),
    AbsoluteSignalRule(
        _named("current"),
        lambda value: value > HIGH_CURRENT_AMPS,
        HIGH_ABSOLUTE_SIGNAL_SCORE,
        "exceeds the high current threshold.",
    ),
    AbsoluteSignalRule(
        _named("current"),
        lambda value: value > WARNING_CURRENT_AMPS,
        WARNING_ABSOLUTE_SIGNAL_SCORE,
        "is above the current warning threshold.",
    ),
    AbsoluteSignalRule(
        _named("power"),
        lambda value: value > HIGH_POWER_WATTS,
        HIGH_POWER_SIGNAL_SCORE,
        "indicates a severe power spike.",
    ),
    AbsoluteSignalRule(
        _named("power"),
        lambda value: value > WARNING_POWER_WATTS,
        POWER_WARNING_SCORE,
        "is above the power warning threshold.",
    ),
    AbsoluteSignalRule(
        _is_energy_growth,
        lambda value: value > HIGH_ENERGY_GROWTH,
        HIGH_BASELINE_SIGNAL_SCORE,
        "indicates abnormal energy growth.",
    ),
    AbsoluteSignalRule(
        _is_energy_growth,
        lambda value: value > WARNING_ENERGY_GROWTH,
        ENERGY_WARNING_SCORE,
        "indicates elevated energy growth.",
    ),
    AbsoluteSignalRule(
        _named("rssi"),
        lambda value: value < MIN_RSSI_DBM,
        WEAK_CONNECTIVITY_SCORE,
        "indicates weak connectivity.",
    ),
    AbsoluteSignalRule(
        _named("relay"),
        lambda value: value not in (0, 1),
        INVALID_RELAY_SCORE,
        "is not a normal relay state.",
    ),
)


class BaselineHeuristicScorer:
    def __init__(
        self,
        extractor: MetricValueExtractor | None = None,
        response_factory: InferenceResponseFactory | None = None,
    ) -> None:
        self.extractor = extractor or MetricValueExtractor()
        self.response_factory = response_factory or InferenceResponseFactory()

    def predict(self, request: InferenceRequest) -> InferenceResponse:
        metric_values = self.extractor.numeric_metrics(request.metrics)
        if not metric_values:
            return self.response_factory.insufficient_data_response(request)

        signals = self._signals(metric_values, request)
        anomaly_score = min(
            1.0, max((signal.score for signal in signals), default=NORMAL_SIGNAL_SCORE)
        )
        degradation_score = min(1.0, self._degradation_score(metric_values, request, anomaly_score))
        confidence = self._confidence(request, metric_values)
        current_risk_level = risk_level(max(anomaly_score, degradation_score))
        explanations = [signal.explanation for signal in signals] or [
            "Telemetry is within expected heuristic thresholds."
        ]

        return InferenceResponse(
            deviceId=request.device_id,
            modelVersionId=None,
            modelName=MODEL_NAME,
            modelVersion=MODEL_VERSION,
            modelType=MODEL_TYPE,
            modelStatus=MODEL_STATUS,
            predictionStatus=PredictionStatus.BASELINE_HEURISTIC,
            anomalyScore=round(anomaly_score, SCORE_DECIMAL_PLACES),
            degradationScore=round(degradation_score, SCORE_DECIMAL_PLACES),
            riskLevel=current_risk_level,
            confidence=round(confidence, SCORE_DECIMAL_PLACES),
            signals=signals,
            explanations=explanations,
            recommendedActions=recommended_actions(current_risk_level, signals),
            inputHash=self.response_factory.input_hash(request),
        )

    def _signals(
        self, values: dict[str, float], request: InferenceRequest
    ) -> list[PredictionSignal]:
        signals: list[PredictionSignal] = []
        for metric, value in values.items():
            score, explanation = self._absolute_signal(metric, value)
            baseline_score, baseline_explanation = self._baseline_signal(metric, value, request)
            if baseline_score > score:
                score = baseline_score
                explanation = baseline_explanation
            if score >= MIN_SIGNAL_SCORE:
                signals.append(
                    PredictionSignal(
                        metric=metric,
                        score=round(score, SCORE_DECIMAL_PLACES),
                        severity=risk_level(score),
                        explanation=explanation,
                    )
                )
        if not signals:
            metric_names = ", ".join(sorted(values))
            signals.append(
                PredictionSignal(
                    metric="telemetry",
                    score=NORMAL_SIGNAL_SCORE,
                    severity=RiskLevel.LOW,
                    explanation=f"Metrics {metric_names} are within expected heuristic ranges.",
                )
            )
        return signals

    def _absolute_signal(self, metric: str, value: float) -> tuple[float, str]:
        normalized = metric.lower()
        for rule in ABSOLUTE_SIGNAL_RULES:
            if rule.applies_to(normalized) and rule.is_breached(value):
                return rule.score, f"{metric}={value:g} {rule.explanation}"
        return NORMAL_SIGNAL_SCORE, f"{metric}={value:g} is within absolute heuristic thresholds."

    def _baseline_signal(
        self, metric: str, value: float, request: InferenceRequest
    ) -> tuple[float, str]:
        baseline = request.baseline
        if baseline is None:
            return 0.0, ""
        if (
            baseline.metric
            and baseline.metric != metric
            and request.metrics.get("metric") != metric
        ):
            return 0.0, ""
        baseline_max = baseline.max
        baseline_min = baseline.min
        baseline_mean = baseline.mean
        if baseline_max is not None and value > baseline_max * BASELINE_MAX_MULTIPLIER:
            return (
                HIGH_BASELINE_SIGNAL_SCORE,
                f"{metric}={value:g} is more than 75% above the recent baseline maximum.",
            )
        if (
            baseline_min is not None
            and baseline_min > 0
            and value < baseline_min * BASELINE_MIN_MULTIPLIER
        ):
            return (
                LOW_BASELINE_SCORE,
                f"{metric}={value:g} is less than half of the recent baseline minimum.",
            )
        if baseline_mean is not None and baseline_mean > 0:
            ratio = abs(value - baseline_mean) / baseline_mean
            if ratio > 1.0:
                return (
                    LARGE_BASELINE_DEVIATION_SCORE,
                    f"{metric}={value:g} deviates more than 100% from baseline mean.",
                )
            if ratio > MODERATE_BASELINE_DEVIATION_RATIO:
                return (
                    MODERATE_BASELINE_DEVIATION_SCORE,
                    f"{metric}={value:g} deviates more than 50% from baseline mean.",
                )
        return 0.0, ""

    def _degradation_score(
        self, values: dict[str, float], request: InferenceRequest, anomaly_score: float
    ) -> float:
        score = anomaly_score * ANOMALY_DEGRADATION_WEIGHT
        sample_count = request.recent_window.sample_count if request.recent_window else None
        if sample_count is not None and sample_count < MIN_RECENT_SAMPLES:
            score += SPARSE_SAMPLE_DEGRADATION_PENALTY
        if request.excluded_intervals:
            score += EXCLUSION_DEGRADATION_PENALTY
        if "riskScore" in values:
            score = max(score, min(1.0, values["riskScore"] / RISK_PERCENT_SCALE))
        return min(1.0, score)

    def _confidence(self, request: InferenceRequest, values: dict[str, float]) -> float:
        confidence = BASE_CONFIDENCE
        if request.baseline is None:
            confidence -= MISSING_BASELINE_CONFIDENCE_PENALTY
        if request.recent_window is None:
            confidence -= MISSING_CONTEXT_CONFIDENCE_PENALTY
        if len(values) < MIN_CONFIDENT_METRICS:
            confidence -= MISSING_CONTEXT_CONFIDENCE_PENALTY
        if request.excluded_intervals:
            confidence -= min(
                MAX_EXCLUSION_CONFIDENCE_PENALTY,
                MISSING_CONTEXT_CONFIDENCE_PENALTY * len(request.excluded_intervals),
            )
        return max(MIN_CONFIDENCE, min(MAX_CONFIDENCE, confidence))
