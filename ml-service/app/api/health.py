from typing import Annotated, Any

from fastapi import APIRouter, Depends
from fastapi.responses import JSONResponse

from app.runtime import MlRuntime, runtime_for
from app.services.artifact_store import ArtifactStoreHealthError

router = APIRouter()


@router.get("/health")
def health() -> dict[str, str]:
    return {"status": "ok", "service": "ml-service"}


@router.get("/health/artifacts", response_model=None)
def artifact_health(runtime: Annotated[MlRuntime, Depends(runtime_for)]) -> Any:
    try:
        return {"service": "ml-service", **runtime.artifacts.health()}
    except ArtifactStoreHealthError as exception:
        return JSONResponse(
            status_code=exception.status_code,
            content={"service": "ml-service", **exception.payload},
        )
