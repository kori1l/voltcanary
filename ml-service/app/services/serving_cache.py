import logging
import time
from collections import OrderedDict
from collections.abc import Mapping
from concurrent.futures import Future, TimeoutError
from dataclasses import dataclass
from threading import RLock
from typing import Any

from app.models.failure_prediction_model import FailurePredictionModel
from app.models.tabular_anomaly_model import TabularAnomalyModel
from app.schemas.model_states import RuntimeModelType
from app.services.artifact_store import ArtifactStore
from app.services.runtime_metadata import ArtifactMetadata, ModelIdentity, freeze_json

ARTIFACT_CONTRACT_VERSION = "voltcanary-model-bundle-v1"

log = logging.getLogger(__name__)


@dataclass(frozen=True)
class ServingCacheKey:
    model_version_id: str
    manifest_uri: str
    artifact_hash: str
    artifact_contract_version: str = ARTIFACT_CONTRACT_VERSION


@dataclass(frozen=True)
class ServingRuntimeArtifact:
    key: ServingCacheKey
    manifest: Mapping[str, Any]
    artifact: Mapping[str, Any]
    metadata: ArtifactMetadata
    pipeline: Any
    model_type: RuntimeModelType
    feature_columns: tuple[str, ...]
    feature_schema_hash: str
    loaded_at: float


