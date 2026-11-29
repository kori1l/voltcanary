from dataclasses import dataclass, field
from threading import RLock

from fastapi import Request

from app.config.settings import Settings
from app.services.artifact_store import ArtifactStore
from app.services.inference_service import InferenceService
from app.services.model_registry_service import ModelRegistryService
from app.services.training_service import TrainingService


@dataclass
class MlRuntime:
    """One application's configuration, registry and lazily initialized services."""

    settings: Settings
    registry: ModelRegistryService = field(default_factory=ModelRegistryService)
    artifact_store: ArtifactStore | None = None
    inference_service: InferenceService | None = None
    training_service: TrainingService | None = None
    _lock: RLock = field(default_factory=RLock, init=False, repr=False)

    @property
    def artifacts(self) -> ArtifactStore:
        with self._lock:
            if self.artifact_store is None:
                self.artifact_store = ArtifactStore(settings_provider=lambda: self.settings)
            return self.artifact_store

    @property
    def inference(self) -> InferenceService:
        with self._lock:
            if self.inference_service is None:
                self.inference_service = InferenceService(self.artifacts, registry=self.registry)
            return self.inference_service

    @property
    def training(self) -> TrainingService:
        with self._lock:
            # Probe-only applications must not open the training database.
            if self.training_service is None:
                self.training_service = TrainingService(self.artifacts, registry=self.registry)
            return self.training_service


def runtime_for(request: Request) -> MlRuntime:
    return request.app.state.ml_runtime
