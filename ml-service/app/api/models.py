from typing import Annotated

from fastapi import APIRouter, Depends

from app.runtime import MlRuntime, runtime_for
from app.schemas.model import ModelSummary

router = APIRouter(tags=["models"])


@router.get("/models")
def list_models(runtime: Annotated[MlRuntime, Depends(runtime_for)]) -> list[ModelSummary]:
    return runtime.registry.list_models()
