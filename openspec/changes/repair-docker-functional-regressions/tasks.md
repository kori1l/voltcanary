> **Regression** · [Current queue and completion rules](../README.md#execution)
> Reproduce a saved creation followed by an edit. Check 4.8, 4.11, 4.12 and 4.3 together for immutable receipts, compatible facts, lifecycle and diagnostics. Reuse this run for 2.3 only with desktop and mobile evidence.

## Status — 2026-11-24

Resumed by the user after the first repair batch and partial repeat qualification.
Backend/API/Docker repairs and their combined qualification are complete. The
ordinary desktop/mobile UI pass is now complete. The replaced OpenAI key now
authorizes real model calls. Live AI qualification still fails on workflow
selection/preparation, with trace capture reaching its 256-event limit.
See [system verification report](../../../docs/current/flows/system-verification-report.md)
for verified results, retained first-pass failures and environment limitations.
The change is not archived while task 2.3 remains open.

## 3. Enum refactoring qualification — 2026-12-07

- [x] 3.1 Run repository, complete backend, frontend and Python 3.12 suites; repair enum wire and workflow regressions without weakening current contracts.
- [x] 3.2 Start the Docker application stack, exercise authenticated owner, telemetry, dashboard and ML lifecycle workflows, and inspect runtime failures.
- [x] 3.3 Record repeat verification results and remaining limitations in the current system verification report.
- [x] 3.4 Repair duplicate-window deterministic result persistence and completed-job metric tags found in final runtime logs; qualify affected analytics tests and the real Docker flow.
- [x] 3.5 Qualify enabled AI workflows with the local deterministic provider and real owner services; repair boundary metric tag drift and restore the required HSL runtime dependency without treating this as cloud model acceptance.

## 4. Real model acceptance — 2026-12-08

- [x] 4.13 Repair PostgreSQL default-model replacement for existing and newly created model configs, test concurrent writers, and verify retirement recovery through the authenticated Docker Gateway.

- [x] 4.1 Run the two real-model checks in the supplied account without saving a dashboard; retain their failed outcomes and recorded model/trace evidence without credentials.
- [x] 4.2 Reject invented telemetry-window metrics using current owner discovery at preparation/execution and expose actual choices to the workflow.
- [ ] 4.3 Add exact graph dependency correction feedback without weakening validation; qualify the collected batch and record real-model repeat results and remaining capability limits.
- [x] 4.4 Reject dashboard dataRef proposals before domain compilation when current owner choices are missing; preserve NEED_CONTEXT as the route to actual data choices and replay the recorded invented-reference regression.
- [x] 4.5 Implement the missing registered latest-reading workflow and exact owner per-metric read, including measured zero, stale/future/empty evidence, access denial and durable human-readable results; qualify together before the Docker/live repeats.
- [x] 4.6 Repair read-only review/HTTP confirmation consistency and scope provider fact references to actual receipt facts; qualify mutation fences and the real UI read button without fabricating bindings or increasing model retries.
- [x] 4.7 Require explicit discovery before creation and treat loaded empty owner choices distinctly in the context-scoped provider operation schema; verify strict/native wire output and qualify the real dashboard preview before creation.

## 1. Collected regression repairs

- [ ] 4.12 Scope planner intents using owner-provided review lifecycle availability; qualify executed edit versus unexecuted refinement and preserve other workflows without adding retries.

- [ ] 4.11 Scope planner fact bindings per registered input type using actual stored receipt types, retain differently named compatible outputs, and repeat real dashboard editing without weakening graph admission.

- [x] 4.10 Consume successful orchestration controls without assuming a JSON response body, then reload durable conversation state; qualify empty HTTP 200 and existing conflict refresh behavior.

- [ ] 4.8 Scope planner supersession to mutable steps and preserve completed creation receipts when adding a later edit in the same conversation; qualify the executed-create-to-edit transition without weakening canonical graph checks.
- [x] 4.9 Replace generic analytics' implicit power selection with window-scoped owner numeric discovery, preserve explicit selections and empty/error distinctions, and remove text-derived metric guesses from alert navigation; qualify vehicle/custom-field coverage together.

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

- [x] 1.12 Answer conversation reads in the turn that asked them, rename a dashboard stated by its ID, support an explicitly empty dashboard, restrict question fields to registered parameters and keep the planner request within the model context. Qualify with READ-01, DASH-01, ASK-02 and PLAN-01 on a real model. The [recorded passes](../plan-ai-assistant-intents-with-durable-steps/tasks.md) of 2026-12-31 and 2027-01-01 cover all four cases.

## 2. Combined qualification

- [x] 2.1 Run affected backend checks and repository/OpenSpec checks after the implementation batch.
- [x] 2.2 Repeat Docker source/import/simulator, ML lifecycle, identity and enabled AI scenarios; inspect outboxes and runtime errors.
- [ ] 2.3 Verify desktop/mobile affected UI including real AI-assisted workflows and record query-plan improvement, failures, passes and explicit limitations in the current system report and contracts.

Tasks 4.3, 4.8, 4.11 and 4.12, 2026-12-31: the local parts are implemented.
DashboardCreationEditScenarioTest runs create, confirm, save and two later edits
through the composed planner runtime with a scripted provider and owner HTTP.
PlannerGraphFeedbackTest compares each correction code with graph admission. The
checkboxes stay open for the real-model repeat, which was not run. Use that repeat
with desktop and mobile evidence for 2.3.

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
