import math
from io import BytesIO
from typing import Any, Final

import joblib

from app.models.failure_target import (
    EXCLUDED_OUTCOMES,
    NEGATIVE_OUTCOMES,
    POSITIVE_OUTCOMES,
    FailureTargetSample,
)
from app.schemas.failure_states import (
    FailureEstimatorType,
    FailureModelAlgorithm,
    FailureRiskBand,
    FailureRiskDriverValue,
    RiskDriverDirection,
)
from app.schemas.model_states import RuntimeModelType

MIN_POSITIVE_LABELS: Final = 1
MIN_NEGATIVE_LABELS: Final = 1
POSITIVE_TARGET_LABEL: Final = 1
NEGATIVE_TARGET_LABEL: Final = 0
POSITIVE_PROBABILITY_COLUMN: Final = 1
OBSERVATION_ROW: Final = 0
COEFFICIENT_ROW: Final = 0
MIN_PROBABILITY: Final = 0.0
MAX_PROBABILITY: Final = 1.0
DEFAULT_DRIVER_LIMIT: Final = 5
DRIVER_DECIMAL_PLACES: Final = 6
NEUTRAL_FEATURE_VALUE: Final = 0.0
ZERO_CONTRIBUTION: Final = 0.0
CRITICAL_FAILURE_PROBABILITY: Final = 0.8
HIGH_FAILURE_PROBABILITY: Final = 0.6
MEDIUM_FAILURE_PROBABILITY: Final = 0.35
MODEL_STEP: Final = "model"
VECTORIZER_STEP: Final = "vectorizer"
SCALER_STEP: Final = "scaler"
SCORING_PROFILE: Final = "sklearn-classifier-probability-v1"
PREPROCESSOR_PROFILE: Final = "dict-vectorizer-standard-scaler-v1"
RUNTIME_LOADER_PROFILE: Final = "sklearn-joblib-dict-vectorizer-v1"
LOGISTIC_MAX_ITERATIONS: Final = 1000
MODEL_RANDOM_SEED: Final = 42
LOGISTIC_CLASS_WEIGHT: Final = "balanced"
LOGISTIC_SOLVER: Final = "liblinear"
FOREST_CLASS_WEIGHT: Final = "balanced_subsample"
FOREST_MAX_DEPTH: Final = 8
FOREST_MIN_LEAF_SAMPLES: Final = 1
FOREST_ESTIMATOR_COUNT: Final = 200
FOREST_WORKER_COUNT: Final = 1


