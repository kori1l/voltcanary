# VoltCanary — implementation queue

<a id="commercial-launch"></a>

[Parallel worktree assignments and coordination](../../docs/current/operations/parallel-development.md) apply across the queue. Keep scoped prerequisites and joint acceptance intact.

## Commercial launch

For a fresh start use **[console redesign, task 1.1](redesign-monitoring-console/tasks.md)**. On continuation, read the last evidence and take the next unfinished dependency in the table. An explicit user scope takes priority. CLI list order is modification time. Only this index sets priority. [Product direction](../../docs/target/product-vision.md) · [Journeys](../../docs/target/user-journeys.md) · [Baseline audit](../../docs/current/product-audit.md#plan).

| Order | Work | Dependency and exit |
| --- | --- | --- |
| 1 | [establish-organization-ownership](archive/2026-12-29-establish-organization-ownership/tasks.md) | Archived after verified company handover, continued monitoring and installer revocation. |
| 2 | [enforce-commercial-usage-limits](archive/2026-12-29-enforce-commercial-usage-limits/tasks.md) | Archived after shared allowance, paid execution, trial conversion and cleanup checks. |
| 3 | [deliver-ai-monitoring-onboarding](deliver-ai-monitoring-onboarding/tasks.md) | Uses 1 and 2 plus the applicable checks below. Demo and real inventory must reach saved widgets, rule, delivery and grounded explanation. |
| Parallel UI | [redesign-monitoring-console](redesign-monitoring-console/tasks.md) | Start discovery immediately. Review prototypes before broad layout changes. Integrate 1–3 before final browser acceptance. |
| Parallel protocols | [qualify-core-device-connectivity](qualify-core-device-connectivity/tasks.md) | Start fixtures immediately. Require separate HTTP, MQTT, Modbus TCP and OPC UA evidence on the integrated candidate. |
| Final | [qualify-hosted-commercial-launch](qualify-hosted-commercial-launch/tasks.md) | Agree targets before qualification. Require all preceding applicable checks. Evaluate real customer handover and public trial independently. |

### Single executor order

For a general continuation, resume the first incomplete eligible step below. Check the task files on every handoff. A scoped request takes priority.

1. Organization ownership from task 1.1 through handover.
2. Commercial usage limits through upgrade and cleanup tests.
3. Console redesign tasks 1.1 and 1.2 only. Submit the tablet prototypes for owner feedback. While feedback is pending leave 1.2 open and continue independent onboarding work.
4. AI monitoring onboarding including the applicable [existing checks](#launch-dependencies). Use the existing console until the new layouts are ready.
5. Return to console redesign. Resolve feedback before section 2, then finish sections 2–5 against the real workflows.
6. Qualify all four protocols on the integrated candidate.
7. Complete hosted qualification. Collect the targets in task 1.1 early. Record separate pilot and trial decisions. Neither decision deploys automatically.

<a id="execution"></a>

## Execution

1. Run `npm.cmd run openspec:list` and `npm.cmd run openspec:apply -- <change-id>` from the root. Read the selected proposal, design, tasks and every delta in specs. Read the corresponding baseline in openspec/specs when present. Load the relevant project skills.
2. Select the first eligible unchecked item. Check existing behavior with `rg` and a focused test. For an existing implementation close only the demonstrated gap. Preserve previous evidence, explicit task prerequisites and agreed user scope.
3. Implement the requested scope using existing owners and typed contracts. Keep translations in localization resources. Cover success, rejected access, failure and retry where applicable. Run focused tests while developing and one combined qualification pass after the requested functionality is complete.
4. For affected Java modules run `mvn -pl services/<service-name> -am test` in backend. For UI run `npm.cmd run typecheck`, `npm.cmd run test` and `npm.cmd run build` in frontend. Use authenticated Gateway flows for integration, with controlled fixtures and the AI verification skill for live runs. Never infer paid, destructive or deployment authorization from a checkbox.
5. Update owning docs and tests. Run `git diff --check`, inspect new files too, then `npm.cmd run docs:check`, `npm.cmd run structure:check` and `npm.cmd run openspec:validate`. Follow stricter checks in the selected change. A schema check proves only document validity.
6. Mark a box only after its declared evidence passes. Append a short record to the owning tasks file or link its existing report. Capture task IDs, build, environment, command or scenario, expected versus observed outcome, limitations and next unchecked ID. Redact secrets. Missing credentials, real equipment or failed tests leave the relevant item open. Never archive partial work.

<a id="launch-dependencies"></a>
<a id="ai-first-execution-priority"></a>
<a id="ai-assistant-orchestration-program"></a>
<a id="remaining-ai-execution-order"></a>
<a id="ai-dashboard-reliability-program"></a>
<a id="ai-creation-program"></a>

## Existing work used by the launch

These are scoped dependencies of the six changes above. Reuse matching evidence once. Keep unrelated scenarios open for the wider release. A5 is delivered. Keep one durable runtime and one budget ledger.

| Scope | Owner | Where to start and what to prove |
| --- | --- | --- |
| Harness | [standardize-ai-chat-verification](standardize-ai-chat-verification/tasks.md) | Before the first AI change freeze the versioned prompts, expected owner outcomes and cleanup IDs. Use 1.3–1.4 for authenticated replay and packaged evidence. Keep 1.5 separate. Never delete historical records as a side effect of a run. |
| A3 | [plan-ai-assistant-intents-with-durable-steps](plan-ai-assistant-intents-with-durable-steps/tasks.md) | Start at 1.9 with an in-flight review, completed receipt and reload. Compare graph revision and UI recovery against PostgreSQL. Reserve 99.1 for generic resources and 100.x for optional retrieval work. |
| Regression | [repair-docker-functional-regressions](repair-docker-functional-regressions/tasks.md) | Reproduce a saved creation followed by an edit. Check 4.8, 4.11, 4.12 and 4.3 together for immutable receipts, compatible facts, lifecycle and diagnostics. Reuse this run for 2.3 only with desktop and mobile evidence. |
| V | [verify-ai-dashboard-edit-outcomes](verify-ai-dashboard-edit-outcomes/tasks.md) | Start at 1.1 with independently expected widget IDs and field masks. Compare saved owner data before and after the requested edit. Reject silent no-ops and changed siblings before recovery runs. |
| A | [operate-alerts-with-assistant](operate-alerts-with-assistant/tasks.md) | Lists, explains, acknowledges and closes alerts and changes rules in the chat. Uses the alert owner contract and corpus v7 cases ALERT-01 to ALERT-10. Requires a live run with local delivery targets only. |
| R | [repair-ai-dashboard-planning-failures](repair-ai-dashboard-planning-failures/tasks.md) | Inventory call sites at 1.1 after V defines diagnostics. Test repeated failure, cancellation and exhausted budget. Never retry a domain write from a planning error. Report first attempt separately from recovery. |
| Preview | [redesign-ai-assistant-dashboard-preview](redesign-ai-assistant-dashboard-preview/tasks.md) | Check 11.1 against current naming and reload first. Map 11.2 and 12.2–12.3 to V and R evidence. Keep tram-specific replay and 99.1 open until their own scope is exercised. Do not rebuild the console here. |
| C3 evidence only | [ground-ai-device-dashboard-continuations](ground-ai-device-dashboard-continuations/tasks.md) | No standalone implementation. Replay create, reload, switch device and ambiguous reference through A3 and onboarding. Assert exact owner IDs, no use of failed drafts and no cross-account carryover. Preserve wider A6 criteria. |
| If enabled | [add-dashboard-deletion](add-dashboard-deletion/tasks.md) | Inspect existing DELETE and editor paths before 1.1. Verify owner, If-Match, stale drafts, hidden lists and intact independent assets. Keep 99.1 open until configured bindings are verified. Archive only after all tasks. |

<a id="configurable-operations-program"></a>
<a id="configurable-operations-execution-status"></a>

## Deferred and full-platform work

No automatic expansion of launch scope. Require an explicit request or an actual dependency of an enabled capability. Disable unqualified optional surfaces at the server boundary. The configurable program resumed after its earlier pause. G0, G1 and G4 are archived. G8 precedes final A6.

| Stage | Owner | Dependency and acceptance |
| --- | --- | --- |
| Optional | [suggest-device-names-from-inventory](suggest-device-names-from-inventory/tasks.md) | After group creation, sample only authorized examples in the current account. Test sibling collisions and an explicit override. Confirm the final names with one group approval. |
| Optional | [support-platform-languages](support-platform-languages/tasks.md) | Started on explicit request. The live-model check of the answer language in five languages needs authorization for a paid run. |
| Optional | [clean-up-code-quality-debt](clean-up-code-quality-debt/tasks.md) | Start on explicit request. Section 2 holds real defects and may be taken separately before launch. Land mechanical rewrites only when no other worktree has unmerged backend work. |
| Optional | [adopt-netty-multiprotocol-ingestion](adopt-netty-multiprotocol-ingestion/tasks.md) | Baseline current adapters and failure semantics before changing transport. Trigger only on explicit transport work. Compare per-protocol delivery, admission and reconnect results before rollout. |
| GX | [connect-external-business-databases](connect-external-business-databases/tasks.md) | Start with G1 identity and capability discovery on an isolated database. Verify revoked grants, partial results and uncertain writes by independent readback before enabling mutation. |
| G2 | [manage-spatial-features-and-map-selection](manage-spatial-features-and-map-selection/tasks.md) | Use G1 record IDs. Verify geometry validity, revision conflicts and map to table selection without leaking inaccessible records. Reuse this selector in G6. |
| G3 | [configure-quality-aware-event-streams](configure-quality-aware-event-streams/tasks.md) | Inspect checked capture work before 2.1 and 1.x. Test out-of-order observations, missing coverage and corrections. A latest sample alone cannot prove a complete interval. |
| G5 | [package-source-mappings-and-solution-templates](package-source-mappings-and-solution-templates/tasks.md) | Requires G1–G4 contracts. Bind a versioned source mapping in two independent accounts. Verify remapped references, rollback and absence of embedded secrets before publishing. |
| G6 | [build-configurable-operations-workbench](build-configurable-operations-workbench/tasks.md) | Integrate a single G1 table through existing native APIs. Compare manual preview and readback, denied fields and partial imports. Add G2, G3 and G4 surfaces only as their owners support them. |
| G7 | [compose-configurable-workflows-with-ai](compose-configurable-workflows-with-ai/tasks.md) | Reuse G6 capabilities and the durable assistant ledger. Compare AI and manual canonical reviews for the same input. Refuse unsupported operations and reconcile unknown outcomes before retry. |
| G8 | [qualify-cross-domain-configurable-workflows](qualify-cross-domain-configurable-workflows/tasks.md) | Prepare fixtures early. Final acceptance follows applicable GX and G1–G7 delivery. Separate real owner results from fixtures and require the held-out domain and full acceptance matrix. |
| A6 | [qualify-economical-ai-assistant-models](qualify-economical-ai-assistant-models/tasks.md) | Prepare corpus early. Run final qualification after G8 and remaining full-platform gates. Compare independent first-pass and recovered outcomes, total task cost and second-provider portability. Pilot evidence alone cannot close this change. |

Use the [architecture](../../docs/target/configurable-operations-platform.md), [A01–A66](../../docs/target/configurable-operations-acceptance.md) and [milestone details](HISTORY.md#configurable-operations-program) for M0–M4. Integrate manual, AI and evidence work per supported capability. Keep personal and corporate authorization identical across paths.

<a id="transit-stop-monitoring-program"></a>
<a id="device-variables-program"></a>

## Reference only

[Transit T1–T7](../reference/README.md) are unfinished examples outside the executable list. [Program history](HISTORY.md) preserves former orders, old prompts, variable and dashboard coverage and historical results. Its old instructions cannot override this queue.
[Spring AI](archive/2026-12-28-rebuild-assistant-with-spring-ai/tasks.md) and [connector identity](archive/2026-12-28-deduplicate-device-connector-targets/tasks.md) are archived.
