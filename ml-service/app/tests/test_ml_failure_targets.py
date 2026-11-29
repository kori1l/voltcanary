from datetime import datetime, timedelta, timezone

from app.models.failure_target import FailureTargetBuilder
from app.schemas.training import MetricRow, TrainingRequest
from app.tests.failure_fixtures import (
    EXPECTED_FAILURE_FIXTURE_SUMMARY,
    FAILURE_FIXTURE_DATASET_VERSION_ID,
    known_failure_outcome_rows,
    known_failure_training_request,
)
from app.tests.lifecycle_fixtures import ArtifactRuntimeCase


class FailureTargetsTest(ArtifactRuntimeCase):
    def test_failure_target_builder_constructs_horizon_targets_from_generated_labels(self) -> None:
        start = datetime(2026, 7, 30, tzinfo=timezone.utc)
        rows = [
            MetricRow.model_validate(
                {
                    "timestamp": start.isoformat(),
                    "deviceId": "device-1",
                    "metric": "rollingMean",
                    "value": 120.0,
                    "metadata": {
                        "featureRowId": "row-positive",
                        "failureWithinHorizon": True,
                        "failureOutcomeType": "CONFIRMED_FAILURE",
                        "horizonDays": 14,
                    },
                }
            ),
            MetricRow.model_validate(
                {
                    "timestamp": start.isoformat(),
                    "deviceId": "device-1",
                    "metric": "baselineDeviationRatio",
                    "value": 1.8,
                    "metadata": {
                        "featureRowId": "row-positive",
                        "failureWithinHorizon": True,
                        "failureOutcomeType": "CONFIRMED_FAILURE",
                        "horizonDays": 14,
                    },
                }
            ),
            MetricRow.model_validate(
                {
                    "timestamp": (start + timedelta(hours=1)).isoformat(),
                    "deviceId": "device-1",
                    "metric": "rollingMean",
                    "value": 100.0,
                    "metadata": {
                        "featureRowId": "row-normal",
                        "failureWithinHorizon": False,
                        "failureOutcomeType": "NORMAL",
                        "horizonDays": 14,
                    },
                }
            ),
            MetricRow.model_validate(
                {
                    "timestamp": (start + timedelta(hours=2)).isoformat(),
                    "deviceId": "device-1",
                    "metric": "rollingMean",
                    "value": 90.0,
                    "metadata": {
                        "featureRowId": "row-maintenance",
                        "failureWithinHorizon": False,
                        "failureOutcomeType": "MAINTENANCE",
                        "horizonDays": 14,
                    },
                }
            ),
        ]
        request = TrainingRequest(
            datasetVersionId="dataset-failure-v1",
            accountId="account-1",
            sourceType="INTERNAL_TELEMETRY",
            modelFamily="FAILURE_PREDICTION",
            failureHorizonDays=14,
            rows=rows,
        )

        samples = FailureTargetBuilder().build(request)
        summary = FailureTargetBuilder().summary(samples)

        self.assertEqual(len(samples), 3)
        self.assertEqual([sample.target for sample in samples], [1, 0, None])
        self.assertEqual(samples[0].features["rollingMean"], 120.0)
        self.assertEqual(samples[0].features["baselineDeviationRatio"], 1.8)
        self.assertEqual(samples[2].exclusion_reason, "MAINTENANCE")
        self.assertEqual(summary["failurePositiveLabels"], 1.0)
        self.assertEqual(summary["failureNegativeLabels"], 1.0)
        self.assertEqual(summary["failureExcludedSamples"], 1.0)

    def test_known_failure_fixture_dataset_has_expected_outcomes(self) -> None:
        request = known_failure_training_request()

        samples = FailureTargetBuilder().build(request)
        summary = FailureTargetBuilder().summary(samples)

        self.assertEqual(request.dataset_version_id, FAILURE_FIXTURE_DATASET_VERSION_ID)
        self.assertEqual(len(known_failure_outcome_rows()), 12)
        self.assertEqual(summary, EXPECTED_FAILURE_FIXTURE_SUMMARY)
        self.assertEqual([sample.target for sample in samples], [1, 0, 1, 0, 1, 0])
        self.assertEqual({sample.horizon_days for sample in samples}, {14})
        self.assertEqual(samples[0].features["rollingMean"], 120.0)
        self.assertEqual(samples[0].features["baselineDeviationRatio"], 1.8)
        self.assertEqual(samples[0].lead_time_days, 5.0)
