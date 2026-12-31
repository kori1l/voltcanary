from datetime import datetime, timedelta, timezone

from app.schemas.inference import InferenceRequest
from app.services.artifact_store import ArtifactStore
from app.tests.ml_fixtures import MlTestCase


class _FakeBody:
    def __init__(self, payload: bytes) -> None:
        self.payload = payload

    def read(self) -> bytes:
        return self.payload


class _FakeS3Client:
    def __init__(self) -> None:
        self.objects: dict[tuple[str, str], bytes] = {}
        self.buckets: set[str] = set()

    def create_bucket(self, Bucket: str) -> None:
        self.buckets.add(Bucket)

    def head_bucket(self, Bucket: str) -> None:
        if Bucket not in self.buckets:
            from botocore.exceptions import ClientError

            raise ClientError({"Error": {"Code": "404"}}, "HeadBucket")

    def put_object(
        self, Bucket: str, Key: str, Body: bytes, ContentType: str, IfNoneMatch: str | None = None
    ) -> None:
        if IfNoneMatch == "*" and (Bucket, Key) in self.objects:
            from botocore.exceptions import ClientError

            raise ClientError({"Error": {"Code": "PreconditionFailed"}}, "PutObject")
        self.buckets.add(Bucket)
        self.objects[(Bucket, Key)] = Body

    def get_object(self, Bucket: str, Key: str) -> dict:
        return {"Body": _FakeBody(self.objects[(Bucket, Key)])}

    def list_objects_v2(self, Bucket: str, Prefix: str = "", MaxKeys: int = 1000) -> dict:
        keys = sorted(
            key for bucket, key in self.objects if bucket == Bucket and key.startswith(Prefix)
        )
        return {
            "IsTruncated": len(keys) > MaxKeys,
            "Contents": [{"Key": key} for key in keys[:MaxKeys]],
        }

    def delete_object(self, Bucket: str, Key: str) -> None:
        self.objects.pop((Bucket, Key), None)


class _FailingVerifyArtifactStore(ArtifactStore):
    def verify_model_bundle(self, manifest_uri: str, expected_hash: str | None = None) -> bool:
        raise RuntimeError("forced verification failure")


class _CountingArtifactStore(ArtifactStore):
    def __init__(self, root: str | None = None, **kwargs) -> None:
        super().__init__(root, **kwargs)
        self.load_model_bundle_calls = 0

    def load_model_bundle(self, manifest_uri: str, expected_hash: str | None = None) -> dict:
        self.load_model_bundle_calls += 1
        return super().load_model_bundle(manifest_uri, expected_hash)


def sample_rows() -> list[dict]:
    start = datetime(2026, 7, 30, tzinfo=timezone.utc)
    return [
        {
            "timestamp": (start + timedelta(minutes=index)).isoformat(),
            "deviceId": "device-1",
            "metric": metric,
            "value": value,
            "unit": unit,
            "label": label,
        }
        for index, (metric, value, unit, label) in enumerate(
            [
                ("voltage", 229.0, "V", "NORMAL"),
                ("voltage", 231.0, "V", "NORMAL"),
                ("voltage", 230.0, "V", "NORMAL"),
                ("activePowerW", 820.0, "W", "NORMAL"),
                ("activePowerW", 860.0, "W", "NORMAL"),
                ("activePowerW", 840.0, "W", "NORMAL"),
                ("current", 5.0, "A", "NORMAL"),
                ("current", 5.4, "A", "NORMAL"),
            ]
        )
    ]


def failure_row(
    timestamp: datetime,
    feature_row_id: str,
    metric: str,
    value: float,
    failure_within_horizon: bool,
    outcome_type: str,
    extra_metadata: dict | None = None,
) -> dict:
    metadata = {
        "featureRowId": feature_row_id,
        "failureWithinHorizon": failure_within_horizon,
        "failureOutcomeType": outcome_type,
        "horizonDays": 14,
        "featureSchemaHash": "sha256:failure-fixture",
    }
    metadata.update(extra_metadata or {})
    return {
        "timestamp": timestamp.isoformat(),
        "deviceId": "device-1",
        "metric": metric,
        "value": value,
        "metadata": metadata,
    }


class ArtifactRuntimeCase(MlTestCase):
    def _artifact_request(
        self,
        model_version_id: str | None,
        manifest_uri: str | None,
        artifact_uri: str | None,
        artifact_hash: str | None,
    ) -> InferenceRequest:
        return InferenceRequest.model_validate(
            {
                "deviceId": "device-1",
                "metrics": {"voltage": 245.0, "activePowerW": 1400.0, "current": 8.0},
                "modelPreference": {
                    "modelVersionId": model_version_id,
                    "manifestUri": manifest_uri,
                    "artifactUri": artifact_uri,
                    "artifactHash": artifact_hash,
                    "allowBaselineHeuristic": False,
                },
            }
        )
