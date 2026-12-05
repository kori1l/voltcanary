from enum import StrEnum
from typing import TypedDict


class FailureRiskBand(StrEnum):
    LOW = "LOW"
    MEDIUM = "MEDIUM"
    HIGH = "HIGH"
    CRITICAL = "CRITICAL"


class RiskDriverDirection(StrEnum):
    INCREASES_RISK = "increases_risk"
    DECREASES_RISK = "decreases_risk"
    MODEL_IMPORTANCE = "model_importance"


class FailureModelAlgorithm(StrEnum):
    LOGISTIC_REGRESSION = "sklearn-logistic-regression-failure-v1"
    RANDOM_FOREST = "sklearn-random-forest-failure-v1"


class FailureEstimatorType(StrEnum):
    LOGISTIC_REGRESSION = "logistic_regression"
    RANDOM_FOREST = "random_forest"


class FailureRiskDriverValue(TypedDict):
    feature: str
    value: float
    weight: float
    contribution: float
    direction: RiskDriverDirection
