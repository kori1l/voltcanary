from typing import Annotated

from fastapi import APIRouter, Depends

from app.runtime import MlRuntime, runtime_for
from app.schemas.inference import InferenceRequest, InferenceResponse

router = APIRouter(tags=["inference"])


@router.post("/inference")
def run_inference(
    request: InferenceRequest, runtime: Annotated[MlRuntime, Depends(runtime_for)]
) -> InferenceResponse:
    return runtime.inference.predict(request)
