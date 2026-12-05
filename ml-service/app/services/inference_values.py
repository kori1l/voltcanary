import math
from typing import Any, Final

from app.schemas.inference import PredictionSignal
from app.schemas.inference_states import RiskLevel

CRITICAL_RISK_THRESHOLD: Final = 0.85
HIGH_RISK_THRESHOLD: Final = 0.65
MEDIUM_RISK_THRESHOLD: Final = 0.35


def risk_level(score: float) -> RiskLevel:
    if score >= CRITICAL_RISK_THRESHOLD:
        return RiskLevel.CRITICAL
    if score >= HIGH_RISK_THRESHOLD:
        return RiskLevel.HIGH
    if score >= MEDIUM_RISK_THRESHOLD:
        return RiskLevel.MEDIUM
    return RiskLevel.LOW


def recommended_actions(
    current_risk_level: RiskLevel, signals: list[PredictionSignal]
) -> list[str]:
    if current_risk_level in {RiskLevel.HIGH, RiskLevel.CRITICAL}:
        return ["Inspect device load and electrical conditions for the signaled metrics."]
    if current_risk_level == RiskLevel.MEDIUM:
        return ["Monitor signaled metrics and compare against the next baseline window."]
    return ["Continue normal monitoring."]


class MetricValueExtractor:
    def numeric_metrics(self, metrics: dict[str, Any]) -> dict[str, float]:
        values: dict[str, float] = {}
        for key, value in metrics.items():
            if isinstance(value, bool):
                values[key] = 1.0 if value else 0.0
            elif isinstance(value, int | float) and math.isfinite(float(value)):
                values[key] = float(value)
        return values