class FailurePredictionModel:
    LOGISTIC_REGRESSION_ALGORITHM = FailureModelAlgorithm.LOGISTIC_REGRESSION
    RANDOM_FOREST_ALGORITHM = FailureModelAlgorithm.RANDOM_FOREST
    SUPPORTED_ALGORITHMS = {LOGISTIC_REGRESSION_ALGORITHM, RANDOM_FOREST_ALGORITHM}
    algorithm = LOGISTIC_REGRESSION_ALGORITHM
    model_type = RuntimeModelType.TRAINED_FAILURE_PREDICTION
    artifact_contract_version = "failure-prediction-artifact-v1"

    def __init__(self, algorithm: str | None = None) -> None:
        resolved_algorithm = algorithm or self.LOGISTIC_REGRESSION_ALGORITHM
        if resolved_algorithm not in self.SUPPORTED_ALGORITHMS:
            supported = ", ".join(sorted(self.SUPPORTED_ALGORITHMS))
            raise ValueError(
                f"Unsupported FAILURE_PREDICTION algorithm: {resolved_algorithm}. Supported: {supported}"
            )
        self.algorithm = FailureModelAlgorithm(resolved_algorithm)
        self.pipeline: Any | None = None
        self.feature_columns: list[str] = []
        self.horizon_days: int | None = None
        self.training_samples = 0
        self.positive_labels = 0
        self.negative_labels = 0

    def fit(self, samples: list[FailureTargetSample]) -> None:
        usable = [sample for sample in samples if sample.target is not None and sample.features]
        positives = sum(1 for sample in usable if sample.target == POSITIVE_TARGET_LABEL)
        negatives = sum(1 for sample in usable if sample.target == NEGATIVE_TARGET_LABEL)
        if positives < MIN_POSITIVE_LABELS:
            raise ValueError(
                "FAILURE_PREDICTION training requires at least one positive failure label"
            )
        if negatives < MIN_NEGATIVE_LABELS:
            raise ValueError(
                "FAILURE_PREDICTION training requires at least one negative non-failure label"
            )

        from sklearn.feature_extraction import DictVectorizer
        from sklearn.pipeline import Pipeline

        x = [sample.features for sample in usable]
        y = [int(sample.target) for sample in usable]
        self.pipeline = Pipeline(
            [
                (VECTORIZER_STEP, DictVectorizer(sparse=False, sort=True)),
                *self._estimator_steps(),
            ]
        )
        self.pipeline.fit(x, y)
        vectorizer = self.pipeline.named_steps[VECTORIZER_STEP]
        self.feature_columns = list(vectorizer.feature_names_)
        self.horizon_days = usable[OBSERVATION_ROW].horizon_days
        self.training_samples = len(usable)
        self.positive_labels = positives
        self.negative_labels = negatives

    def predict(self, features: dict[str, float]) -> dict[str, Any]:
        if self.pipeline is None:
            raise ValueError("failure prediction model has not been fitted")
        probability = float(
            self.pipeline.predict_proba([features])[OBSERVATION_ROW][POSITIVE_PROBABILITY_COLUMN]
        )
        if not math.isfinite(probability):
            raise ValueError("Failure prediction probability must be finite")
        risk_drivers = self.risk_drivers(features)
        return {
            "failureRiskScore": max(MIN_PROBABILITY, min(MAX_PROBABILITY, probability)),
            "failureRiskBand": self.risk_band(probability),
            "riskDrivers": risk_drivers,
        }

    def risk_drivers(
        self, features: dict[str, float], limit: int = DEFAULT_DRIVER_LIMIT
    ) -> list[FailureRiskDriverValue]:
        if self.pipeline is None:
            return []
        vector = self.pipeline.named_steps[VECTORIZER_STEP].transform([features])
        scaler = self.pipeline.named_steps.get(SCALER_STEP)
        transformed = scaler.transform(vector) if scaler is not None else vector
        weights = self._feature_weights()
        drivers: list[FailureRiskDriverValue] = []
        for index, name in enumerate(self.feature_columns):
            value = float(features.get(name, NEUTRAL_FEATURE_VALUE))
            weight = float(weights.get(name, ZERO_CONTRIBUTION))
            # Coefficients apply to standardized inputs. Forest importances are global,
            # dimensionless importance values, not signed per-observation effects.
            contribution = (
                weight * float(transformed[OBSERVATION_ROW][index])
                if self.algorithm == self.LOGISTIC_REGRESSION_ALGORITHM
                else weight
            )
            drivers.append(
                {
                    "feature": name,
                    "value": float(value),
                    "weight": round(weight, DRIVER_DECIMAL_PLACES),
                    "contribution": round(contribution, DRIVER_DECIMAL_PLACES),
                    "direction": self._driver_direction(contribution),
                }
            )
        return sorted(drivers, key=lambda item: abs(float(item["contribution"])), reverse=True)[
            :limit
        ]

    def serialized_pipeline(self) -> bytes:
        if self.pipeline is None:
            raise ValueError("failure prediction model has not been fitted")
        buffer = BytesIO()
        joblib.dump(self.pipeline, buffer)
        return buffer.getvalue()

    def survives_serialization(self, features: dict[str, float]) -> bool:
        """Load the saved form and compare one prediction with the fitted model."""
        try:
            restored = self.load_pipeline(self.serialized_pipeline())
            restored_score = self.score_with_pipeline(restored, features)["failureRiskScore"]
        except Exception:  # Damaged pickle data can raise any exception type.
            return False
        return math.isclose(restored_score, self.predict(features)["failureRiskScore"])

    @staticmethod
    def load_pipeline(payload: bytes) -> Any:
        return joblib.load(BytesIO(payload))

    @staticmethod
    def score_with_pipeline(pipeline: Any, features: dict[str, float]) -> dict[str, Any]:
        estimator = pipeline.named_steps[MODEL_STEP]
        algorithm = (
            FailurePredictionModel.RANDOM_FOREST_ALGORITHM
            if hasattr(estimator, "feature_importances_")
            else FailurePredictionModel.LOGISTIC_REGRESSION_ALGORITHM
        )
        model = FailurePredictionModel(algorithm)
        model.pipeline = pipeline
        vectorizer = pipeline.named_steps[VECTORIZER_STEP]
        model.feature_columns = list(vectorizer.feature_names_)
        return model.predict(features)

    def model_payload(self) -> dict[str, Any]:
        return {
            "artifactContractVersion": self.artifact_contract_version,
            "algorithm": self.algorithm,
            "modelType": self.model_type,
            "modelFamily": "FAILURE_PREDICTION",
            "scoring": SCORING_PROFILE,
            "estimatorType": self._estimator_type(),
            "featureColumns": self.feature_columns,
            "failureHorizonDays": self.horizon_days,
            "trainingSamples": self.training_samples,
            "positiveLabels": self.positive_labels,
            "negativeLabels": self.negative_labels,
            "targetContract": self.target_contract_payload(),
        }

    def preprocessor_payload(
        self, dataset_version_id: str, feature_schema_hash: str
    ) -> dict[str, Any]:
        return {
            "artifactContractVersion": self.artifact_contract_version,
            "preprocessorType": PREPROCESSOR_PROFILE,
            "runtimeLoader": RUNTIME_LOADER_PROFILE,
            "modelFamily": "FAILURE_PREDICTION",
            "modelType": self.model_type,
            "algorithm": self.algorithm,
            "datasetVersionId": dataset_version_id,
            "featureSchemaHash": feature_schema_hash,
            "featureColumns": self.feature_columns,
            "failureHorizonDays": self.horizon_days,
            "trainingSamples": self.training_samples,
            "positiveLabels": self.positive_labels,
            "negativeLabels": self.negative_labels,
            "targetContract": self.target_contract_payload(),
        }

    def target_contract_payload(self) -> dict[str, Any]:
        return {
            "targetColumn": "failureWithinHorizon",
            "outcomeColumn": "failureOutcomeType",
            "horizonColumn": "horizonDays",
            "positiveOutcomes": sorted(POSITIVE_OUTCOMES),
            "negativeOutcomes": sorted(NEGATIVE_OUTCOMES),
            "excludedOutcomes": sorted(EXCLUDED_OUTCOMES),
        }

    @staticmethod
    def risk_band(score: float) -> FailureRiskBand:
        if score >= CRITICAL_FAILURE_PROBABILITY:
            return FailureRiskBand.CRITICAL
        if score >= HIGH_FAILURE_PROBABILITY:
            return FailureRiskBand.HIGH
        if score >= MEDIUM_FAILURE_PROBABILITY:
            return FailureRiskBand.MEDIUM
        return FailureRiskBand.LOW

    def _estimator_steps(self) -> list[tuple[str, Any]]:
        if self.algorithm == self.LOGISTIC_REGRESSION_ALGORITHM:
            from sklearn.linear_model import LogisticRegression
            from sklearn.preprocessing import StandardScaler

            return [
                (SCALER_STEP, StandardScaler()),
                (
                    MODEL_STEP,
                    LogisticRegression(
                        class_weight=LOGISTIC_CLASS_WEIGHT,
                        max_iter=LOGISTIC_MAX_ITERATIONS,
                        random_state=MODEL_RANDOM_SEED,
                        solver=LOGISTIC_SOLVER,
                    ),
                ),
            ]
        from sklearn.ensemble import RandomForestClassifier

        return [
            (
                MODEL_STEP,
                RandomForestClassifier(
                    class_weight=FOREST_CLASS_WEIGHT,
                    max_depth=FOREST_MAX_DEPTH,
                    min_samples_leaf=FOREST_MIN_LEAF_SAMPLES,
                    n_estimators=FOREST_ESTIMATOR_COUNT,
                    n_jobs=FOREST_WORKER_COUNT,
                    random_state=MODEL_RANDOM_SEED,
                ),
            )
        ]

    def _feature_weights(self) -> dict[str, float]:
        if self.pipeline is None:
            return {}
        estimator = self.pipeline.named_steps[MODEL_STEP]
        if hasattr(estimator, "coef_"):
            values = list(estimator.coef_[COEFFICIENT_ROW])
            return dict(zip(self.feature_columns, values, strict=False))
        if hasattr(estimator, "feature_importances_"):
            values = list(estimator.feature_importances_)
            return dict(zip(self.feature_columns, values, strict=False))
        return {}

    def _driver_direction(self, contribution: float) -> RiskDriverDirection:
        if self.algorithm == self.LOGISTIC_REGRESSION_ALGORITHM:
            return (
                RiskDriverDirection.INCREASES_RISK
                if contribution >= ZERO_CONTRIBUTION
                else RiskDriverDirection.DECREASES_RISK
            )
        return RiskDriverDirection.MODEL_IMPORTANCE

    def _estimator_type(self) -> FailureEstimatorType:
        if self.algorithm == self.LOGISTIC_REGRESSION_ALGORITHM:
            return FailureEstimatorType.LOGISTIC_REGRESSION
        return FailureEstimatorType.RANDOM_FOREST
