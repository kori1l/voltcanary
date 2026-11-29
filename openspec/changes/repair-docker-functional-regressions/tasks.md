## Status — 2026-11-24

Resumed by the user after the first repair batch and partial repeat qualification.
Backend/API/Docker repairs and their combined qualification are complete. The
ordinary desktop/mobile UI pass is now complete. The replaced OpenAI key now
authorizes real model calls. Live AI qualification still fails on workflow
selection/preparation, with trace capture reaching its 256-event limit.
See [system verification report](../../../docs/current/flows/system-verification-report.md)
for verified results, retained first-pass failures and environment limitations.
The change is not archived while task 2.3 remains open.

## 1. Collected regression repairs

- [x] 1.1 Preserve owner configuration revisions in internal source recovery and atomic cache replacement; cover delayed events and just-rotated credentials.
- [x] 1.2 Restore REVOKED sources on token replacement while preserving disabled-source/device/account fences.
- [x] 1.3 Migrate the device-wide latest telemetry index and retain query correctness.
- [x] 1.4 Correct optional SMTP health while retaining configured SMTP failure reporting.
- [x] 1.5 Validate webhook destinations before create/update persistence and correct smoke rejection diagnostics.
- [x] 1.6 Publish revision-fenced source runtime state for account/device disable, re-enable and deletion, including cold recovery.
- [x] 1.7 Route maintenance outcome reads and edits through the gateway.
- [x] 1.8 Pin ML transport to HTTP/1.1 and add bounded safe validation/transport diagnostics; qualify real training and inference.
- [x] 1.9 Update obsolete webhook fixtures and classify harness/AI fixture failures before final acceptance.
- [x] 1.10 Pin the UTC SQL timestamp convention in Docker Java processes and Maven test forks; retain all 2400 points across the DST-boundary regression.
- [x] 1.11 Repair browser-discovered fleet glyph disposal, agenda action visibility, operation-title search and saved-outcome draft guarding; qualify together.

## 2. Combined qualification

- [x] 2.1 Run affected backend checks and repository/OpenSpec checks after the implementation batch.
- [x] 2.2 Repeat Docker source/import/simulator, ML lifecycle, identity and enabled AI scenarios; inspect outboxes and runtime errors.
- [ ] 2.3 Verify desktop/mobile affected UI including real AI-assisted workflows and record query-plan improvement, failures, passes and explicit limitations in the current system report and contracts.

Task 2.3: query-plan evidence, API regression results and the report are recorded.
Desktop/mobile ordinary UI acceptance passed through the in-app browser on
2026-11-24, including the four newly collected UI repairs (494 frontend tests).
The original real AI request returned PROVIDER_HTTP_401. After the user replaced
the key, all four model calls in two new UI requests succeeded. Latest-reading
consultation failed to select a workflow, and dashboard preview ended in
INVALID_PLAN / PREPARATION_FAILED after domain rejection and a scheduled repair.
Database history and a model-free replay against the running Docker classes now
establish the causes: STEP and REPAIR both used invented f47bdb_power without any
dashboard-data refs; repeat revalidation exhausted trace capture and the required
CONTEXT_READ start threw 503 TRACE_CAPTURE_LIMIT before owner HTTP. The generic
failure projection mislabeled that as INVALID_PLAN/PREPARATION_FAILED. These
causes are diagnosed, not repaired by this investigation. History/error
persistence passed. Live AI create/edit/execute remains pending.
Retain this checkbox until that remaining workflow gate is performed. SMTP,
live HSL/MQTT and capacity qualification remain outside these passing fixtures.
