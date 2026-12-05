from threading import RLock
from typing import Any

from app.schemas.model import ModelSummary
from app.schemas.model_states import RuntimeModelType
from app.services.runtime_metadata import ModelIdentity

MODEL_NAME = "voltcanary-baseline-heuristic"
MODEL_VERSION = "baseline-heuristic-v1"
MODEL_TYPE = RuntimeModelType.BASELINE_HEURISTIC
MODEL_STATUS = "READY_HEURISTIC"


class ModelRegistryService:
    def __init__(self) -> None:
        self._models: dict[str, ModelIdentity] = {}
        self._models_by_id: dict[str, ModelIdentity] = {}
        self._lock = RLock()

    def register_model(self, model: dict[str, Any]) -> None:
        identity = ModelIdentity.model_validate(model)
        with self._lock:
            self._models[identity.name] = identity
            if identity.model_version_id:
                self._models_by_id[identity.model_version_id] = identity

    def get_model(
        self, name: str | None = None, model_version_id: str | None = None
    ) -> ModelIdentity | None:
        with self._lock:
            if model_version_id:
                return self._models_by_id.get(model_version_id)
            return self._models.get(name) if name else None

    def clear(self) -> None:
        with self._lock:
            self._models.clear()
            self._models_by_id.clear()

    def list_models(self) -> list[ModelSummary]:
        with self._lock:
            inventory = tuple(self._models.values())
        baseline = ModelSummary(
            name=MODEL_NAME,
            version=MODEL_VERSION,
            status=MODEL_STATUS,
            modelType=MODEL_TYPE,
            modelVersionId=None,
            artifactUri=None,
            manifestUri=None,
            artifactHash=None,
        )
        return [
            baseline,
            *(
                ModelSummary.model_validate(model.model_dump(by_alias=True))
                for model in sorted(inventory, key=lambda item: item.name)
            ),
        ]
