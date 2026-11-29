import logging

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse

from app.api import health, inference, models, training
from app.config.settings import Settings
from app.internal_boundary import InternalBoundaryMiddleware
from app.runtime import MlRuntime
from app.validation_diagnostics import correlation_id, validation_failures

logger = logging.getLogger("voltcanary.ml.requests")


async def validation_exception_handler(
    request: Request, exc: RequestValidationError
) -> JSONResponse:
    logger.warning(
        "mlRequestValidationRejected path=%s errors=%s validation=%s correlationId=%s",
        request.url.path,
        len(exc.errors()),
        validation_failures(exc.errors()),
        correlation_id(request.headers.get("X-Correlation-Id")),
    )
    return JSONResponse(
        status_code=400,
        content={
            "detail": [
                {
                    "loc": error.get("loc", []),
                    "msg": error.get("msg", "Invalid request"),
                    "type": error.get("type", "value_error"),
                }
                for error in exc.errors()
            ]
        },
    )


def create_app(
    current_settings: Settings | None = None, runtime: MlRuntime | None = None
) -> FastAPI:
    runtime = (
        runtime
        if runtime is not None
        else MlRuntime(current_settings if current_settings is not None else Settings())
    )
    app = FastAPI(title="VoltCanary ML Service")
    app.state.ml_runtime = runtime
    app.add_middleware(InternalBoundaryMiddleware, settings_provider=lambda: runtime.settings)
    app.add_exception_handler(RequestValidationError, validation_exception_handler)
    app.include_router(health.router)
    app.include_router(inference.router)
    app.include_router(models.router)
    app.include_router(training.router)
    app.include_router(inference.router, prefix="/ml")
    app.include_router(models.router, prefix="/ml")
    app.include_router(training.router, prefix="/ml")
    return app


app = create_app()
