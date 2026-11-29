import tempfile
from pathlib import Path

from app.schemas.inference import InferenceRequest
from app.schemas.training import MetricRow, TrainingRequest
from app.services.feature_service import FeatureService
from app.tests.lifecycle_fixtures import (
    ArtifactRuntimeCase,
    _FailingVerifyArtifactStore,
    _FakeS3Client,
    sample_rows,
)


class ArtifactRuntimeTest(ArtifactRuntimeCase):
    def test_feature_artifact_loading_rejects_schema_drift(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            artifact_store = self.artifact_store(directory)
            service = FeatureService(artifact_store)
            rows = [MetricRow.model_validate(row) for row in sample_rows()]
            snapshot = service.generate_snapshot("dataset-v1", rows)
            artifact = artifact_store.load_json(snapshot.artifact_uri)
            artifact["features"]["new_column"] = 1.0
            artifact_store.save_json(
                snapshot.artifact_uri.removeprefix("artifact://local/").removesuffix(".json"),
                artifact,
            )

            with self.assertRaisesRegex(ValueError, "schema hash"):
                service.load_snapshot_artifact(snapshot.artifact_uri)

    def test_artifact_store_verifies_model_bundle_hashes(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            artifact_store = self.artifact_store(directory)
            bundle = artifact_store.save_model_bundle(
                "model-round-trip",
                {"metricStats": {"voltage": {"mean": 230.0}}},
                {
                    "modelVersionId": "model-version-1",
                    "modelFamily": "ANOMALY_DETECTION",
                    "algorithm": "baseline-statistical-anomaly-v1",
                    "featureSchemaHash": "sha256:feature",
                    "trainingRunId": "run-1",
                    "datasetVersionId": "dataset-version-1",
                    "runtime": {"python": "test"},
                    "supportedMetrics": ["voltage"],
                    "supportedDeviceTypes": [],
                    "inferenceInputContract": {"requiredFields": ["deviceId", "metrics"]},
                },
            )

            self.assertTrue(
                artifact_store.verify_model_bundle(bundle["manifestUri"], bundle["artifactHash"])
            )
            loaded = artifact_store.load_model_bundle(bundle["manifestUri"], bundle["artifactHash"])
            self.assertEqual(loaded["manifest"]["modelVersionId"], "model-version-1")
            self.assertEqual(loaded["files"]["model.json"]["metricStats"]["voltage"]["mean"], 230.0)

    def test_s3_artifact_store_round_trips_model_bundle(self) -> None:
        artifact_store = self.artifact_store()
        artifact_store.store = "s3"
        artifact_store.bucket = "model-artifacts"
        artifact_store._s3_client = _FakeS3Client()
        artifact_store._s3_client.create_bucket("model-artifacts")

        bundle = artifact_store.save_model_bundle(
            "model-s3-round-trip",
            {"metricStats": {"current": {"mean": 5.0}}},
            {
                "modelVersionId": "model-version-s3",
                "modelFamily": "ANOMALY_DETECTION",
                "algorithm": "sklearn-isolation-forest-v1",
                "featureSchemaHash": "sha256:feature",
                "trainingRunId": "run-1",
                "datasetVersionId": "dataset-version-1",
                "runtime": {"python": "test"},
                "supportedMetrics": ["current"],
                "supportedDeviceTypes": [],
                "inferenceInputContract": {"requiredFields": ["deviceId", "metrics"]},
            },
            {"model.joblib": b"serialized-model"},
        )

        self.assertTrue(
            bundle["artifactUri"].startswith("s3://model-artifacts/model-s3-round-trip/")
        )
        loaded = artifact_store.load_model_bundle(bundle["manifestUri"], bundle["artifactHash"])
        self.assertEqual(loaded["manifest"]["modelVersionId"], "model-version-s3")
        self.assertEqual(loaded["files"]["model.json"]["metricStats"]["current"]["mean"], 5.0)
        self.assertEqual(loaded["files"]["model.joblib"], b"serialized-model")

    def test_partial_artifact_bundle_is_removed_when_verification_fails(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            artifact_store = _FailingVerifyArtifactStore(
                directory, settings_provider=lambda: self.settings
            )
            service = self.training_service(artifact_store)
            request = TrainingRequest.model_validate(
                {
                    "trainingRunId": "run-partial-1",
                    "idempotencyKey": "ml-training:run-partial-1",
                    "artifactBundleId": "model-run-partial-1",
                    "datasetVersionId": "dataset-partial-v1",
                    "accountId": "account-1",
                    "sourceType": "INTERNAL_TELEMETRY",
                    "rows": sample_rows(),
                }
            )

            with self.assertRaisesRegex(RuntimeError, "forced verification failure"):
                service.start_training(request)

            self.assertFalse((Path(directory) / "model-run-partial-1").exists())

    def test_inference_loads_model_from_artifact_metadata_without_registry(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            artifact_store = self.artifact_store(directory)
            training_service = self.training_service(artifact_store)
            request = TrainingRequest.model_validate(
                {
                    "datasetVersionId": "dataset-approved-model-v1",
                    "accountId": "account-1",
                    "sourceType": "INTERNAL_TELEMETRY",
                    "rows": sample_rows(),
                }
            )
            run = training_service.start_training(request)
            self.registry.clear()

            response = self.inference_service(artifact_store).predict(
                InferenceRequest.model_validate(
                    {
                        "deviceId": "device-1",
                        "metrics": {"voltage": 245.0, "activePowerW": 1400.0, "current": 8.0},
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
            self.assertEqual(response.model_version_id, run.model_version_id)
            self.assertEqual(response.model_status, "APPROVED")
            self.assertGreater(response.confidence, 0.5)

    def test_inference_returns_model_unavailable_when_runtime_artifact_is_missing(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            artifact_store = self.artifact_store(directory)
            training_service = self.training_service(artifact_store)
            request = TrainingRequest.model_validate(
                {
                    "datasetVersionId": "dataset-missing-artifact-v1",
                    "accountId": "account-1",
                    "sourceType": "INTERNAL_TELEMETRY",
                    "rows": sample_rows(),
                }
            )
            run = training_service.start_training(request)
            artifact_path = Path(directory) / (run.artifact_uri or "").removeprefix(
                "artifact://local/"
            )
            artifact_path.unlink()

            response = self.inference_service(artifact_store).predict(
                InferenceRequest.model_validate(
                    {
                        "deviceId": "device-1",
                        "metrics": {"voltage": 245.0, "activePowerW": 1400.0, "current": 8.0},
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

            self.assertEqual(response.prediction_status, "MODEL_UNAVAILABLE")
            self.assertEqual(response.model_version_id, run.model_version_id)
