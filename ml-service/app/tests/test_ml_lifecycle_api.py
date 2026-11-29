from fastapi.testclient import TestClient

from app.tests.lifecycle_fixtures import ArtifactRuntimeCase, sample_rows


class LifecycleApiTest(ArtifactRuntimeCase):
    def test_api_rejects_conflicting_retry_for_same_idempotency_key(self) -> None:
        client = TestClient(self.app)
        payload = {
            "trainingRunId": "run-conflict-1",
            "idempotencyKey": "ml-training:run-conflict-1",
            "artifactBundleId": "model-run-conflict-1",
            "datasetVersionId": "dataset-conflict-v1",
            "accountId": "account-1",
            "sourceType": "INTERNAL_TELEMETRY",
            "rows": sample_rows(),
        }
        first = client.post("/train", json=payload)
        changed = {**payload, "algorithm": "sklearn-isolation-forest-v1"}

        conflict = client.post("/train", json=changed)

        self.assertEqual(first.status_code, 200)
        self.assertEqual(conflict.status_code, 409)
        self.assertIn("idempotency", conflict.text)

    def test_api_trains_external_dataset_and_routes_inference_to_trained_model(self) -> None:
        client = TestClient(self.app)
        train = client.post(
            "/train",
            json={
                "datasetVersionId": "dataset-external-v1",
                "accountId": "account-1",
                "sourceType": "EXTERNAL_IMPORT",
                "rows": sample_rows(),
            },
        )

        self.assertEqual(train.status_code, 200)
        trained = train.json()
        self.assertEqual(trained["status"], "SUCCEEDED")
        self.assertEqual(
            trained["metrics"]["trainingRows"] + trained["metrics"]["validationRows"],
            float(len(sample_rows())),
        )

        models = client.get("/models")
        self.assertEqual(models.status_code, 200)
        trained_model = next(model for model in models.json() if model["status"] == "READY")
        self.assertEqual(trained_model["modelVersionId"], trained["modelVersionId"])
        self.assertTrue(trained_model["artifactHash"].startswith("sha256:"))

        inference = client.post(
            "/inference",
            json={
                "deviceId": "device-1",
                "metrics": {"voltage": 245.0, "activePowerW": 1400.0, "current": 8.0},
                "modelPreference": {
                    "modelVersionId": trained_model["modelVersionId"],
                    "manifestUri": trained["manifestUri"],
                    "artifactUri": trained["artifactUri"],
                    "artifactHash": trained["artifactHash"],
                    "allowBaselineHeuristic": False,
                },
            },
        )

        self.assertEqual(inference.status_code, 200)
        body = inference.json()
        self.assertEqual(body["predictionStatus"], "TRAINED_MODEL")
        self.assertEqual(body["modelVersionId"], trained_model["modelVersionId"])
        self.assertEqual(body["modelName"], trained_model["name"])
        self.assertGreater(body["confidence"], 0.5)

    def test_api_training_run_lookup_returns_created_run(self) -> None:
        client = TestClient(self.app)
        train = client.post(
            "/train",
            json={
                "datasetVersionId": "dataset-lookup-v1",
                "accountId": "account-1",
                "sourceType": "INTERNAL_TELEMETRY",
                "rows": sample_rows(),
            },
        )
        run_id = train.json()["runId"]

        lookup = client.get(f"/runs/{run_id}")

        self.assertEqual(lookup.status_code, 200)
        self.assertEqual(lookup.json()["runId"], run_id)
        self.assertEqual(lookup.json()["status"], "SUCCEEDED")
