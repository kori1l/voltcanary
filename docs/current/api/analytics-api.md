# Analytics API

Analytics and derived insight endpoints.

All user-facing `/analytics/devices/{deviceId}/...` endpoints require read
access to the device. The gateway forwards `X-User-Id`, `X-User-Role`, and
`X-Correlation-Id`; analytics-service uses device-service for ownership checks
unless local authorization is disabled for tests.

## Device Analytics Endpoints

```http
GET /analytics/devices/{deviceId}/baseline
GET /analytics/devices/{deviceId}/features
GET /analytics/devices/{deviceId}/anomalies
GET /analytics/devices/{deviceId}/risk
GET /analytics/devices/{deviceId}/recommendations
GET /analytics/devices/{deviceId}/predictions/latest
POST /analytics/devices/{deviceId}/recalculate
GET /analytics/devices/{deviceId}/jobs
GET /analytics/devices/{deviceId}/jobs/{jobId}
```

`GET /baseline` returns the latest calculated baseline for a device metric and
returns `404` when no baseline exists. `GET /risk` and
`GET /predictions/latest` also return `404` when the requested device has no
calculated risk or prediction record yet.

`GET /features`, `GET /anomalies`, and `GET /recommendations` return recent or
active derived records for the device. Empty lists are valid responses.

`POST /recalculate` creates or reuses a recalculation job and returns the job
id and current status. `GET /jobs` lists recent jobs for the device.
`GET /jobs/{jobId}` returns one job only when it belongs to the path device;
otherwise the service returns `404`.

Repeated event-driven recalculation for the same telemetry window retains
deterministic anomaly/risk identities and deduplicates their outbox events.
Prediction policy is evaluated again; unchanged telemetry does not skip current
deployment or inference decisions. Results commit under the device write fence.

## Rule Evaluation

```http
POST /analytics/rules/test
```

Evaluates an alert rule against supplied sample values. If the request includes
`deviceId`, analytics-service first checks read access to that device. A null
or empty body is allowed and is handled by the rule evaluation service.

## Prediction Metadata

`GET /analytics/devices/{deviceId}/predictions/latest` returns the latest
persisted ML prediction trace. Existing score fields remain available and the
response now includes traceability metadata:

```json
{
  "deviceId": "a0b7f4dc-2f4b-4d7a-9f9e-5d1f88a5bc16",
  "modelName": "voltcanary-baseline-heuristic",
  "modelVersion": "baseline-heuristic-v1",
  "predictionStatus": "BASELINE_HEURISTIC",
  "anomalyScore": 0.12,
  "degradationScore": 0.08,
  "confidence": 0.74,
  "inputHash": "sha256...",
  "policySource": "DEVICE_TYPE",
  "resolvedDeviceType": "washer",
  "deploymentMode": "CANARY",
  "canaryPercent": 10,
  "canaryIncluded": true,
  "predictionPath": "CANARY",
  "signals": [
    {
      "metric": "activePowerW",
      "score": 0.12,
      "severity": "LOW",
      "explanation": "activePowerW is within absolute heuristic thresholds."
    }
  ],
  "explanations": ["activePowerW is within absolute heuristic thresholds."],
  "recommendedActions": ["Continue normal monitoring."],
  "createdAt": "2026-07-10T10:15:00Z"
}
```

`predictionStatus` mirrors ML-service status values where available:

- `TRAINED_MODEL`: trained ML model output.
- `BASELINE_HEURISTIC`: deterministic ML-service heuristic output.
- `FALLBACK`: fallback output.
- `INSUFFICIENT_DATA`: ML-service could not score useful telemetry.
- `UNAVAILABLE`: analytics-service could not obtain ML output and persisted a
  degraded trace instead of failing the recalculation job.
- `SUPPRESSED_MAINTENANCE`: ML inference was skipped because maintenance
  exclusion removed the useful ML input.
- `CANARY_NOT_INCLUDED`: deterministic canary selection excluded this device
  for the selected policy/model version.
- `INCOMPATIBLE_MODEL`: analytics-service skipped ML inference because runtime
  device type or metric compatibility did not match the selected model.

Risk and recommendation generation remains rule-based for this iteration, but
persisted ML `signals`, `explanations`, `recommendedActions`, and `inputHash`
are exposed so frontend and support workflows can explain which model boundary
contributed to the prediction trace.

