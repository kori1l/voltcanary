from fastapi.testclient import TestClient

from app.main import create_app
from app.runtime import MlRuntime
from app.tests.ml_fixtures import MlTestCase


class ApplicationIsolationTest(MlTestCase):
    def test_inference_rejects_an_unsupported_runtime_preference(self):
        response = self.client.post(
            "/inference",
            json={
                "deviceId": "device-1",
                "metrics": {},
                "modelPreference": {"modelType": "gradient_boosted_tree"},
            },
        )
        self.assertEqual(response.status_code, 400)
        self.assertEqual(
            response.json()["detail"][0]["loc"],
            ["body", "modelPreference", "modelType"],
        )
        self.assertEqual(response.json()["detail"][0]["type"], "enum")

    def test_injected_cache_settings_reach_every_inference_runtime(self):
        self.settings.ml_serving_cache_max_entries = 3
        self.settings.ml_serving_cache_ttl_seconds = 17
        self.settings.ml_serving_cache_load_wait_seconds = 2
        cache = self.runtime.inference.serving_cache
        self.assertEqual(cache.max_entries, 3)
        self.assertEqual(cache.ttl_seconds, 17)
        self.assertEqual(cache.load_wait_seconds, 2)

    def test_two_applications_do_not_share_models_settings_or_services(self):
        other = MlRuntime(self.settings.model_copy(update={"ml_serving_cache_max_entries": 7}))
        self.registry.register_model(
            {
                "name": "private",
                "version": "1",
                "status": "READY",
                "modelType": "trained_tabular_anomaly",
            }
        )
        with TestClient(create_app(runtime=other)) as client:
            self.assertEqual(len(client.get("/models").json()), 1)
            self.assertEqual(len(self.client.get("/models").json()), 2)
        self.assertEqual(other.inference.serving_cache.max_entries, 7)
        self.assertIsNot(other.inference, self.runtime.inference)

    def test_probe_application_does_not_initialize_training_database(self):
        runtime = MlRuntime(self.settings.model_copy(update={"ml_runtime_profile": "production"}))
        with TestClient(create_app(runtime=runtime)) as client:
            self.assertEqual(client.get("/health").status_code, 200)
        self.assertIsNone(runtime.training_service)
