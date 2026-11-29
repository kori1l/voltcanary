import tempfile
from datetime import datetime, timedelta, timezone
from pathlib import Path

from app.schemas.inference import InferenceRequest
from app.schemas.training import TrainingRequest
from app.services.serving_cache import ServingArtifactCache
from app.tests.lifecycle_fixtures import (
    ArtifactRuntimeCase,
    _CountingArtifactStore,
    failure_row,
    sample_rows,
)


class ServingCacheTest(ArtifactRuntimeCase):
    def test_serving_artifact_cache_reuses_loaded_failure_pipeline(self) -> None:
        start = datetime(2026, 7, 30, tzinfo=timezone.utc)
        with tempfile.TemporaryDirectory() as directory:
            artifact_store = _CountingArtifactStore(
                directory, settings_provider=lambda: self.settings
            )
            run = self.training_service(artifact_store).start_training(
                TrainingRequest.model_validate(
                    {
                        "datasetVersionId": "dataset-failure-cache-hit-v1",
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
            artifact_store.load_model_bundle_calls = 0
            service = self.inference_service(
                artifact_store, ServingArtifactCache(artifact_store, max_entries=2, ttl_seconds=300)
            )
            request = InferenceRequest.model_validate(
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

            first = service.predict(request)
            second = service.predict(request)

            self.assertEqual(first.prediction_status, "TRAINED_MODEL")
            self.assertEqual(second.prediction_status, "TRAINED_MODEL")
            self.assertEqual(first.model_family, "FAILURE_PREDICTION")
            self.assertEqual(artifact_store.load_model_bundle_calls, 1)
            self.assertEqual(service.serving_cache.stats()["hits"], 1)

    def test_serving_artifact_cache_reuses_loaded_anomaly_pipeline(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            artifact_store = _CountingArtifactStore(
                directory, settings_provider=lambda: self.settings
            )
            run = self.training_service(artifact_store).start_training(
                TrainingRequest.model_validate(
                    {
                        "datasetVersionId": "dataset-cache-hit-v1",
                        "accountId": "account-1",
                        "sourceType": "INTERNAL_TELEMETRY",
                        "rows": sample_rows(),
                    }
                )
            )
            artifact_store.load_model_bundle_calls = 0
            service = self.inference_service(
                artifact_store,
                ServingArtifactCache(artifact_store, max_entries=2, ttl_seconds=300),
            )
            request = InferenceRequest.model_validate(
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

            first = service.predict(request)
            second = service.predict(request)

            self.assertEqual(first.prediction_status, "TRAINED_MODEL")
            self.assertEqual(second.prediction_status, "TRAINED_MODEL")
            self.assertEqual(artifact_store.load_model_bundle_calls, 1)
            self.assertEqual(service.serving_cache.stats()["hits"], 1)
            self.assertEqual(service.serving_cache.stats()["misses"], 1)

    def test_serving_artifact_cache_reloads_when_artifact_hash_changes(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            artifact_store = _CountingArtifactStore(
                directory, settings_provider=lambda: self.settings
            )
            run = self.training_service(artifact_store).start_training(
                TrainingRequest.model_validate(
                    {
                        "datasetVersionId": "dataset-cache-reload-v1",
                        "accountId": "account-1",
                        "sourceType": "INTERNAL_TELEMETRY",
                        "rows": sample_rows(),
                    }
                )
            )
            loaded = artifact_store.load_model_bundle(run.manifest_uri or "", run.artifact_hash)
            model_payload = dict(loaded["files"]["model.json"], version="cache-reload-version")
            manifest = dict(loaded["manifest"])
            manifest.pop("artifactHash", None)
            bundle = artifact_store.save_model_bundle(
                "model-cache-reload",
                model_payload,
                manifest,
                {
                    "model.joblib": loaded["files"]["model.joblib"],
                    "preprocessor.json": loaded["files"]["preprocessor.json"],
                },
            )
            artifact_store.load_model_bundle_calls = 0
            service = self.inference_service(
                artifact_store, ServingArtifactCache(artifact_store, max_entries=2, ttl_seconds=300)
            )

            first = service.predict(
                self._artifact_request(
                    run.model_version_id, run.manifest_uri, run.artifact_uri, run.artifact_hash
                )
            )
            second = service.predict(
                self._artifact_request(
                    run.model_version_id,
                    bundle["manifestUri"],
                    bundle["artifactUri"],
                    bundle["artifactHash"],
                )
            )

            self.assertEqual(first.prediction_status, "TRAINED_MODEL")
            self.assertEqual(second.prediction_status, "TRAINED_MODEL")
            self.assertEqual(artifact_store.load_model_bundle_calls, 2)

    def test_serving_artifact_cache_does_not_cache_corrupted_artifact_loads(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            artifact_store = _CountingArtifactStore(
                directory, settings_provider=lambda: self.settings
            )
            run = self.training_service(artifact_store).start_training(
                TrainingRequest.model_validate(
                    {
                        "datasetVersionId": "dataset-cache-corrupt-v1",
                        "accountId": "account-1",
                        "sourceType": "INTERNAL_TELEMETRY",
                        "rows": sample_rows(),
                    }
                )
            )
            artifact_path = Path(directory) / (run.artifact_uri or "").removeprefix(
                "artifact://local/"
            )
            artifact_path.write_bytes(b"corrupted")
            artifact_store.load_model_bundle_calls = 0
            service = self.inference_service(
                artifact_store, ServingArtifactCache(artifact_store, max_entries=2, ttl_seconds=300)
            )
            request = self._artifact_request(
                run.model_version_id, run.manifest_uri, run.artifact_uri, run.artifact_hash
            )

            first = service.predict(request)
            second = service.predict(request)

            self.assertEqual(first.prediction_status, "MODEL_UNAVAILABLE")
            self.assertEqual(second.prediction_status, "MODEL_UNAVAILABLE")
            self.assertEqual(artifact_store.load_model_bundle_calls, 2)
            self.assertEqual(service.serving_cache.stats()["loadFailures"], 2)
            self.assertEqual(service.serving_cache.stats()["cacheSize"], 0)

    def test_serving_artifact_cache_evicts_least_recent_entry_at_capacity(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            artifact_store = _CountingArtifactStore(
                directory, settings_provider=lambda: self.settings
            )
            first_run = self.training_service(artifact_store).start_training(
                TrainingRequest.model_validate(
                    {
                        "datasetVersionId": "dataset-cache-evict-a-v1",
                        "accountId": "account-1",
                        "sourceType": "INTERNAL_TELEMETRY",
                        "rows": sample_rows(),
                    }
                )
            )
            second_run = self.training_service(artifact_store).start_training(
                TrainingRequest.model_validate(
                    {
                        "datasetVersionId": "dataset-cache-evict-b-v1",
                        "accountId": "account-1",
                        "sourceType": "INTERNAL_TELEMETRY",
                        "rows": sample_rows(),
                    }
                )
            )
            artifact_store.load_model_bundle_calls = 0
            service = self.inference_service(
                artifact_store, ServingArtifactCache(artifact_store, max_entries=1, ttl_seconds=300)
            )

            service.predict(
                self._artifact_request(
                    first_run.model_version_id,
                    first_run.manifest_uri,
                    first_run.artifact_uri,
                    first_run.artifact_hash,
                )
            )
            service.predict(
                self._artifact_request(
                    second_run.model_version_id,
                    second_run.manifest_uri,
                    second_run.artifact_uri,
                    second_run.artifact_hash,
                )
            )
            service.predict(
                self._artifact_request(
                    first_run.model_version_id,
                    first_run.manifest_uri,
                    first_run.artifact_uri,
                    first_run.artifact_hash,
                )
            )

            self.assertEqual(artifact_store.load_model_bundle_calls, 3)
            self.assertEqual(service.serving_cache.stats()["evictions"], 2)
            self.assertEqual(service.serving_cache.stats()["cacheSize"], 1)