## Maintenance Exclusion Semantics

Analytics-service consumes `maintenance-window.changed.v1` into a local read
model and reconciles missed changes from device-service. Recalculation also
performs a bounded internal metadata lookup for device type so live ML policy
resolution can select `DEVICE_TYPE` policies and record resolved type
traceability.

When a maintenance window overlaps analytics input:

- `excludeFromAnalytics=true` removes samples from baselines, feature sets,
  anomaly detection, risk score input, and recommendation input.
- If every useful sample in a recalculation window is excluded, the analytics
  job is marked `SKIPPED` with `skipReason=MAINTENANCE_FULL_COVERAGE`.
- `excludeFromMl=true` is sent to ml-service as explicit `excludedIntervals` in
  the inference request contract.
- Raw telemetry remains queryable; only derived analytics interpretation is
  affected.

Operational tables:

- `maintenance_windows_read_model`: local projection keyed by maintenance
  window id.
- `maintenance_projection_checkpoints`: reconciliation cursor.
- `analytics_jobs.skip_reason`: records maintenance full-coverage skips.

Reconciliation fetches:

```http
GET /internal/maintenance-windows/changes?updatedAfter={instant}&afterId={lastId}&limit={n}
```

The fetch uses `X-Internal-Service-Token` and is guarded by a scheduler lock so
analytics instances can scale independently. The checkpoint persists both the
last timestamp and record ID; equal-timestamp windows and outcomes continue
across batch boundaries without being skipped.
## ML prediction settings

All endpoints are authenticated. `X-Account-Id` is resolved from the
authenticated user when the gateway does not supply it. Account-scoped ML writes
are allowed for authenticated platform `USER` or `ADMIN` roles after
the normal device/account ownership checks. Public errors are sanitized and
never contain ML-service URLs or stack traces.

- `GET /analytics/ml-settings` reads account defaults; `PUT` updates them.
- `GET /analytics/ml-settings/devices/{deviceId}` returns effective settings and `source` (`INHERITED` or `DEVICE_OVERRIDE`).
- `PUT /analytics/ml-settings/devices/{deviceId}` saves an override; `DELETE` clears it.

The request contains `mlEnabled`, `predictionMode` (`MODEL_ONLY`, `MODEL_OR_BASELINE_HEURISTIC`, or `RULE_BASED_ONLY`), `confidenceWarningThreshold` from `0` to `1`, `maintenanceBehavior` (`SUPPRESS_ML` or `REDUCE_CONFIDENCE`), and `explanationsVisible`. Disabled ML requires `RULE_BASED_ONLY`.

Latest predictions distinguish `TRAINED_MODEL`, `BASELINE_HEURISTIC`,
`DISABLED`, `UNAVAILABLE`, `INSUFFICIENT_DATA`, `SUPPRESSED_MAINTENANCE`,
`CANARY_NOT_INCLUDED`, and `INCOMPATIBLE_MODEL`. Rule-based analytics continue
for disabled, unavailable, or incompatible ML.

## Dashboard owner read

Internal POST `/internal/dashboard/analytics` requires an internal token and
signed viewer bearer and renews active device-account scope, even if legacy
authorization is disabled. It reads latest persisted risk and non-shadow
prediction records≤asOf and account-qualified maintenance exclusions. Prediction
metadata is a scalar allowlist for model/family/horizon/status/path/fallback/lineage,
not the full arbitrary prediction JSON. It never calls ML, recalculation or job
creation. Risk scores are not failure probabilities; recorded confidence is not
measured accuracy, and unavailable prediction statuses have no display confidence.
The shared typed request, budgets and owner-snapshot result semantics are in
[dashboard-api.md](dashboard-api.md); existing analytics routes are unchanged.

## Downstream request budgets

The `app.telemetry-service.timeout`, `app.device-service.timeout`,
`app.alert-service.timeout` and `app.ml-service.timeout` settings bound their
HTTP transports (default `2s`). Training uses `app.ml-training-timeout`
(default `10m`) so its long request does not inherit the inference budget.
All requests have a bounded connection timeout. Network waits run outside the
analytics result and job-state transactions.

