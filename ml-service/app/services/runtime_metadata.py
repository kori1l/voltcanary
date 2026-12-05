"""Validated immutable identities and metadata admitted to the serving cache."""

from collections.abc import Mapping
from types import MappingProxyType
from typing import Any, Literal

from pydantic import BaseModel, ConfigDict, Field

from app.schemas.model_states import RuntimeModelType


class ModelIdentity(BaseModel):
    model_config = ConfigDict(frozen=True, populate_by_name=True)
    name: str = Field(min_length=1)
    version: str = Field(min_length=1)
    status: str = Field(min_length=1)
    model_type: RuntimeModelType = Field(alias="modelType")
    model_version_id: str | None = Field(default=None, alias="modelVersionId")
    artifact_uri: str | None = Field(default=None, alias="artifactUri")
    manifest_uri: str | None = Field(default=None, alias="manifestUri")
    artifact_hash: str | None = Field(default=None, alias="artifactHash")
    artifact_contract_version: str = Field(
        default="voltcanary-model-bundle-v1", alias="artifactContractVersion"
    )


class ArtifactMetadata(BaseModel):
    model_config = ConfigDict(frozen=True, populate_by_name=True)
    name: str = Field(min_length=1)
    version: str = Field(min_length=1)
    model_type: Literal[
        RuntimeModelType.TRAINED_TABULAR_ANOMALY, RuntimeModelType.TRAINED_FAILURE_PREDICTION
    ] = Field(alias="modelType")
    feature_columns: tuple[str, ...] = Field(default=(), alias="featureColumns")
    feature_schema_hash: str = Field(alias="featureSchemaHash", min_length=1)


def freeze_json(value: Any) -> Any:
    if isinstance(value, Mapping):
        return MappingProxyType({key: freeze_json(item) for key, item in value.items()})
    if isinstance(value, (list, tuple)):
        return tuple(freeze_json(item) for item in value)
    if value is None or isinstance(value, (str, bool, int, float)):
        return value
    raise ValueError("Runtime metadata must contain JSON values")
