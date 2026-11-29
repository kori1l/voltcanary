import tempfile
from pathlib import Path

from app.schemas.training import MetricRow, TrainingRequest
from app.services.feature_service import FeatureService
from app.tests.lifecycle_fixtures import ArtifactRuntimeCase, sample_rows


class AnomalyTrainingTest(ArtifactRuntimeCase):
    def test_feature_generation_is_deterministic_for_same_schema(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            service = FeatureService(self.artifact_store(directory))
            rows = [MetricRow.model_validate(row) for row in sample_rows()]

            first = service.generate_snapshot("dataset-v1", rows)
            second = service.generate_snapshot("dataset-v1", list(reversed(rows)))

            self.assertEqual(first.feature_schema_hash, second.feature_schema_hash)
            self.assertEqual(first.row_count, len(rows))
            self.assertTrue(first.artifact_uri.startswith("artifact://local/features-"))

    def test_training_persists_evaluation_metrics_and_artifact(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            artifact_store = self.artifact_store(directory)
            service = self.training_service(artifact_store)
            request = TrainingRequest.model_validate(
                {
                    "datasetVersionId": "dataset-internal-v1",
                    "accountId": "account-1",
                    "sourceType": "INTERNAL_TELEMETRY",
                    "rows": sample_rows(),
                }
            )

            run = service.start_training(request)
            self.assertEqual(run.status, "SUCCEEDED")
            self.assertIsNotNone(run.model_version_id)
            self.assertTrue((run.artifact_hash or "").startswith("sha256:"))
            self.assertTrue((run.artifact_uri or "").endswith("/model.joblib"))
            self.assertTrue((run.manifest_uri or "").startswith("artifact://local/model-"))
            self.assertGreater(run.artifact_size_bytes or 0, 0)
            self.assertGreater(run.metrics["trainingRows"], 0)
            self.assertGreater(run.metrics["validationRows"], 0)
            self.assertEqual(
                run.metrics["trainingRows"] + run.metrics["validationRows"],
                float(len(sample_rows())),
            )
            self.assertIn("validationAnomalyScore", run.metrics)
            bundle = artifact_store.load_model_bundle(run.manifest_uri or "", run.artifact_hash)
            artifact = bundle["files"]["model.json"]
            self.assertIn("metricStats", artifact)
            self.assertEqual(artifact["modelType"], "trained_tabular_anomaly")
            self.assertEqual(artifact["datasetVersionId"], "dataset-internal-v1")
            manifest = bundle["manifest"]
            self.assertEqual(manifest["artifactFormat"], "voltcanary-model-bundle-v1")
            self.assertEqual(manifest["modelVersionId"], run.model_version_id)
            self.assertEqual(manifest["datasetVersionId"], "dataset-internal-v1")
            self.assertEqual(
                manifest["featureSchemaHash"], run.feature_snapshot.feature_schema_hash
            )
            self.assertEqual(bundle["files"]["model.json"]["modelVersionId"], run.model_version_id)
            self.assertIsInstance(bundle["files"]["model.joblib"], bytes)
            self.assertEqual(
                bundle["files"]["preprocessor.json"]["preprocessorType"],
                "tabular-metric-robust-scaler",
            )

    def test_training_rejects_empty_dataset(self) -> None:
        service = self.training_service()
        request = TrainingRequest.model_validate(
            {
                "datasetVersionId": "dataset-empty",
                "accountId": "account-1",
                "sourceType": "EXTERNAL_IMPORT",
                "rows": [],
            }
        )

        run = service.start_training(request)

        self.assertEqual(run.status, "FAILED")
        self.assertIn("at least one metric row", run.failure_reason or "")

    def test_training_retry_with_same_idempotency_key_returns_existing_artifact(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            service = self.training_service(self.artifact_store(directory))
            request = TrainingRequest.model_validate(
                {
                    "trainingRunId": "run-idempotent-1",
                    "idempotencyKey": "ml-training:run-idempotent-1",
                    "artifactBundleId": "model-run-idempotent-1",
                    "datasetVersionId": "dataset-idempotent-v1",
                    "accountId": "account-1",
                    "sourceType": "INTERNAL_TELEMETRY",
                    "rows": sample_rows(),
                }
            )

            first = service.start_training(request)
            second = service.start_training(request)

            self.assertEqual(first.status, "SUCCEEDED")
            self.assertEqual(second.model_version_id, first.model_version_id)
            self.assertEqual(second.artifact_uri, first.artifact_uri)
            self.assertEqual(len(list((Path(directory)).glob("model-run-idempotent-1"))), 1)

    def test_training_cancellation_before_artifact_promotion_returns_canceled(self) -> None:
        service = self.training_service()
        request = TrainingRequest.model_validate(
            {
                "trainingRunId": "run-canceled-1",
                "idempotencyKey": "ml-training:run-canceled-1",
                "artifactBundleId": "model-run-canceled-1",
                "datasetVersionId": "dataset-canceled-v1",
                "accountId": "account-1",
                "sourceType": "INTERNAL_TELEMETRY",
                "cancellationRequested": True,
                "rows": sample_rows(),
            }
        )

        run = service.start_training(request)

        self.assertEqual(run.status, "CANCELED")
        self.assertEqual(run.training_run_id, "run-canceled-1")
        self.assertIsNone(run.artifact_uri)

    def test_training_timeout_before_artifact_promotion_returns_failed(self) -> None:
        service = self.training_service()
        request = TrainingRequest.model_validate(
            {
                "trainingRunId": "run-timeout-1",
                "idempotencyKey": "ml-training:run-timeout-1",
                "artifactBundleId": "model-run-timeout-1",
                "datasetVersionId": "dataset-timeout-v1",
                "accountId": "account-1",
                "sourceType": "INTERNAL_TELEMETRY",
                "trainingTimeoutSeconds": 0,
                "rows": sample_rows(),
            }
        )

        run = service.start_training(request)

        self.assertEqual(run.status, "FAILED")
        self.assertIn("timeout", run.failure_reason or "")
        self.assertIsNone(run.artifact_uri)
