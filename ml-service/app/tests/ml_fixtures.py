import tempfile
import unittest

from fastapi.testclient import TestClient

from app.config.settings import Settings
from app.main import create_app
from app.runtime import MlRuntime
from app.services.artifact_store import ArtifactStore
from app.services.inference_service import InferenceService
from app.services.training_service import TrainingService
from app.tests.settings_helpers import SettingsOverride


class MlTestCase(unittest.TestCase):
    """Every test owns its configuration, model registry, services and artifact directory."""

    def setUp(self) -> None:
        self._tempdir = tempfile.TemporaryDirectory()
        self.addCleanup(self._tempdir.cleanup)
        self.settings = Settings(
            ml_runtime_profile="test",
            ml_internal_auth_required=False,
            ml_artifact_store="local",
            model_registry_path=self._tempdir.name,
        )
        self._settings_override = SettingsOverride(self.settings)
        self.runtime = MlRuntime(self.settings)
        self.registry = self.runtime.registry
        self.app = create_app(runtime=self.runtime)
        self.client = TestClient(self.app)
        self.addCleanup(self.client.close)

    def artifact_store(self, root: str | None = None) -> ArtifactStore:
        return ArtifactStore(root or self._tempdir.name, settings_provider=lambda: self.settings)

    def training_service(self, artifact_store=None, coordinator=None) -> TrainingService:
        return TrainingService(artifact_store or self.runtime.artifacts, coordinator, self.registry)

    def inference_service(self, artifact_store=None, serving_cache=None) -> InferenceService:
        return InferenceService(
            artifact_store or self.runtime.artifacts, serving_cache, self.registry
        )
