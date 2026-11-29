import tempfile
from datetime import datetime, timedelta, timezone

from app.schemas.training import TrainingRequest
from app.tests.failure_fixtures import (
    known_failure_outcome_rows,
    known_failure_training_request,
)
from app.tests.lifecycle_fixtures import ArtifactRuntimeCase, failure_row


class FailureTrainingTest(ArtifactRuntimeCase):
    def test_failure_training_fits_logistic_baseline_and_persists_artifact(self) -> None:
        start = datetime(2026, 7, 30, tzinfo=timezone.utc)
        with tempfile.TemporaryDirectory() as directory:
            artifact_store = self.artifact_store(directory)
            service = self.training_service(artifact_store)
            request = TrainingRequest.model_validate(
                {
                    "datasetVersionId": "dataset-failure-v1",
                    "accountId": "account-1",
                    "sourceType": "INTERNAL_TELEMETRY",
                    "modelFamily": "FAILURE_PREDICTION",
                    "failureHorizonDays": 14,
                    "rows": [
                        failure_row(
                            start, "row-positive", "rollingMean", 120.0, True, "CONFIRMED_FAILURE"
                        ),
                        failure_row(
                            start,
                            "row-positive",
                            "baselineDeviationRatio",
                            1.8,
                            True,
                            "CONFIRMED_FAILURE",
                        ),
                        failure_row(
                            start + timedelta(hours=1),
                            "row-normal",
                            "rollingMean",
                            90.0,
                            False,
                            "NORMAL",
                        ),
                        failure_row(
                            start + timedelta(hours=1),
                            "row-normal",
                            "baselineDeviationRatio",
                            0.9,
                            False,
                            "NORMAL",
                        ),
                    ],
                }
            )

            run = service.start_training(request)

            self.assertEqual(run.status, "SUCCEEDED")
            self.assertEqual(run.metrics["failureTargetSamples"], 2.0)
            self.assertEqual(run.metrics["failurePositiveLabels"], 1.0)
            self.assertTrue((run.artifact_hash or "").startswith("sha256:"))
            bundle = artifact_store.load_model_bundle(run.manifest_uri or "", run.artifact_hash)
            manifest = bundle["manifest"]
            file_entries = {entry["path"]: entry for entry in manifest["files"]}
            self.assertEqual(manifest["artifactContractVersion"], "failure-prediction-artifact-v1")
            self.assertEqual(manifest["modelFamily"], "FAILURE_PREDICTION")
            self.assertEqual(manifest["featureSchemaHash"], "sha256:failure-fixture")
            self.assertEqual(
                set(file_entries),
                {"model.json", "model.joblib", "model-card.json", "preprocessor.json"},
            )
            self.assertTrue(file_entries["model.joblib"]["sha256"].startswith("sha256:"))
            self.assertEqual(file_entries["model-card.json"]["contentType"], "application/json")
            self.assertEqual(file_entries["preprocessor.json"]["contentType"], "application/json")
            model_artifact = bundle["files"]["model.json"]
            self.assertEqual(
                model_artifact["artifactContractVersion"], "failure-prediction-artifact-v1"
            )
            self.assertEqual(model_artifact["modelType"], "trained_failure_prediction")
            self.assertEqual(model_artifact["modelFamily"], "FAILURE_PREDICTION")
            self.assertEqual(model_artifact["failureHorizonDays"], 14)
            self.assertEqual(
                model_artifact["targetContract"]["targetColumn"], "failureWithinHorizon"
            )
            self.assertIn("CONFIRMED_FAILURE", model_artifact["targetContract"]["positiveOutcomes"])
            self.assertEqual(
                model_artifact["approvalGates"]["approvalGateVersion"], "failure-approval-gates-v1"
            )
            self.assertEqual(
                model_artifact["approvalGates"]["profileId"], "failure-production-default"
            )
            self.assertEqual(
                model_artifact["approvalGates"]["profileVersion"], "2026-08-approval-v1"
            )
            self.assertEqual(
                model_artifact["approvalGates"]["thresholdSource"], "ml-service-default-config"
            )
            self.assertEqual(model_artifact["approvalGates"]["status"], "NEEDS_REVIEW")
            self.assertFalse(model_artifact["approvalGates"]["promotionEligible"])
            self.assertIn(
                "time_based_evaluation_available",
                {gate["name"] for gate in model_artifact["approvalGates"]["criteria"]},
            )
            preprocessor = bundle["files"]["preprocessor.json"]
            self.assertEqual(preprocessor["preprocessorType"], "dict-vectorizer-standard-scaler-v1")
            self.assertEqual(preprocessor["runtimeLoader"], "sklearn-joblib-dict-vectorizer-v1")
            self.assertEqual(preprocessor["algorithm"], "sklearn-logistic-regression-failure-v1")
            self.assertEqual(preprocessor["datasetVersionId"], "dataset-failure-v1")
            self.assertEqual(preprocessor["featureSchemaHash"], "sha256:failure-fixture")
            self.assertEqual(preprocessor["featureColumns"], model_artifact["featureColumns"])
            self.assertEqual(preprocessor["targetContract"], model_artifact["targetContract"])
            model_card = bundle["files"]["model-card.json"]
            self.assertEqual(model_card["modelCardVersion"], "failure-prediction-model-card-v1")
            self.assertEqual(model_card["modelVersionId"], run.model_version_id)
            self.assertEqual(model_card["modelFamily"], "FAILURE_PREDICTION")
            self.assertEqual(model_card["intendedUse"]["predictionHorizonDays"], 14)
            self.assertEqual(model_card["trainingData"]["datasetVersionId"], "dataset-failure-v1")
            self.assertEqual(model_card["target"], model_artifact["targetContract"])
            self.assertEqual(model_card["approvalGates"], model_artifact["approvalGates"])
            self.assertIn(
                "Rule-based risk remains separate from supervised failure risk.",
                model_card["limitations"],
            )
            self.assertIsInstance(bundle["files"]["model.joblib"], bytes)

    def test_failure_training_fits_random_forest_candidate(self) -> None:
        start = datetime(2026, 7, 30, tzinfo=timezone.utc)
        with tempfile.TemporaryDirectory() as directory:
            artifact_store = self.artifact_store(directory)
            service = self.training_service(artifact_store)
            request = TrainingRequest.model_validate(
                {
                    "datasetVersionId": "dataset-failure-rf-v1",
                    "accountId": "account-1",
                    "sourceType": "INTERNAL_TELEMETRY",
                    "modelFamily": "FAILURE_PREDICTION",
                    "algorithm": "sklearn-random-forest-failure-v1",
                    "failureHorizonDays": 14,
                    "rows": [
                        failure_row(
                            start, "row-positive", "rollingMean", 120.0, True, "CONFIRMED_FAILURE"
                        ),
                        failure_row(
                            start,
                            "row-positive",
                            "baselineDeviationRatio",
                            1.8,
                            True,
                            "CONFIRMED_FAILURE",
                        ),
                        failure_row(
                            start + timedelta(hours=1),
                            "row-normal",
                            "rollingMean",
                            90.0,
                            False,
                            "NORMAL",
                        ),
                        failure_row(
                            start + timedelta(hours=1),
                            "row-normal",
                            "baselineDeviationRatio",
                            0.9,
                            False,
                            "NORMAL",
                        ),
                    ],
                }
            )

            run = service.start_training(request)

            self.assertEqual(run.status, "SUCCEEDED")
            self.assertTrue(
                (run.model_version or "").startswith("sklearn-random-forest-failure-v1-")
            )
            bundle = artifact_store.load_model_bundle(run.manifest_uri or "", run.artifact_hash)
            artifact = bundle["files"]["model.json"]
            self.assertEqual(artifact["algorithm"], "sklearn-random-forest-failure-v1")
            self.assertEqual(artifact["estimatorType"], "random_forest")
            self.assertEqual(artifact["modelType"], "trained_failure_prediction")

    def test_failure_training_stores_time_based_evaluation_metrics(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            artifact_store = self.artifact_store(directory)
            service = self.training_service(artifact_store)
            request = known_failure_training_request(
                dataset_version_id="dataset-failure-evaluation-v1"
            )

            run = service.start_training(request)

            self.assertEqual(run.status, "SUCCEEDED")
            self.assertEqual(run.metrics["failureTrainingSplitSamples"], 4.0)
            self.assertEqual(run.metrics["failureValidationSamples"], 2.0)
            self.assertIn("failurePrecision", run.metrics)
            self.assertIn("failureRecall", run.metrics)
            self.assertIn("failureF1", run.metrics)
            self.assertIn("failurePrAuc", run.metrics)
            self.assertIn("failureFalseAlertsPerDeviceMonth", run.metrics)
            self.assertIn("failureAverageLeadTimeDays", run.metrics)
            self.assertEqual(run.metrics["failureBaselinePositiveRate"], 0.5)
            self.assertIn("failureBaselineF1", run.metrics)
            self.assertIn("failureBaselinePrAuc", run.metrics)
            self.assertIn("failureBaselineFalseAlertsPerDeviceMonth", run.metrics)
            self.assertIn("failurePrAucLift", run.metrics)
            self.assertIn("failureF1Lift", run.metrics)
            self.assertEqual(run.metrics["approvalGateProfileId"], "failure-production-default")
            self.assertEqual(run.metrics["approvalGateProfileVersion"], "2026-08-approval-v1")
            self.assertIn("approvalGates", run.metrics)
            bundle = artifact_store.load_model_bundle(run.manifest_uri or "", run.artifact_hash)
            self.assertEqual(
                bundle["manifest"]["approvalGates"]["profileId"], "failure-production-default"
            )
            self.assertEqual(bundle["manifest"]["evaluation"]["strategy"], "time_based_holdout")
            self.assertEqual(bundle["manifest"]["evaluation"]["status"], "EVALUATED")
            self.assertEqual(
                bundle["manifest"]["evaluation"]["baseline"]["name"],
                "training-positive-rate-baseline-v1",
            )
            self.assertEqual(bundle["manifest"]["approvalGates"]["status"], "PASSED")
            self.assertTrue(bundle["manifest"]["approvalGates"]["promotionEligible"])
            self.assertEqual(bundle["files"]["model.json"]["evaluation"]["status"], "EVALUATED")
            self.assertEqual(bundle["files"]["model.json"]["evaluation"]["baseline"]["score"], 0.5)
            self.assertEqual(bundle["files"]["model.json"]["approvalGates"]["status"], "PASSED")
            self.assertEqual(
                bundle["files"]["model.json"]["metrics"]["failureValidationSamples"], 2.0
            )
            model_card = bundle["files"]["model-card.json"]
            self.assertEqual(model_card["evaluation"]["status"], "EVALUATED")
            self.assertEqual(
                model_card["evaluation"]["baseline"]["name"], "training-positive-rate-baseline-v1"
            )
            self.assertEqual(model_card["evaluation"]["metrics"]["failureValidationSamples"], 2.0)
            gate_names = {gate["name"] for gate in model_card["approvalGates"]["criteria"]}
            self.assertIn("minimum_positive_labels", gate_names)
            self.assertIn("artifact_load_test", gate_names)
            self.assertEqual(model_card["approvalGates"]["status"], "PASSED")

    def test_failure_training_applies_custom_approval_gate_profile(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            artifact_store = self.artifact_store(directory)
            service = self.training_service(artifact_store)
            request = TrainingRequest.model_validate(
                {
                    "datasetVersionId": "dataset-failure-strict-profile-v1",
                    "accountId": "account-1",
                    "sourceType": "INTERNAL_TELEMETRY",
                    "modelFamily": "FAILURE_PREDICTION",
                    "failureHorizonDays": 14,
                    "approvalGateProfile": {
                        "profileId": "strict-failure-canary",
                        "profileVersion": "v2",
                        "thresholdSource": "analytics-service-config",
                        "minimumPrecision": 1.1,
                        "minimumRecall": 0.6,
                        "minimumPrAuc": 0.6,
                        "maximumFalseAlertsPerDeviceMonth": 10.0,
                        "minimumLeadTimeDays": 1.0,
                    },
                    "rows": known_failure_outcome_rows(),
                }
            )

            run = service.start_training(request)

            self.assertEqual(run.status, "SUCCEEDED")
            gates = run.metrics["approvalGates"]
            self.assertEqual(gates["profileId"], "strict-failure-canary")
            self.assertEqual(gates["profileVersion"], "v2")
            self.assertEqual(gates["thresholdSource"], "analytics-service-config")
            self.assertEqual(gates["status"], "NEEDS_REVIEW")
            precision_gate = next(
                gate for gate in gates["criteria"] if gate["name"] == "minimum_precision"
            )
            self.assertEqual(precision_gate["threshold"], 1.1)
            self.assertFalse(precision_gate["passed"])

    def test_failure_training_rejects_insufficient_positive_labels(self) -> None:
        start = datetime(2026, 7, 30, tzinfo=timezone.utc)
        service = self.training_service()
        request = TrainingRequest.model_validate(
            {
                "datasetVersionId": "dataset-failure-no-positive-v1",
                "accountId": "account-1",
                "sourceType": "INTERNAL_TELEMETRY",
                "modelFamily": "FAILURE_PREDICTION",
                "failureHorizonDays": 14,
                "minimumPositiveLabels": 1,
                "rows": [
                    failure_row(start, "row-normal", "rollingMean", 90.0, False, "NORMAL"),
                    failure_row(
                        start + timedelta(hours=1),
                        "row-normal-2",
                        "rollingMean",
                        95.0,
                        False,
                        "NORMAL",
                    ),
                ],
            }
        )

        run = service.start_training(request)

        self.assertEqual(run.status, "FAILED")
        self.assertEqual(run.metrics["failurePositiveLabels"], 0.0)
        self.assertIn("Insufficient positive failure labels", run.failure_reason or "")

    def test_failure_training_rejects_missing_negative_class(self) -> None:
        start = datetime(2026, 7, 30, tzinfo=timezone.utc)
        service = self.training_service()
        request = TrainingRequest.model_validate(
            {
                "datasetVersionId": "dataset-failure-no-negative-v1",
                "accountId": "account-1",
                "sourceType": "INTERNAL_TELEMETRY",
                "modelFamily": "FAILURE_PREDICTION",
                "failureHorizonDays": 14,
                "rows": [
                    failure_row(
                        start, "row-positive", "rollingMean", 120.0, True, "CONFIRMED_FAILURE"
                    ),
                    failure_row(
                        start + timedelta(hours=1),
                        "row-positive-2",
                        "rollingMean",
                        130.0,
                        True,
                        "CONFIRMED_FAILURE",
                    ),
                ],
            }
        )

        run = service.start_training(request)

        self.assertEqual(run.status, "FAILED")
        self.assertEqual(run.metrics["failureNegativeLabels"], 0.0)
        self.assertIn("Insufficient negative non-failure labels", run.failure_reason or "")

    def test_failure_training_rejects_low_label_coverage_gate(self) -> None:
        start = datetime(2026, 7, 30, tzinfo=timezone.utc)
        service = self.training_service()
        request = TrainingRequest.model_validate(
            {
                "datasetVersionId": "dataset-failure-low-coverage-v1",
                "accountId": "account-1",
                "sourceType": "INTERNAL_TELEMETRY",
                "modelFamily": "FAILURE_PREDICTION",
                "failureHorizonDays": 14,
                "minimumLabelCoverage": 0.8,
                "rows": [
                    failure_row(
                        start, "row-positive", "rollingMean", 120.0, True, "CONFIRMED_FAILURE"
                    ),
                    failure_row(
                        start + timedelta(hours=1),
                        "row-normal",
                        "rollingMean",
                        90.0,
                        False,
                        "NORMAL",
                    ),
                    failure_row(
                        start + timedelta(hours=2),
                        "row-unlabeled",
                        "rollingMean",
                        95.0,
                        False,
                        "MAINTENANCE",
                    ),
                ],
            }
        )

        run = service.start_training(request)

        self.assertEqual(run.status, "FAILED")
        self.assertEqual(run.metrics["labelCoverage"], 0.666667)
        self.assertIn("Insufficient failure label coverage", run.failure_reason or "")