class ServingArtifactCache:
    def __init__(
        self,
        artifact_store: ArtifactStore,
        *,
        max_entries: int | None = None,
        ttl_seconds: float | None = None,
        load_wait_seconds: float | None = None,
    ) -> None:
        self.artifact_store = artifact_store
        current_settings = artifact_store.settings_provider()
        self.max_entries = max(
            1,
            int(
                max_entries
                if max_entries is not None
                else current_settings.ml_serving_cache_max_entries
            ),
        )
        self.ttl_seconds = max(
            0.0,
            float(
                ttl_seconds
                if ttl_seconds is not None
                else current_settings.ml_serving_cache_ttl_seconds
            ),
        )
        self._entries: OrderedDict[ServingCacheKey, ServingRuntimeArtifact] = OrderedDict()
        self.load_wait_seconds = (
            load_wait_seconds
            if load_wait_seconds is not None
            else current_settings.ml_serving_cache_load_wait_seconds
        )
        if self.load_wait_seconds <= 0:
            raise ValueError("Model load wait must be positive")
        self._lock = RLock()
        self._loading: dict[ServingCacheKey, Future[ServingRuntimeArtifact]] = {}
        self._generation = 0
        self.hits = 0
        self.misses = 0
        self.load_failures = 0
        self.evictions = 0

    def get(self, model: ModelIdentity | dict[str, Any]) -> ServingRuntimeArtifact:
        model = model if isinstance(model, ModelIdentity) else ModelIdentity.model_validate(model)
        key = self._key(model)
        now = time.monotonic()
        with self._lock:
            cached = self._entries.get(key)
            if cached is not None and not self._expired(cached, now):
                self._entries.move_to_end(key)
                self.hits += 1
                self._log("hit", key, cache_size=len(self._entries))
                return cached
            if cached is not None:
                self._entries.pop(key)
                self.evictions += 1
                self._log("eviction", key, reason="ttl", cache_size=len(self._entries))
            pending = self._loading.get(key)
            owner = pending is None
            generation = self._generation
            if owner:
                pending = Future()
                self._loading[key] = pending
                self.misses += 1
                self._log("miss", key, cache_size=len(self._entries))
        if not owner:
            try:
                result = pending.result(timeout=self.load_wait_seconds)
            except TimeoutError as failure:
                raise ValueError(
                    "Model loading did not complete within the request budget"
                ) from failure
            with self._lock:
                self.hits += 1
            return result
        started = time.monotonic()
        try:
            runtime = self._load(key, model, now)
            with self._lock:
                if generation == self._generation:
                    self._entries[key] = runtime
                    self._entries.move_to_end(key)
                    self._evict_capacity()
                pending.set_result(runtime)
                self._log(
                    "load_success",
                    key,
                    load_duration_ms=round((time.monotonic() - started) * 1000, 3),
                    cache_size=len(self._entries),
                )
            return runtime
        except Exception as failure:
            with self._lock:
                self.load_failures += 1
                pending.set_exception(failure)
                self._log(
                    "load_failure",
                    key,
                    load_duration_ms=round((time.monotonic() - started) * 1000, 3),
                )
            raise
        finally:
            with self._lock:
                if self._loading.get(key) is pending:
                    self._loading.pop(key)

    def clear(self) -> None:
        with self._lock:
            self._entries.clear()
            self._loading.clear()
            self._generation += 1

    def stats(self) -> dict[str, int]:
        with self._lock:
            return {
                "hits": self.hits,
                "misses": self.misses,
                "loadFailures": self.load_failures,
                "evictions": self.evictions,
                "cacheSize": len(self._entries),
            }

    def _load(
        self, key: ServingCacheKey, model: ModelIdentity, loaded_at: float
    ) -> ServingRuntimeArtifact:
        bundle = self.artifact_store.load_model_bundle(key.manifest_uri, key.artifact_hash or None)
        manifest = bundle["manifest"]
        manifest_model_version_id = str(manifest.get("modelVersionId") or "")
        if key.model_version_id and manifest_model_version_id != key.model_version_id:
            raise ValueError("Selected model manifest does not match the requested modelVersionId.")
        artifact = bundle["files"]["model.json"]
        metadata = ArtifactMetadata.model_validate(artifact)
        pipeline_payload = bundle["files"].get("model.joblib")
        if not isinstance(pipeline_payload, bytes):
            raise ValueError("Selected model bundle does not contain a serialized runtime model.")
        model_type = self._model_type(model, metadata)
        pipeline = (
            FailurePredictionModel.load_pipeline(pipeline_payload)
            if model_type == RuntimeModelType.TRAINED_FAILURE_PREDICTION
            else TabularAnomalyModel.load_pipeline(pipeline_payload)
        )
        return ServingRuntimeArtifact(
            key=key,
            manifest=freeze_json(manifest),
            artifact=freeze_json(artifact),
            metadata=metadata,
            pipeline=pipeline,
            model_type=model_type,
            feature_columns=metadata.feature_columns,
            feature_schema_hash=metadata.feature_schema_hash,
            loaded_at=loaded_at,
        )

    def _key(self, model: ModelIdentity) -> ServingCacheKey:
        return ServingCacheKey(
            model_version_id=str(model.model_version_id or ""),
            manifest_uri=str(model.manifest_uri or ""),
            artifact_hash=str(model.artifact_hash or ""),
            artifact_contract_version=str(
                model.artifact_contract_version or ARTIFACT_CONTRACT_VERSION
            ),
        )

    def _model_type(self, model: ModelIdentity, artifact: ArtifactMetadata) -> RuntimeModelType:
        if (
            model.model_type == RuntimeModelType.TRAINED_FAILURE_PREDICTION
            or artifact.model_type == RuntimeModelType.TRAINED_FAILURE_PREDICTION
        ):
            return RuntimeModelType.TRAINED_FAILURE_PREDICTION
        return artifact.model_type

    def _expired(self, cached: ServingRuntimeArtifact, now: float) -> bool:
        return self.ttl_seconds > 0 and now - cached.loaded_at > self.ttl_seconds

    def _evict_capacity(self) -> None:
        while len(self._entries) > self.max_entries:
            key, _ = self._entries.popitem(last=False)
            self.evictions += 1
            self._log("eviction", key, reason="capacity", cache_size=len(self._entries))

    def _log(self, event: str, key: ServingCacheKey, **extra: Any) -> None:
        log.info(
            "mlServingArtifactCache event=%s modelVersionId=%s artifactContractVersion=%s cacheSize=%s loadDurationMs=%s reason=%s",
            event,
            key.model_version_id or "unknown",
            key.artifact_contract_version,
            extra.get("cache_size", ""),
            extra.get("load_duration_ms", ""),
            extra.get("reason", ""),
        )
