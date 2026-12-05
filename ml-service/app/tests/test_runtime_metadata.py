import unittest

from pydantic import ValidationError

from app.services.model_registry_service import ModelRegistryService
from app.services.runtime_metadata import ArtifactMetadata, freeze_json


class RuntimeMetadataTest(unittest.TestCase):
    def test_registry_admits_a_validated_immutable_copy(self):
        registry = ModelRegistryService()
        model = {
            "name": "model",
            "version": "1",
            "status": "READY",
            "modelType": "trained_tabular_anomaly",
        }
        registry.register_model(model)
        model["name"] = "changed"
        stored = registry.get_model("model")
        self.assertEqual(stored.name, "model")
        with self.assertRaises(ValidationError):
            stored.name = "changed"

    def test_invalid_runtime_metadata_is_rejected_at_load_boundary(self):
        with self.assertRaises(ValidationError):
            ArtifactMetadata.model_validate(
                {"name": "model", "version": "1", "modelType": "unknown"}
            )

    def test_nested_cached_metadata_cannot_be_mutated_by_a_request(self):
        payload = {"approvalGates": {"criteria": [{"passed": False}]}}
        frozen = freeze_json(payload)
        payload["approvalGates"]["criteria"][0]["passed"] = True
        self.assertFalse(frozen["approvalGates"]["criteria"][0]["passed"])
        with self.assertRaises(TypeError):
            frozen["approvalGates"]["criteria"][0]["passed"] = True

    def test_registry_rejects_unknown_runtime_type_before_registration(self):
        registry = ModelRegistryService()
        with self.assertRaises(ValidationError):
            registry.register_model(
                {"name": "model", "version": "1", "status": "READY", "modelType": "unknown"}
            )
        self.assertIsNone(registry.get_model("model"))

    def test_trained_artifact_metadata_excludes_the_baseline_runtime(self):
        with self.assertRaises(ValidationError):
            ArtifactMetadata.model_validate(
                {
                    "name": "model",
                    "version": "1",
                    "modelType": "baseline_heuristic",
                    "featureSchemaHash": "schema",
                }
            )
