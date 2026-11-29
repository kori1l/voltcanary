import tempfile
from datetime import datetime, timedelta, timezone

from app.schemas.inference import InferenceRequest
from app.schemas.training import TrainingRequest
from app.tests.lifecycle_fixtures import ArtifactRuntimeCase, failure_row


class FailureInferenceTest(ArtifactRuntimeCase):
    def test_failure_model_inference_returns_failure_risk_fields(self) -> None:
        start = datetime(2026, 7, 30, tzinfo=timezone.utc)
        with tempfile.TemporaryDirectory() as directory:
            artifact_store = self.artifact_store(directory)
            training_service = self.training_service(artifact_store)
            run = training_service.start_training(
                TrainingRequest.model_validate(
                    {
                        "datasetVersionId": "dataset-failure-inference-v1",
                        "accountId": "account-1",
                        "sourceType": "INTERNAL_TELEMETRY",
                        "modelFamily": "FAILURE_PREDICTION",
                        "failureHorizonDays": 14,
                        "rows": [
                            failure_row(
                                start,
                                "row-positive",
                                "rollingMean",
                                120.0,
                                True,
                                "CONFIRMED_FAILURE",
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
            )
            self.registry.clear()

            response = self.inference_service(artifact_store).predict(
                InferenceRequest.model_validate(
                    {
                        "deviceId": "device-1",
                        "metrics": {"rollingMean": 118.0, "baselineDeviationRatio": 1.7},
                        "modelPreference": {
                            "modelVersionId": run.model_version_id,
                            "manifestUri": run.manifest_uri,
                            "artifactUri": run.artifact_uri,
                            "artifactHash": run.artifact_hash,
                            "modelStatus": "APPROVED",
                            "allowBaselineHeuristic": False,
                        },
                    }
                )
            )

            self.assertEqual(response.prediction_status, "TRAINED_MODEL")
            self.assertEqual(response.model_family, "FAILURE_PREDICTION")
            self.assertEqual(response.anomaly_score, 0.0)
            self.assertEqual(response.degradation_score, 0.0)
            self.assertEqual(response.failure_horizon_days, 14)
            self.assertIsNotNone(response.failure_risk_score)
            self.assertIsNotNone(response.failure_risk_band)
            self.assertGreater(response.confidence, 0.35)
            self.assertTrue(response.risk_drivers)
            self.assertEqual(
                response.training_data_window["datasetVersionId"], "dataset-failure-inference-v1"
            )
            self.assertIn("sklearn-logistic-regression-failure-v1", response.explanations[0])

    def test_failure_model_inference_scores_online_feature_vector(self) -> None:
        start = datetime(2026, 7, 30, tzinfo=timezone.utc)
        with tempfile.TemporaryDirectory() as directory:
            artifact_store = self.artifact_store(directory)
            training_service = self.training_service(artifact_store)
            run = training_service.start_training(
                TrainingRequest.model_validate(
                    {
                        "datasetVersionId": "dataset-failure-online-features-v1",
                        "accountId": "account-1",
                        "sourceType": "INTERNAL_TELEMETRY",
                        "modelFamily": "FAILURE_PREDICTION",
                        "failureHorizonDays": 14,
                        "rows": [
                            failure_row(
                                start,
                                "row-positive",
                                "rollingMean",
                                120.0,
                                True,
                                "CONFIRMED_FAILURE",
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
            )

            response = self.inference_service(artifact_store).predict(
                InferenceRequest.model_validate(
                    {
                        "deviceId": "device-1",
                        "metrics": {"metric": "activePowerW", "latestValue": 118.0},
                        "featureVector": {"rollingMean": 118.0, "baselineDeviationRatio": 1.7},
                        "featureGenerationStatus": "READY",
                        "modelPreference": {
                            "modelVersionId": run.model_version_id,
                            "manifestUri": run.manifest_uri,
                            "artifactUri": run.artifact_uri,
                            "artifactHash": run.artifact_hash,
                            "modelStatus": "APPROVED",
                            "allowBaselineHeuristic": False,
                        },
                    }
                )
            )

            self.assertEqual(response.prediction_status, "TRAINED_MODEL")
            self.assertEqual(response.model_family, "FAILURE_PREDICTION")
            self.assertEqual(response.model_version_id, run.model_version_id)
            self.assertIsNotNone(response.failure_risk_score)

    def test_failure_model_inference_loads_by_model_version_id_from_registry(self) -> None:
        start = datetime(2026, 7, 30, tzinfo=timezone.utc)
        with tempfile.TemporaryDirectory() as directory:
            artifact_store = self.artifact_store(directory)
            training_service = self.training_service(artifact_store)
            run = training_service.start_training(
                TrainingRequest.model_validate(
                    {
                        "datasetVersionId": "dataset-failure-registry-v1",
                        "accountId": "account-1",
                        "sourceType": "INTERNAL_TELEMETRY",
                        "modelFamily": "FAILURE_PREDICTION",
                        "failureHorizonDays": 14,
                        "rows": [
                            failure_row(
                                start,
                                "row-positive",
                                "rollingMean",
                                120.0,
                                True,
                                "CONFIRMED_FAILURE",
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
            )

            response = self.inference_service(artifact_store).predict(
                InferenceRequest.model_validate(
                    {
                        "deviceId": "device-1",
                        "metrics": {"rollingMean": 118.0, "baselineDeviationRatio": 1.7},
                        "modelPreference": {
                            "modelVersionId": run.model_version_id,
                            "allowBaselineHeuristic": False,
                        },
                    }
                )
            )

            self.assertEqual(response.prediction_status, "TRAINED_MODEL")
            self.assertEqual(response.model_version_id, run.model_version_id)
            self.assertEqual(response.model_family, "FAILURE_PREDICTION")
            self.assertEqual(response.model_type, "trained_failure_prediction")
            self.assertEqual(response.anomaly_score, 0.0)
            self.assertEqual(response.degradation_score, 0.0)
            self.assertIsNotNone(response.failure_risk_score)
            self.assertTrue(response.risk_drivers)

    def test_failure_model_inference_returns_features_unavailable_for_missing_feature_columns(
        self,
    ) -> None:
        start = datetime(2026, 7, 30, tzinfo=timezone.utc)
        with tempfile.TemporaryDirectory() as directory:
            artifact_store = self.artifact_store(directory)
            training_service = self.training_service(artifact_store)
            run = training_service.start_training(
                TrainingRequest.model_validate(
                    {
                        "datasetVersionId": "dataset-failure-missing-feature-v1",
                        "accountId": "account-1",
                        "sourceType": "INTERNAL_TELEMETRY",
                        "modelFamily": "FAILURE_PREDICTION",
                        "failureHorizonDays": 14,
                        "rows": [
                            failure_row(
                                start,
                                "row-positive",
                                "rollingMean",
                                120.0,
                                True,
                                "CONFIRMED_FAILURE",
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
            )

            response = self.inference_service(artifact_store).predict(
                InferenceRequest.model_validate(
                    {
                        "deviceId": "device-1",
                        "metrics": {"rollingMean": 118.0},
                        "modelPreference": {
                            "modelVersionId": run.model_version_id,
                            "manifestUri": run.manifest_uri,
                            "artifactUri": run.artifact_uri,
                            "artifactHash": run.artifact_hash,
                            "allowBaselineHeuristic": False,
                        },
                    }
                )
            )

            self.assertEqual(response.prediction_status, "FEATURES_UNAVAILABLE")
            self.assertEqual(response.model_family, "FAILURE_PREDICTION")
            self.assertIn("baselineDeviationRatio", response.explanations[0])

    def test_failure_model_inference_returns_insufficient_labels_from_artifact_gates(self) -> None:
        start = datetime(2026, 7, 30, tzinfo=timezone.utc)
        with tempfile.TemporaryDirectory() as directory:
            artifact_store = self.artifact_store(directory)
            training_service = self.training_service(artifact_store)
            run = training_service.start_training(
                TrainingRequest.model_validate(
                    {
                        "datasetVersionId": "dataset-failure-insufficient-label-runtime-v1",
                        "accountId": "account-1",
                        "sourceType": "INTERNAL_TELEMETRY",
                        "modelFamily": "FAILURE_PREDICTION",
                        "failureHorizonDays": 14,
                        "rows": [
                            failure_row(
                                start,
                                "row-positive",
                                "rollingMean",
                                120.0,
                                True,
                                "CONFIRMED_FAILURE",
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
            )
            loaded = artifact_store.load_model_bundle(run.manifest_uri or "", run.artifact_hash)
            artifact = dict(loaded["files"]["model.json"])
            gates = dict(artifact["approvalGates"])
            gates["criteria"] = [
                {**gate, "passed": False} if gate["name"] == "minimum_positive_labels" else gate
                for gate in gates["criteria"]
            ]
            gates["status"] = "NEEDS_REVIEW"
            gates["promotionEligible"] = False
            artifact["approvalGates"] = gates
            manifest = dict(loaded["manifest"])
            bundle = artifact_store.save_model_bundle(
                "model-insufficient-label-runtime",
                artifact,
                manifest,
                {
                    "model.joblib": loaded["files"]["model.joblib"],
                    "preprocessor.json": loaded["files"]["preprocessor.json"],
                },
            )

            response = self.inference_service(artifact_store).predict(
                InferenceRequest.model_validate(
                    {
                        "deviceId": "device-1",
                        "metrics": {"rollingMean": 118.0, "baselineDeviationRatio": 1.7},
                        "modelPreference": {
                            "modelVersionId": run.model_version_id,
                            "manifestUri": bundle["manifestUri"],
                            "artifactUri": bundle["artifactUri"],
                            "artifactHash": bundle["artifactHash"],
                            "allowBaselineHeuristic": False,
                        },
                    }
                )
            )

            self.assertEqual(response.prediction_status, "INSUFFICIENT_LABELS")
            self.assertEqual(response.model_family, "FAILURE_PREDICTION")
            self.assertEqual(response.training_data_window["approvalStatus"], "NEEDS_REVIEW")
            self.assertIn("confirmed failure", response.explanations[0])
