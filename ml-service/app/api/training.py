from typing import Annotated

from fastapi import APIRouter, Depends, HTTPException

from app.runtime import MlRuntime, runtime_for
from app.schemas.training import TrainingRequest, TrainingRunResponse
from app.services.artifact_providers import ArtifactConflictError
from app.services.training_coordinator import IdempotencyConflictError
from app.services.training_execution_lock import TrainingBusyError

router = APIRouter(tags=["training"])


@router.post("/train")
def train_model(
    request: TrainingRequest, runtime: Annotated[MlRuntime, Depends(runtime_for)]
) -> TrainingRunResponse:
    try:
        return runtime.training.start_training(request)
    except (IdempotencyConflictError, ArtifactConflictError) as exc:
        raise HTTPException(status_code=409, detail=str(exc)) from exc
    except TrainingBusyError as exc:
        raise HTTPException(status_code=503, detail=str(exc), headers={"Retry-After": "5"}) from exc


@router.get("/runs/{run_id}")
def get_training_run(
    run_id: str, runtime: Annotated[MlRuntime, Depends(runtime_for)]
) -> TrainingRunResponse:
    return runtime.training.get_run(run_id)
