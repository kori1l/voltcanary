---
name: voltcanary-ml-service
description: VoltCanary Python FastAPI ML-service workflow for training, inference, datasets, feature snapshots, hashes, artifact storage, model registry behavior, failure prediction, tests, and ML API compatibility. Use when Codex modifies or reviews files under ml-service/ or ML-facing backend/frontend contracts.
---

# VoltCanary ML Service

Use the guarded smoke entrypoints. Hold the same Docker lease for manual setup and cleanup around them. See [parallel development](../../../docs/current/operations/parallel-development.md).

## Before Editing

Use `$voltcanary-openspec` first for ML semantics, API compatibility, dataset
lifecycle, feature platform, artifact runtime, failure labels, deployment, or
cross-service changes.

Read the relevant local files before editing:

- API routers: `ml-service/app/api/`
- Schemas: `ml-service/app/schemas/`
- Services: `ml-service/app/services/`
- Models: `ml-service/app/models/`
- Tests and fixtures: `ml-service/app/tests/`
- Contracts: `docs/current/api/ml-api.md`, `docs/current/operations/ml-operations.md`,
  `openspec/specs/ml-*.md`

## Compatibility Rules

Keep existing `/health`, `/models`, `/inference`, `/train`, and `/runs/{id}`
routes backward-compatible unless an active OpenSpec change explicitly replaces
them. Preserve `/ml/*` aliases.

Model outputs should remain explainable enough for UI, alerting, and demo flows:
include status, risk fields, confidence/quality signals, reasons, and stable
hashes where the current contract expects them.

Preserve these semantics:

- Dataset versions are immutable once materialized.
- Feature matrices use deterministic hashes and schema-drift checks.
- Runtime inference can load by `modelVersionId` when artifacts are available.
- Missing models or features should return explicit unavailable/status results,
  not crash the API.
- Maintenance windows excluded from ML arrive as `excludedIntervals`.

## Implementation Notes

FailureRiskBand has its own probability thresholds; do not reuse anomaly risk
thresholds because names coincide. Use RiskDriverDirection explicitly, preserving
signed logistic contributions versus global forest importance. Validate outgoing
FailureRiskDriver metadata with Pydantic rather than synthesizing missing fields.
Name model hyperparameters, probability columns, rounding and display limits.
Reject non-finite classifier probabilities before clamping; keep JSON wires and
artifact profiles stable when extracting these policies.

Use RuntimeModelType from schemas/model_states.py through preferences, model
identity, inventory, serving artifacts, dispatch and inference replies. Keep
ArtifactMetadata's narrower trained-only Literal subset; baseline is an inference
runtime, not a trained artifact. Parse external values with Pydantic and preserve
StrEnum string wires in JSON/model bundles. Do not convert enum decisions back
to strings or substitute algorithm identifiers for runtime types.

Prefer deterministic unit tests around service/model behavior and API tests
through FastAPI `TestClient`. Use temporary directories or fakes for artifact
store tests instead of mutating checked-in generated files under
`ml-service/models/`.

Keep ML runtime modules split by responsibility. Do not add more training,
inference, artifact-provider, approval-gate, model-card, cache, and response
assembly behavior to already broad service modules; extract focused runners,
scorers, providers, verifiers, or response factories first. Tests should use
fixture-scoped settings instances or explicit settings providers instead of
mutating the global `settings` singleton directly.
Keep runtime configuration in typed settings objects and infrastructure wiring.
Do not add generic `*ConfigService`, `*SettingsService`, or catch-all settings
modules for persisted or operator-managed choices; use names that describe the
business decision, policy, profile, artifact provider, or lifecycle use case.

When changing dependencies, keep `requirements.txt` and `pyproject.toml`
aligned.

## Domain Values and Numeric Policy

Mandatory preflight and completion gate: apply the repository's
[domain values and constants rules](../../../AGENTS.md#mandatory-domain-values-and-constants)
to new files as well as edits, including model/runtime helpers and tests. Reuse
the owning `Enum`/`StrEnum`; define it before consumers when the closed type is
missing. `str` annotations, named string constants and casts do not replace it.
Retain the enum through Pydantic models and business decisions; parse/serialize
at external boundaries. Extract meaningful text tokens and numeric policy into
purpose-named constants or typed settings. Inspect the diff AND new/untracked
files with `rg` before completion; fix violations in this change, not a follow-up.
Independent wire-format fixtures may retain literal expected values.

When writing or changing code, replace the legacy stringly typed style in the
changed flow; do not copy it into new code. Closed states, roles, modes, kinds,
and outcomes use the owning Python Enum/StrEnum.
Reuse existing definitions. Never add a global enum combining unrelated domains,
compare `"RUNNING".equals(entity.getStatus())`, call `.name()` to compare an enum
to a literal, or bypass the type with casts. Carry the type through entities,
records/DTOs, repositories and application decisions; parse/validate once at
external boundaries. Keep existing serialized and database values explicit.

Extract numeric limits, thresholds, retry counts, weights, sizes, defaults and
timeouts into named constants even when used once or only for presentation.
Names state purpose and units (for example `JOB_LEASE_TTL`,
`ANALYTICS_POLL_INTERVAL_MS`, `MIN_LABEL_COVERAGE`); use Duration/time APIs where
available. Share a constant when it represents the same policy, not merely the
same number. Use typed runtime configuration for operator-controlled policy.
Do not introduce `NUMBER_100`, unrelated constants bags, or formatting-only
substitutions. Ordinary empty counts, loop increments and mathematical identities
may stay literal; domain meanings of zero/one still need names.

Before finishing, search changed flows for raw domain comparisons and unexplained
numbers, including tests. Verify enum serialization/persistence and boundary
rejection when changing types; keep behavioral tests tied to explicit expected
contract values rather than importing the expected value from implementation.

## Validation

From `ml-service/`:

```powershell
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
.\.venv\Scripts\python.exe -m unittest discover -s app/tests
.\.venv\Scripts\python.exe -m uvicorn app.main:app --reload --port 8090
```

Start the server only when manual API verification is useful; otherwise prefer
the unit/API test suite.
