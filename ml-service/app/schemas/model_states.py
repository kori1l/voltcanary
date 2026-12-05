from enum import StrEnum


class RuntimeModelType(StrEnum):
    BASELINE_HEURISTIC = "baseline_heuristic"
    TRAINED_TABULAR_ANOMALY = "trained_tabular_anomaly"
    TRAINED_FAILURE_PREDICTION = "trained_failure_prediction"
