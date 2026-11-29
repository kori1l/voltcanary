## Why

The 2026-11-23 Docker campaign passed 2,182 backend tests, 490 frontend tests
and the ML unit suite, but exposed failures in real credential propagation,
simulator startup, notification validation and populated inventory reads.
Fix the collected regressions together before repeating qualification.

## What Changes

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

### Modified Capabilities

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
