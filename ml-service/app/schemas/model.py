from pydantic import BaseModel, Field

from app.schemas.model_states import RuntimeModelType


class ModelSummary(BaseModel):
    name: str
    version: str
    status: str
    model_type: RuntimeModelType = Field(alias="modelType")
    model_version_id: str | None = Field(default=None, alias="modelVersionId")
    artifact_uri: str | None = Field(default=None, alias="artifactUri")
    manifest_uri: str | None = Field(default=None, alias="manifestUri")
    artifact_hash: str | None = Field(default=None, alias="artifactHash")