ML model inventory and lifecycle responses expose `compatibleDeviceTypes` and
`supportedMetrics` as arrays and `evaluationMetrics` as an object. JSON storage
column names are not wire fields. Promotion readiness comes from the complete
server `approvalGates` profile and criteria; missing gates mean unavailable readiness.
Model origin is the closed `TRAINED` / `DEMO` / `SYSTEM_HEURISTIC` category,
independent of family and lifecycle status. Inventory and model lifecycle replies
are validated by the console before use; lifecycle replies must identify the
requested model. System models may have a null account ID. The demo category
takes precedence when both provenance flags are true. Origin labels use EN/RU
translation resources; malformed metadata is reported as unavailable.

ML dataset, training, model and deployment-policy inventory endpoints accept
the closed `statusFilter` values `default`, `active`, `failed`, `archived`,
`deleted` and `all`. Queries normalize surrounding whitespace and case;
`current` selects `active`. Unknown values return HTTP 400 before inventory
services are invoked. The default dataset view selects latest current versions;
training `failed` includes failed/canceled runs, model `failed` selects rejected
models, and policy `failed`/`archived` selects disabled policies. Dataset page
size is bounded by 100; training page size is bounded by 200. The console uses
the same closed filter set with translated EN/RU option labels.

Prediction trace metadata uses separate closed sets for execution path and
fallback reason. Paths are `SHADOW`, `ACTIVE`, `CANARY`, `DISABLED` and `FALLBACK`.
The empty fallback string means no fallback; it is preserved in SQL and JSON.
Other prediction reasons are `BASELINE_HEURISTIC_FALLBACK`, `POLICY_DISABLED`,
`ACCOUNT_UNKNOWN`, `ML_DISABLED`, `CANARY_NOT_INCLUDED`,
`INCOMPATIBLE_DEVICE_TYPE`, `INCOMPATIBLE_FEATURE_SCHEMA`,
`MAINTENANCE_SUPPRESSED` and `ML_UNAVAILABLE_OR_BASELINE_FALLBACK`.
Policy resolution only emits the first three reasons or null. Analytics
availability is independent of the inference-service prediction status.
The console validates actual prediction/policy-resolution replies, pins latest
prediction replies to the requested device, and translates paths/reasons at
render time. Unsupported codes are rejected instead of displayed as labels.

The ML HTTP client admits inference statuses `BASELINE_HEURISTIC`,
`TRAINED_MODEL`, `FEATURE_SCHEMA_MISMATCH`, `FEATURES_UNAVAILABLE`,
`INSUFFICIENT_DATA`, `MODEL_UNAVAILABLE`, `MODEL_INCOMPATIBLE` and
`INSUFFICIENT_LABELS`; inference risk levels are `LOW`, `MEDIUM`, `HIGH` and
`CRITICAL`. Missing/unknown status or risk metadata and wrong-device replies use
the existing unavailable fallback. The obsolete `MODEL` spelling is unsupported.
Stored prediction status separately combines these eight statuses, the six
analytics availability statuses, and `SHADOW`. The console translates each status
and only presents confidence as prediction-quality evidence for trained-model
or baseline-heuristic results; other metadata does not establish inference evidence.

Runtime model types are the closed lowercase values `baseline_heuristic`,
`trained_tabular_anomaly` and `trained_failure_prediction`. They are independent
of algorithm identifiers and model family/status. Inference preferences/replies
use that set; prediction trace metadata additionally permits the empty unavailable
type. The console validates type codes and renders translated labels.

Failure risk bands use `LOW`, `MEDIUM`, `HIGH`, `CRITICAL`, with inclusive lower
thresholds 0.35/0.6/0.8 for medium/high/critical. These thresholds are independent
of anomaly risk levels. Each risk driver contains `feature`, finite numeric
`value`, `weight`, `contribution` and an explicit `direction`:
`increases_risk`, `decreases_risk` or `model_importance`. Forest importance is
global rather than a signed per-observation effect. The console validates and
translates this metadata without inferring missing direction from a sign or text.
Enum status/risk inputs reject numeric ordinals as well as unknown string codes.

## Metric selection

Generic recalculation has no implicit `activePowerW` requirement. When
`app.analytics.metrics.default-metrics` / `ANALYTICS_DEFAULT_METRICS` is empty,
analytics discovers the telemetry owner's numeric metrics for the exact device
and calculation window. Boolean fields are not numeric baseline inputs. Empty
discovery stays empty and discovery failures fail the job. An explicitly supplied
list preserves its names and order. Built-in electrical profiles are optional.
