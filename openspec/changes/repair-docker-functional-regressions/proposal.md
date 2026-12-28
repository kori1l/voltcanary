## Why

The 2026-11-23 Docker campaign passed 2,182 backend tests, 490 frontend tests
and the ML unit suite, but exposed failures in real credential propagation,
simulator startup, notification validation and populated inventory reads.
Fix the collected regressions together before repeating qualification.

## What Changes

- Make account-scoped model default changes atomic so an operator can replace a
  retired model through the ordinary settings API.

- Preserve completed creation steps during later same-conversation edits by
  projecting valid supersession choices to the model. Remove implicit power
  from generic analytics and alert navigation; use actual owner metadata or
  explicit rule/configuration selections.
- Scope receipt fact choices by registered input type and expose those exact
  owner types to the planner. Preserve compatible outputs with different field
  names, and refresh plan controls after successful empty HTTP responses.

- Resume the two bounded real-model acceptance scenarios with the supplied
  account on December 8. Admit telemetry-window metrics only from the caller's
  owner catalogue, provide that catalogue in workflow context, and revalidate
  it at execution. Keep window navigation distinct from answering a latest
  measurement request. Report exact available dependency IDs to the planner's
  existing bounded format correction instead of a generic graph error.
- Complete the requested latest-reading workflow as READ_LATEST_TELEMETRY,
  separate from window navigation. Read exact per-metric owner evidence with
  units, observation/as-of timestamps and explicit freshness; retain zero,
  empty and access-error distinctions through the existing review/receipt/chat.
- Require explicit owner discovery before a new dashboard proposal. Scope
  provider data references and receipt facts, and preserve read-only execution
  without weakening mutation confirmation or immutable review fences.

- Resume complete qualification after the December enum refactoring. Preserve
  exact VCL JSON values and map keys, reject ordinal widget-setting metadata,
  retain dashboard request-binding HTTP 400, and deny creation-receipt replay
  for decommissioned devices. Refresh stale test fixtures while preserving
  strict production response validation.
- Correct the standalone monitoring startup command and give cAdvisor its own
  default host port 8091, avoiding dashboard-service's port 8089.
- Refresh frontend lockfile dependencies at container startup in Compose/local
  Kubernetes, and reject numeric profile/protocol ordinals in simulator saves.
- Poll Windows-mounted frontend sources so Vite invalidates transformed modules;
  render the existing no-telemetry 404 as empty inventory evidence.
- Preserve deterministic anomaly/risk identities during repeated telemetry-window
  recalculation, and expose successful and failed jobs with the same metric tags.
- Keep AI boundary metric tags consistent across success/rejection; qualify
  enabled workflows against the local provider and required HSL connector.

- Preserve the owner's comparable configuration revision during source cache
  recovery and serialize cache replacement so delayed events cannot restore
  stale credentials. Keep the normal telemetry path local.
- Restore a token-revoked source when its owner issues a replacement token;
  do not revive disabled sources or disabled devices/accounts.
- Index device-wide latest telemetry lookup without changing returned evidence.
- Treat absent optional SMTP configuration as unconfigured, while preserving
  health failures for configured but unreachable SMTP servers.
- Reject malformed webhook destinations during channel create/update.
- Read the actual ingestion batch `reason` in verification scripts.
- Propagate account/device lifecycle changes to source runtime caches and cold
  recovery without reactivating independently disabled or revoked sources.
- Route maintenance outcomes through the gateway.
- Use HTTP/1.1 for the ML ASGI server, which rejects JDK cleartext HTTP/2
  negotiation; retain bounded transport and safe validation failure diagnostics.
- Preserve bounded exception cause types in the assistant's existing model-call
  trace and fixture phase/line diagnostics; keep uncertain-call no-retry fences.
- Repair browser-discovered map glyph disposal and maintenance agenda layout,
  operation search and saved-outcome draft guards.

## Capabilities

### New Capabilities

- `assistant-telemetry-evidence`: read-only owner-backed latest metric evidence.

### Modified Capabilities

- `assistant-model-routing` — atomic replacement of the provider's default model.

- `assistant-dashboard-preview`: owner discovery before a creation proposal.
- `ingestion-source-runtime-config`: revision-fenced recovery and token renewal.
- `telemetry-console-experience`: indexed latest reads for populated inventories.
- `verified-user-identity`: optional recovery-mail health semantics.
- `alert-notifications`: webhook destination validation.
- `maintenance-console-experience`: reachable outcome edits.
- `ml-deployment-operations`: compatible HTTP transport and actionable diagnostics.
- `vehicle-map-console`: safe independent glyph-root cleanup during navigation.

## Impact

Device, ingestion, telemetry, identity and alert services; a portable telemetry
index migration; internal source DTO revision; smoke diagnostics and current
contracts/verification evidence. No new provider, external notification, paid
model campaign or default-off configurable feature is enabled.

The resumed batch adds the device-owned inactive-source reconciliation/index,
gateway outcome routing, safe ML/assistant failure diagnostics and explicit UTC
Java test/Docker entrypoints. Existing local topics/data are retained and repaired.
