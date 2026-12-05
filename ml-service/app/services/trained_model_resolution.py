from typing import Any

from app.schemas.inference import InferenceRequest
from app.schemas.model_states import RuntimeModelType
from app.services.inference_values import MetricValueExtractor
from app.services.model_registry_service import ModelRegistryService
from app.services.runtime_metadata import ArtifactMetadata, ModelIdentity


class TrainedModelResolver:
    def __init__(
        self,
        extractor: MetricValueExtractor | None = None,
        registry: ModelRegistryService | None = None,
    ) -> None:
        self.extractor = extractor or MetricValueExtractor()
        self.registry = registry if registry is not None else ModelRegistryService()

    def resolve(self, preference: Any) -> ModelIdentity | None:
        if preference is None:
            return None
        if preference.model_version_id and preference.manifest_uri:
            return ModelIdentity.model_validate(
                {
                    "name": preference.model_name or f"model-{preference.model_version_id}",
                    "version": str(preference.model_version or preference.model_version_id),
                    "modelType": preference.model_type or RuntimeModelType.TRAINED_TABULAR_ANOMALY,
                    "status": preference.model_status or "READY",
                    "modelVersionId": preference.model_version_id,
                    "artifactUri": preference.artifact_uri,
                    "manifestUri": preference.manifest_uri,
                    "artifactHash": preference.artifact_hash,
                }
            )
        return self.registry.get_model(
            name=preference.model_name,
            model_version_id=preference.model_version_id,
        )

    def trained_model_features(self, request: InferenceRequest) -> dict[str, float]:
        feature_values = self.extractor.numeric_metrics(request.feature_vector)
        return feature_values or self.extractor.numeric_metrics(request.metrics)

    def apply_runtime_metadata(
        self, model: ModelIdentity, artifact: ArtifactMetadata, model_type: RuntimeModelType
    ) -> ModelIdentity:
        return model.model_copy(
            update={
                "name": artifact.name if model.name.startswith("model-") else model.name,
                "version": artifact.version
                if model.version == model.model_version_id
                else model.version,
                "model_type": model_type,
            }
        )
