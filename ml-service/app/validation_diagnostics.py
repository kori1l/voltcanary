"""Bounded structural diagnostics; never include values, messages or free-form keys."""

from uuid import UUID

from pydantic_core import ErrorType

from app.schemas.inference import InferenceRequest
from app.schemas.training import TrainingRequest


def _fields(schema: object) -> set[str]:
    if isinstance(schema, dict):
        result = set(schema.get("properties", {}))
        for value in schema.values():
            result.update(_fields(value))
        return result
    if isinstance(schema, list):
        result: set[str] = set()
        for value in schema:
            result.update(_fields(value))
        return result
    return set()


_FIELDS = (
    {"body", "query", "path", "header"}
    | _fields(InferenceRequest.model_json_schema())
    | _fields(TrainingRequest.model_json_schema())
)
_ERROR_TYPES = set(ErrorType.__args__)


def validation_failures(errors: list[dict]) -> list[dict]:
    return [
        {
            "loc": [
                part
                if (isinstance(part, str) and part in _FIELDS)
                or (type(part) is int and 0 <= part <= 1_000_000)
                else "[field]"
                for part in error.get("loc", [])[:8]
            ],
            "type": error.get("type") if error.get("type") in _ERROR_TYPES else "validation_error",
        }
        for error in errors[:10]
    ]


def correlation_id(value: str | None) -> str:
    try:
        return str(UUID(value)) if value else "none"
    except (ValueError, AttributeError):
        return "invalid"
