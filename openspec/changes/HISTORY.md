# Historical plans and evidence

Reference only. Use the [active queue](README.md) for selection. Old prompts, stop notes and priority instructions below describe previous decisions.

## Proposed device naming improvement — 2026-12-16

[`suggest-device-names-from-inventory`](suggest-device-names-from-inventory/proposal.md)
captures a future enhancement to suggest names using comparable devices in the
user's authorized inventory. Implementation and qualification are pending.

## Proposed ingestion transport change — 2026-11-19

[`adopt-netty-multiprotocol-ingestion`](adopt-netty-multiprotocol-ingestion/proposal.md)
plans Netty transport/protocol/domain-adapter/core boundaries for HTTP, external
MQTT and active HTTP/Modbus/OPC UA clients. Documentation only; all implementation
and qualification tasks remain unchecked. This independent transport scope
preserves configurable mapping/capture ownership and changes no AI release order.
See [target contract and acceptance](../../docs/target/ingestion-event-transport.md).

<a id="ai-first-execution-priority"></a>

## Full platform release order — 2026-11-14

For the first hosted release use the [commercial launch](#commercial-launch).
The full platform release includes the wider program and its outstanding acceptance.
G0 is complete and [archived](archive/2026-11-17-define-vcl-language-contracts/tasks.md).
G1 owner delivery is complete and [archived](archive/2026-11-17-define-configurable-domain-data/tasks.md).
G4 temporal rule execution is complete and [archived](archive/2026-11-18-compile-declarative-temporal-rules/tasks.md).
Follow owner dependencies and the configurable-platform milestones, alongside the
remaining product and assistant work. Complete release scenarios and G8
platform acceptance before [A6](qualify-economical-ai-assistant-models/tasks.md),
the final model and rollout qualification. Collect repeatable end-to-end
scenarios and evidence in their owning changes as implementation lands.
Superseded transit proposals contribute their applicable acceptance scenarios
through the configurable platform owners.

Implementation checkpoint2026-11-11: P0 and core runtime tasks2.1–2.3 are verified
with core1.9.9, atomic schema2 plan checkpoints and Java21/PostgreSQL evidence.
Task3.1 also passes13 ordinary-API Docker checks on2026-11-12, including exact
create/update readback, two restarts, partial failure and receipt reuse.

The 2026-11-13 checkpoint adds atomic requirements, typed answer binding,
bounded name consultations, and restart recovery for current plans. The scoped
GPT-5 nano continuation and Chromium acceptance passed. The change is archived.
See the
[current checkpoint](archive/2026-11-13-adopt-langgraph4j-agent-orchestration/design.md#atomic-requirements-and-answer-binding--2026-11-13).

### Next work after LangGraph4j

A5 is archived with all 52 tasks complete. Remaining V/R/C3 and preview
implementation and functional verification precede A6. A6 owns the final
shared model-quality, cost, portability and rollout evidence.

The A5 delivery was a reviewed device → supported source → dashboard → edit
workflow. Check ordinary device creation without a connector, continuation after
reload, switching between two authorized devices, and an edit saved to the same
dashboard ID with unrelated widget settings and bindings preserved.

A5 steps 1–3 below record the completed sequence. Active work starts at step 4.

| Order | Work | Exit evidence |
| --- | --- | --- |
| 1 | [A5 core workflow parity](archive/2026-11-14-migrate-ai-assistant-workflows-to-domain-skills/tasks.md), tasks 1.1–1.5 and 1.7. Start with 1.1 and use current code and tests to identify the remaining device → source → dashboard gaps. | Parity matrix distinguishes covered cases from missing work, with focused offline evidence for each supported flow. |
| 2 | A5 task 2.3. Prepare and run the bounded first-pass checkpoint under its existing live authorization and evidence conditions. A6 corpus and harness preparation can proceed in parallel. | Original candidates scored against independent expected outcomes with automatic corrections and model judges disabled. |
| 3 | Finish A5 integration with [A3 recovery](plan-ai-assistant-intents-with-durable-steps/tasks.md), [V outcome verification](verify-ai-dashboard-edit-outcomes/tasks.md) and [R recovery](repair-ai-dashboard-planning-failures/tasks.md). Use [C3](ground-ai-device-dashboard-continuations/tasks.md) to track device/dashboard continuity evidence. G7 supplies only the requirements/consultation capabilities that the selected workflow needs. | One shared runtime and ledger. Applicable offline recovery, confirmation, preservation and exact saved-result checks pass. |
| 4 | [Configurable platform](#configurable-operations-program) and remaining release changes. Integrate the completed G1 owner through G6/G7 and follow the remaining dependencies through G8. | End-to-end evidence for each release scenario, including applicable V/R/C3/preview functional checks. |
| 5 | [A6 qualification](qualify-economical-ai-assistant-models/tasks.md). | Independent first-pass, recovered and final outcomes across the release scenarios, complete-task cost, second-provider portability and rollout evidence. |

Separate from this implementation sequence, review archive readiness for the
completed [Spring AI migration](archive/2026-12-28-rebuild-assistant-with-spring-ai/tasks.md).
[Dashboard deletion](add-dashboard-deletion/proposal.md) is an independent
product follow-up. [T1–T7](#transit-stop-monitoring-program) supply reference
scenarios and requirements for the configurable milestones.

The [detailed AI gates](#remaining-ai-execution-order) apply within this order.
The archived graph adoption supplies existing runtime evidence. A3/A5/V/R/G7
retain their own acceptance for any wider scope. G7 and A5 reuse the same
requirements/consultation runtime. Optional RAG and sophisticated routing stay
outside the first ordinary-device/dashboard workflow.

Existing supported APIs are sufficient to begin. If a selected agent workflow
actually needs a missing owner capability, document the exact dependency and
implement only that prerequisite slice (or select a supported first workflow).
Do not declare a RULE executable or fake a table/source owner to bypass a gate.
Broader platform work is deferred, not deleted, archived, marked complete or
technically made dependent on the agent. Live campaigns, provider settings and
default enablement are not authorized by this planning change.

The new change owns library/cutover tasks; A3/A5/V/R/G7/A6 keep their original
domain and quality criteria. One evidence set may satisfy overlapping tasks
only when their full criteria actually pass. No task is checked by this reorder.

<a id="configurable-operations-program"></a>

## Configurable operations platform — 2026-11-03 scope correction

**Current product direction:** reusable typed collections/relations, source
mapping, spatial objects, temporal derivations/rules and AI authoring over the
same ordinary APIs. HSL stop monitoring, fleet work duration and cold-chain
monitoring are solution configurations and acceptance examples.
<a id="configurable-operations-execution-status"></a>
**The [current release order](#ai-first-execution-priority) continues this program
with the remaining owner changes after G0 and G1 completion.** Current platform work:
G0/M0 parser/registry/static compiler, all21 scalar kernels (circle/WGS84 profile)
and real owner bundle preparation are verified. G0 is archived with all 25 tasks
complete. Shared registry publication and native UI/AI parity are verified.
G1 is archived with all 13 top-level tasks complete. Verified delivery includes
reviewed CSV/JSONL imports, generation replacement and chunk recovery, schema
migration, workspace field and row grants, captured history and retention.
The declared native PostgreSQL workload meets its p95 gate. The broader M1
integration and cross-domain acceptance remain in their owning changes.
The first G1/M1 native
schema slice now implements signed reservation/review/apply/reconcile, typed
provisioning and scoped describe/real compiler metadata. Reviewed native single-row
CAS, exact receipts/history capture and signed bounded LIVE seek queries also
exist. G6 adds the native /data manual table/row workbench and shared
registry publication; G7 adds default-off native table AI authoring with the same
typed review, reserved IDs and exact receipt/schema readback. Broad composition and
live model qualification remain pending. Continue actual
owner/bundle and shared AI M1 wiring. Analytics now has the signed native dataset
HTTP metadata adapter with immutable pins and fresh owner fences; its controlled
HTTP tests do not qualify cross-service RULE execution. Device source schema
journals and signed source binding metadata now exist, with conservative legacy
capture capabilities. G3 now publishes sanitized schema envelopes and provides an
explicitly selected durable Boolean/TEXT accepted-input journal with exact pending
schema recovery and UNKNOWN upstream coverage; it still cannot qualify temporal
capture readiness or negative evidence. Alert-service reserves and inspects RULE/output/receipt identities
under fresh account authority. Reviewed source/native-field grants now have
private prepare/confirm/inspect, immutable receipts and monotone epoch revocation;
the signed compiler grant adapter verifies exact scopes and fresh epochs. These
increments do not activate RULEs or implement atomic alert/effect admission. Continue
qualified operator/readiness/cost checks and G0 bundle owner composition.
G0 now composes the signed source/native/grant/policy adapters for document-bound
STATIC_TYPED_IR compilation, including exact field grants and fresh owner fences.
The559-test analytics reactor and19-case final focused follow-up pass; this adds
no executable bundle, public RULE route or runtime readiness attestation. Continue
qualified runtime/cost checks and public bundle preparation under G0/1.4.
The ordinary Compose owner smoke now verifies real native provisioning/two typed
rows, reviewed grant/policy APIs, static compilation and actual grant revocation
using a separate synthetic account. It qualifies that static integration only;
no executable bundle, customer-data or live model-quality claim is made.
These increments do not complete M1 or
G0. Snapshot/import/migration and subsequent
owner/runtime/UI/AI milestones remain pending. Continue eligible G0/M1 work before
selecting dependent changes; do not restart the superseded transit queue.
Earlier stop statements in historical amendments describe the previous state.
Live/paid model campaigns and provider settings are not resumed by this instruction.

Reviewed private-reference evidence-policy metadata and its signed compiler
adapter are now verified prerequisites (G4/4.4 and G0/2.6). Exact grant epoch/scope
and explicit retention/reference budgets are fenced; policy creation is not
evidence storage, retention execution or alert/effect admission. The full backend
checkpoint passed1297 tests. Actual capture generations/cutover, private telemetry
readiness and signed source capture descriptions now pass the1323-test clean full
backend checkpoint (G3/4.4–4.5, G0/2.7). Legacy facts keep their original profile;
generation is never derived from schema identity. Journal readiness and a captured
head do not qualify upstream coverage, negative evidence or RULE runtime.
Continue qualified operator/readiness/cost checks and bundle composition; do not
infer execution qualification from these owner APIs.

G4/5.1 now supplies the pure versioned FIXED/ROLLING/local-calendar window
assignment kernel, with microsecond boundaries, bounded fan-out and timezone
replay pins. Its46 focused cases and390-test analytics reactor pass. This does
not implement aggregation, watermarks/completeness, durable state or rule effects;
continue these prerequisites before claiming G0 runtime-ready bundle integration.

G4/5.2 adds pure bounded interval-union/exclusion arithmetic with exact clipping,
UNKNOWN/open/null handling and scope/version fences. Thirty new cases and the
420-test analytics reactor pass, including shared scalar/geometry/compiler and
PostgreSQL regression. G4/1.2 now records the already completed G0 scalar kernel
requirement; this is traceability alignment, not new scalar implementation.
Source/reference completeness, actual aggregation/finalization, durable runtime
and effect admission remain separate pending work.

G4/5.3 now implements pure supplied-batch COUNT/SUM/MIN/MAX/AVG reductions from
shared typed IR with pinned decimal policy and exact window membership. The38
focused cases and458-test analytics reactor pass, including compiler-to-kernel,
rolling/DST/month, precision/UNKNOWN/budget and correction-batch vectors. Stateful
grouping, coverage/finalization, durable corrections and actual effect admission
remain prerequisites; this arithmetic does not qualify executable RULE bundles.

G4/5.4 adds pinned pure root timing arithmetic: exact future-skew quarantine,
minimum required source/reference progress minus lateness once, UNKNOWN required
progress and separate idle expiration. Nineteen focused cases and the477-test
analytics reactor pass. Qualified progress owners, monotone durable watermarks,
actual coverage/finalization and effect admission remain pending. Idle expiration
does not establish observed exit or absence; do not mark G4/3.1 complete.

G4/5.5 adds isolated keyed state/inbox infrastructure with immutable execution
pins, full key tuple/hash checks, database-clock lease fencing, CAS and atomic
input receipts. The1480-test full backend checkpoint passes; subsequent SQL/lock
timeout hardening passes26 H2/PostgreSQL cases. No worker/route/activation is
introduced. Continue atomic timers/derived/rekey/outbox and actual owner/generation/
coverage/evaluator integration under G4/5.6; state/inbox is not a durable RULE runtime.

G4/5.7 adds atomic bounded timer schedules and exact revision/digest/due-time
consumption in that same keyed transaction. Observation/timer input namespaces
cannot collide, and corrected timers invalidate old candidates. Forty-four
H2/PostgreSQL cases and the521-test analytics reactor pass, including lost ACK,
rollback and restart. No active scheduler, outbox or evaluator/owner admission is
introduced; continue G4/5.6 and preserve all coverage/finalization/effect gates.

G4/5.8 adds bounded immutable output/ACK metadata in the same state/timer/inbox
transaction. Rekey preserves account/rule/epoch, exact output reuse retains its
original record and changed content conflicts. Seventy H2/PostgreSQL cases and
the547-test analytics reactor pass, including expiry during output work, rollback,
lost ACK and receipt races. No sender, derived/rekey consumer, alert effect or
qualified owner/grant/generation/coverage/evaluator admission exists yet. G4/5.6,
1.4 and4.3 remain open; no activated RULE runtime or new all-module test claim.

Authoritative [architecture](../../docs/target/configurable-operations-platform.md).
G4/5.9 now adds atomic local REKEY consumption into a supplied target transition
and source ACK, with source-qualified identity, ordered dual-key locks and verified
immutable receipts. The102 H2/PostgreSQL cases and593-test analytics reactor pass.
This is not an autonomous evaluator/worker or owner/grant/generation/coverage
admission; those5.6/1.4/4.3 gates and actual alert effects remain open.
This program supersedes the specialized T1–T7 implementation queue below.
G4/5.10 adds pure observed_within/sustained duration-witness arithmetic with an
explicit bounded hold contract, actual zero-duration witnesses and full partition/
plan fences. Its22 cases include200 independent oracle batches; the615-test
analytics reactor passes. Coverage, actual occurrence routing and durable evaluator/
effect admission remain pending; this kernel does not close5.6/103.1/G0/1.4.
G4/5.11 adds a bounded durable single-witness profile using that kernel, keyed
state and integrity-checked input/result receipts. V039 preserves legacy rows;
corrections retain immutable prior results. The128 H2/PostgreSQL cases and641-test
analytics reactor pass. Actual source/owner/coverage admission, autonomous graph
execution and materialized/alert effects remain5.6/1.4/4.3 prerequisites.

G3/4.6 and G0/2.10 now read bounded actual accepted observations through private
telemetry, the freshly signed source owner and the analytics captured-head adapter.
Exact schema/generation/checkpoint/field fences, same-time facts, byte paging,
revocation races and stored-payload integrity are verified. V020 preserves legacy
payloads/generations without backfilling checksums. The1697-test full backend
reactor passes across16 modules. This is retained local-prefix access with UNKNOWN
coverage and UNQUALIFIED clocks, not temporal/operator/cost readiness or public
bundle admission; G0/1.4 and1.5 remain open.

G0/2.11 binds static RULE compilation to signed journal cuts and applies a total
input-count limit to their pinned checkpoint spans. The 28 focused owner adapter
tests pass. Qualified coverage, evaluator cost and bundle admission remain
under G0/1.4.

G0/2.12 checks the pure reducer and bounds window memberships for a direct
signed journal cut. Prepared batches retain the original cut and check owner
authority before and after paging. The 115 focused tests pass. Runtime readiness
and coverage remain under G0/1.4.

G0/2.13 reads a complete bounded local journal prefix for window input and pins
its canonical content independently of page boundaries. It rejects duplicate
events, excess bytes and mid-read revocation. Upstream coverage remains UNKNOWN.

G0/2.14 evaluates a local diagnostic window with the shared reducer and explicit
unknown coverage and clock quality. G0/2.15 rechecks authorization after bundle
storage and before returning it. Qualified source progress and durable operator
readiness remain under G0/1.4.

G0/2.16 checks source runtime readiness independently of static compilation.
Both current source profiles fail that check. G0/2.17 revalidates the stored
manifest and exact canonical bytes during restore.

Complete normative contracts:
[VCL types/methods](../../docs/target/configurable-operations-language.md),
[JSON grammar](../../docs/target/configurable-operations-language.schema.json),
[examples](../../docs/target/configurable-operations-language.examples.json),
[physical storage/customer DB adapters](../../docs/target/configurable-operations-storage.md),
[strict imports](../../docs/target/configurable-operations-imports.md) and
[A01–A66 acceptance](../../docs/target/configurable-operations-acceptance.md).
These replace tentative interpreter/storage decisions. Complete design does not
claim implemented capabilities or measured performance.

[Alignment audit](../../docs/target/configurable-operations-spec-alignment.json)
covers every active change/spec file. Completed migration/core snapshots and
archived historical evidence are preserved; pending deltas carry the new contracts.

| Stage | Generic change | Prerequisite / boundary |
| --- | --- | --- |
| G0 | [VCL grammar, types and compiler front end](archive/2026-11-17-define-vcl-language-contracts/proposal.md) | Complete and archived; explicit closed contracts and generated UI/AI capabilities |
| G1 | [Configurable data collections and temporal relations](archive/2026-11-17-define-configurable-domain-data/proposal.md) | Complete; dense typed native storage and optional features |
| GX | [Customer database adapters](connect-external-business-databases/proposal.md) | G0/G1 identity; direct reads, optional projections, verified writes |
| G2 | [Spatial features and map/table selection](manage-spatial-features-and-map-selection/proposal.md) | Generic geometry; G1 for record links |
| G3 | [Source mapping, observations and capture quality](configure-quality-aware-event-streams/proposal.md) | Existing source/ingestion/telemetry owners; optional G1 entity bindings |
| G4 | [Declarative derivations and temporal rules](archive/2026-11-18-compile-declarative-temporal-rules/proposal.md) | Complete. Reviewed activation, durable VCL execution, historical corrections and fenced alert effects. |
| G5 | [Source mappings and reusable solution packages](package-source-mappings-and-solution-templates/proposal.md) | G1–G4; HSL/GTFS becomes an adapter/template package |
| G6 | [Manual table/map/rule/evidence workbench](build-configurable-operations-workbench/proposal.md) | G1–G4; optional G5 templates |
| G7 | [AI composition over shared platform capabilities](compose-configurable-workflows-with-ai/proposal.md) | G1–G4/G6; existing A5/V/R and one A2 ledger |
| G8 | [Cross-domain qualification](qualify-cross-domain-configurable-workflows/proposal.md) | Harness begins early; final evidence after G1–G7 |

G0/G1/GX/G2–G8 are ownership boundaries, not a waterfall. After explicit resume,
M0 fixes parser/compiler/fixtures; M1 integrates native/external data, strict
imports, map and simple rule with manual UI **and AI**; M2 proves covered sessions
and HSL; M3 proves assignment/interval corrections and fleet work; M4 qualifies
the complete declared contracts and a third held-out domain. G6/G7/G8 participate
in every milestone. A milestone/demo does not qualify the finished platform.
New labels, rows, thresholds or relationships must not require a new core
evaluator branch. Detailed gates and failure cases are in A01–A66.

The previous transit changes remain proposed historical design/fixture references,
not eligible implementation targets. Do not archive them as implemented or mark
their tasks complete. Reuse their evidence/unknownness/receipt requirements in
G1–G8. A6 follows G8 in the release order. G7/G8 reuse the assistant owners
and do not reset quality gates, historical failures or rollout authorization.

<a id="transit-stop-monitoring-program"></a>

## Transit stop monitoring program — 2026-11-03

Status: **superseded as an implementation queue** by the configurable operations
program above. Retained as a scenario/requirements reference; do not select T1–T7
for implementation. The user requested an HSL
bus → actual trip/stops → reusable zones → required-stop service rule → alert →
AI setup scenario and selected **only mandatory stops**. No runtime changes,
live source connections, paid trials or notification sending are authorized by
these planning artifacts.

Authoritative [architecture](../../docs/target/transit-stop-monitoring.md),
[acceptance](../../docs/target/transit-stop-monitoring-acceptance.md) and
[24-family seed manifest](../../docs/target/transit-stop-monitoring.scenarios.json).
Current HSL latest-position sampling is insufficient for door absence detection.
Schedule membership alone does not establish mandatory door opening.

| Stage | Change | Prerequisites / exit |
| --- | --- | --- |
| T1 | [Transit reference catalogue and explicit mandatory policies](../reference/add-transit-reference-catalog/proposal.md) | Existing device/source ownership; immutable actual trip/stop evidence |
| T2 | [Operational observations and coverage](../reference/preserve-vehicle-operational-events/proposal.md) | Existing ingress/source auth; independent of T1/T3 |
| T3 | [Reusable revisioned spatial zones](../reference/add-reusable-spatial-zones/proposal.md) | Manual circles independent; transit associations consume T1 |
| T4 | [Required-stop service evaluator and alerts](../reference/detect-required-stop-service/proposal.md) | T1–T3 owner contracts; deterministic, durable, no LLM runtime dependency |
| T5 | [Manual workspace and dashboard evidence](../reference/add-transit-monitoring-workspace/proposal.md) | T1–T4; reuse common preview, owner capabilities and private drafts |
| T6 | [Reviewed AI setup, bounded workers and model profiles](../reference/orchestrate-reviewed-transit-monitoring/proposal.md) | T1–T4, plus T5 for dashboard capabilities; reuse A2/A3/A4/A5/V/R |
| T7 | [Scenario and profile qualification](../reference/qualify-transit-stop-monitoring/proposal.md) | Harness/fixture design starts early; final release gate after T1–T6 |

The original transit-first order is withdrawn. Implement shared capabilities
under G1–G8 after explicit resume; HSL is a G5 solution package and G8 fixture,
not the platform's domain model. Preserve exact trip/stop identity and do not
silently truncate route data when that package is implemented.

The current release order above governs the remaining assistant work.
Use the existing assistant, ledger, semantic compiler and V/R owners; no duplicate
engine or independent worker budgets. T6 implements transit-specific additions;
T7 evidence can be reused by A6 but does not close old tasks without satisfying
their full original criteria. Existing failed model evidence and default-off
gates remain open. Creating proposals does not check implementation tasks.

## Explicit Spring AI migration — 2026-10-29

The user explicitly requests [rebuild-assistant-with-spring-ai](archive/2026-12-28-rebuild-assistant-with-spring-ai/proposal.md):
Spring AI 2 plus the prerequisite shared Spring Boot 4 upgrade. This change takes
precedence over the A5/A6 queue during the cutover. Reuse their durable state,
contracts and domain guards. Do not mark unfinished A5/A6 quality requirements
complete because framework/offline tests pass. New generation uses one Spring AI
runtime; legacy stored reviews retain read/execute compatibility. Paid model
campaigns are not authorized by this migration.

<a id="ai-assistant-orchestration-program"></a>

# Skill-based assistant orchestration program — 2026-10-26


## Актуальность ченджей и архив — 2026-10-28

**LangGraph4j и A5 завершены. A6 завершает [очередь релиза](#ai-first-execution-priority).**
Ниже сохранена история этапов ассистента. A1/A2/A4 архивированы 2026-10-28
с переносом требований в `openspec/specs/`; из активного списка они исключены. Список папок и число открытых чекбоксов
не задают порядок и не означают, что всё нужно реализовывать заново.
Старые requirements сохраняются до проверки, даже если их реализация передана
другому владельцу. Поэтому складывать проценты этих ченджей в процент готовности
AI нельзя: часть приёмочных требований пересекается.

| Чендж в списке | Фактическое состояние | Что делать и когда |
| --- | --- | --- |
| [define-ai-assistant-skill-contracts — A1](archive/2026-10-28-define-ai-assistant-skill-contracts/tasks.md) | 7/7; внутренние контракты проверены офлайн, архивирован 2026-10-28 | Переиспользовать. Отдельной очереди реализации нет; архивирование завершено, без заявления о готовности всего AI |
| [route-ai-assistant-models-and-budgets — A2](archive/2026-10-28-route-ai-assistant-models-and-budgets/tasks.md) | 9/9; внутренние routing/budget проверены офлайн, архивирован 2026-10-28 | Сохранять единый бюджет и PINNED; интеграционные исправления входят в A5, квалификация — A6 |
| [plan-ai-assistant-intents-with-durable-steps — A3](plan-ai-assistant-intents-with-durable-steps/tasks.md) | 8/9; runtime есть, полная интеграционная приёмка1.9 открыта | Закрыть оставшуюся проверку в A5; не строить runtime заново |
| [load-ai-assistant-skill-context-on-demand — A4](archive/2026-10-28-load-ai-assistant-skill-context-on-demand/tasks.md) | 8/8; внутренние context/loading проверены офлайн, архивирован 2026-10-28 | Переиспользовать; качество конкретных skills/context доводить внутри A5 |
| [migrate-ai-assistant-workflows-to-domain-skills — A5](archive/2026-11-14-migrate-ai-assistant-workflows-to-domain-skills/tasks.md) | 52/52 задач выполнены; чейндж архивирован | Следующая проверка качества и стоимости относится к A6 |
| [verify-ai-dashboard-edit-outcomes — V](verify-ai-dashboard-edit-outcomes/tasks.md) | 0/14; частичные структурные проверки уже есть | Довести проверку смыслового результата в конце A5; итоговые live/browser доказательства — A6. Не отдельный этап перед A5 |
| [repair-ai-dashboard-planning-failures — R](repair-ai-dashboard-planning-failures/tasks.md) | 0/15; часть wiring/recovery есть | Отказоустойчивость и исправления — в конце A5, после измерения первых ответов; итоговая приёмка — A6 |
| [ground-ai-device-dashboard-continuations — C3](ground-ai-device-dashboard-continuations/tasks.md) | 0/8; требования актуальны, отдельный старый путь остановлен | Реализовать continuity/реальные capabilities через A3/A4/A5, проверить в A6; старый regex-путь не возобновлять |
| [redesign-ai-assistant-dashboard-preview](redesign-ai-assistant-dashboard-preview/tasks.md) | 35/42; общий preview/чат уже реализован, семь задач — отложенная приёмка | Сохранить существующий UI; закрывать оставшиеся пункты по evidence A5/V/R/A6, без второго preview или новой независимой очереди |
| [qualify-economical-ai-assistant-models — A6](qualify-economical-ai-assistant-models/tasks.md) | 0/10; итоговая квалификация не выполнена | **После A5:** качество, экономика, полный corpus, browser/execution, переносимость и rollout. First-pass и успех после repair считать отдельно |
| [add-dashboard-deletion](add-dashboard-deletion/tasks.md) | 0/5; реализация написана, проверка отложена | Отдельная не-AI работа по явному запросу; AI от неё не зависит. Этот аудит не разрешает тестовое удаление данных |

**Порядок действий:**
1. В A5 разобрать текущие ошибки и довести skills, актуальный контекст и strict output.
2. В A5 закончить core workflows/точные правки, используя прежние компиляторы.
3. Зафиксировать качество первых кандидатов без automatic repair/model judge;
   обязательные planner/step/context вызовы учитывать, исходные провалы не скрывать.
4. В конце A5 реализовать недостающие V/R, recovery UI и интеграционную приёмку A3.
5. В A6 независимо квалифицировать обе конфигурации и полную цепочку; затем закрыть
   подтверждённые требования V/R/C3/preview и формализовать архивирование владельцев.

При реализации каждого блока читайте его требования, а evidence связывайте между
владельцами: архивировать все связанные ченджи одной только правкой чекбоксов нельзя.
Удаление дашбордов не является ни шагом1, ни обязательным шагом6 этой AI-очереди.
Подробный порядок и промпт следующего запуска — [ниже](#remaining-ai-execution-order).

Новый механизм работает как основной **локально**, но не квалифицирован:
последний live-12 — 1/5 шагов и 0/2 полных диалогов. В этом аудите runtime,
проверки модели, настройки провайдера, данные и статусы выполнения задач не меняются.
Ниже сохранены история этапов и подробное распределение требований.

**2026-10-28 implementation follow-up:** A5 tasks2.1–2.2 verified offline;
separate HSL/source and versioned persisted-draft slices are partial. Diagnostic
checkpoint01 and linked non-independent reevaluation02 both remain0/9; the latter
stopped at the shared time ceiling after preparation/format failures. Frozen
live-12 remains1/5 and0/2. A5 first-pass acceptance is not complete, so final V/R,
A3 integration closure and A6 are not accepted or archived. See
[A5 factual evidence and next work](archive/2026-11-14-migrate-ai-assistant-workflows-to-domain-skills/tasks.md).



Status: **A1/A2 internal boundaries implemented and verified offline on 2026-10-26**
under the user's explicit implementation request. At that milestone generation
was disabled and no live trials ran. A3 runtime boundaries are implemented
and offline-verified (8/9 tasks); PostgreSQL/frontend acceptance in task 1.9 is
explicitly deferred. A4 context/loading boundaries are implemented and offline-verified
(8/8 tasks); V/R integration and A5-A6 remain unfinished. The following
queue supersedes the previous implementation order; historical evidence,
unfinished acceptance criteria and default-off release gates are retained.

**2026-10-27 local integration:** the user's subsequent request explicitly
authorized primary generation and real-model Docker checks. The local `.env`
enables v2; deployment defaults remain off. A5 production wiring, 13 registered
tool contracts, shared review/progress UI and bounded V/R integration are in
progress. Latest live-12 remains failed (1/5 turns, 0/2 dialogues). Initial live runs failed and are retained separately; this is not
A5/A6 completion or model qualification. See the
[current local integration contract](../../docs/current/api/ai-agent-api.md#local-primary-integration-2026-10-27-qualification-pending).

First-pass evidence: [A1 tasks](archive/2026-10-28-define-ai-assistant-skill-contracts/tasks.md),
[A2 tasks](archive/2026-10-28-route-ai-assistant-models-and-budgets/tasks.md),
[current API boundary and validation](../../docs/current/api/ai-agent-api.md#assistant-v2-contract-boundary-a1-2026-10-26).
Two offline scenarios passed; structure and strict OpenSpec passed. Full service,
PostgreSQL/browser/provider qualification was intentionally deferred. Next eligible
implementation moved on to A3 under the subsequent continuation request; its
[evidence and remaining acceptance](plan-ai-assistant-intents-with-durable-steps/tasks.md)
retain the user's limit of two narrow offline scenarios. A3 is not archived. A4
context assembly subsequently implemented scoped readers/request factories; see
[A4 evidence](archive/2026-10-28-load-ai-assistant-skill-context-on-demand/tasks.md). A5 domain/UI
integration is now in progress under the explicit local cutover request; A4 was archived on 2026-10-28 after its bounded acceptance was verified.

[Architecture](../../docs/target/ai-assistant-orchestration.md),
[canonical schemas](../../docs/target/ai-assistant-protocol.schema.json),
[request/response examples](../../docs/target/ai-assistant-protocol.examples.json).

| Order | Change | Responsibility | Hard prerequisites / integration gates |
| --- | --- | --- | --- |
| A1 (archived, offline scope) | [define-ai-assistant-skill-contracts](archive/2026-10-28-define-ai-assistant-skill-contracts/proposal.md) | Versioned intent/skill registry, field rules, provider-neutral contracts and legacy parity inventory | Existing C1/C2 and reviewed execution/compiler baseline |
| A2 (archived, offline scope) | [route-ai-assistant-models-and-budgets](archive/2026-10-28-route-ai-assistant-models-and-budgets/proposal.md) | PINNED/AUTO routing, provider output normalization, sole call/token/cost reservation ledger | A1 |
| A3 (8/9, offline runtime) | [plan-ai-assistant-intents-with-durable-steps](plan-ai-assistant-intents-with-durable-steps/proposal.md) | Model-selected intentions, dependent durable steps, facts, receipts, pending questions, focus and cross-plan resource continuity | A1, A2 |
| A4 (archived, offline scope) | [load-ai-assistant-skill-context-on-demand](archive/2026-10-28-load-ai-assistant-skill-context-on-demand/proposal.md) | Bounded skill instructions, actual prior dialogue/questions, scoped data, mandatory conversational context and constrained history paging | A1–A3 |
| V / R (final A5 package) | Existing [verify-ai-dashboard-edit-outcomes](verify-ai-dashboard-edit-outcomes/proposal.md) and [repair-ai-dashboard-planning-failures](repair-ai-dashboard-planning-failures/proposal.md) | Keep verifier/recovery owners; integrate A2 ledger rather than implement it twice | A1–A4 seams; implement after core A5 first-pass checkpoint, before final A5 acceptance; live evidence in A6 |
| A5 | [migrate-ai-assistant-workflows-to-domain-skills](archive/2026-11-14-migrate-ai-assistant-workflows-to-domain-skills/proposal.md) | Reviewed domain skills, actual create/connect/dashboard chain, targeted edits, legacy parity and semantic-regex removal | A1–A4 runtime baseline; V/R integrated at the end, before A5 completion |
| A6 | [qualify-economical-ai-assistant-models](qualify-economical-ai-assistant-models/proposal.md) | Independent quality, full-task cost, different-provider qualification, browser/execution and rollout evidence | A5 integration; consumes and closes V/R/C3 live criteria with shared evidence |

<a id="remaining-ai-execution-order"></a>

## Remaining execution order — amendment 2026-10-28

Within the historical domain/qualification program there are **two remaining
stages: A5, then A6**. The [AI-first priority](#ai-first-execution-priority)
records completed library adoption and the current entry point.
A1/A2/A4 checked
milestones remain historical completed boundaries; A3 task1.9 remains open and
is verified within A5 integration. V/R are requirement owners integrated at the
end of A5, not extra sequential stages or prerequisites to improving core skills.
This amendment supersedes earlier wording that placed V/R before core A5 work.

A5 responsibility follow-up (2026-10-28): initial CREATE_DASHBOARD,
REFINE_DASHBOARD_REVIEW and same-id UPDATE_DASHBOARD_DRAFT now have separate
version-2 model contracts. A5 tasks2.4/2.5 now close the server routing and
general design/optional assessment engineering slices; campaign04 quality failed;
workflow parity, task2.3 real-model quality, V/R/A3 integration and A6 remain
unaccepted. Historical failed scores and diagnostic campaign ceilings are unchanged.

| Sequence within remaining work | Owner and scope | Exit evidence |
| --- | --- | --- |
| A5 core: diagnose, then simplify | A5 tasks2.1–2.2: actual failures, compact versioned skills/examples, grounded current context and capability-selected strict output | Repository-owned sanitized fixtures; typed failure stages; no new builder, semantic regex or hidden output/model downgrade |
| A5 core: complete ordinary workflows | A5 tasks1.1–1.5/1.7: parity, reviewed device/source/dashboard and exact edits, existing compilers/execution | Focused offline parity and preservation checks; no automatic correction or model judge in diagnostic profile |
| A5 first-pass checkpoint | A5 task2.3; reuse A6 corpus/metric design | Original two dialogue families plus held-out variants, declared quality and call/token ceilings, unchanged criteria; real-model quality remains unverified without authorized live evidence |
| A5 final: verification and resilience | V tasks1.*,3.1–3.2; R tasks1.*,2.*; A5 tasks1.6/1.8–1.10 and A3 task1.9 integration evidence | Independent intent/target assessment, code invariants, diagnostic repair, retained review/reload, receipt/confirmation/concurrency checks; no second ledger or renderer |
| A6 qualification and rollout | All A6 tasks; shared outstanding V/R/C3/browser/execution evidence | Separately measured first-pass/recovered/final success and all calls/tokens/cost, frozen quality/access/preservation gates, measured portability and rollback |

During core development use an explicit isolated QA planning-only
**first-pass diagnostic profile**, not a changed production default:
automatic format/preparation/outcome corrections off; model judges off. One
candidate per logical stage is not one HTTP call for the entire conversation:
necessary planner/step/context calls remain counted. Keep schema, authorization,
confirmation and existing hard safety guards; invalid candidates fail rather
than execute. Independent code grading after the run costs no model tokens.
Do not add repair to make a diagnostic run pass.

At the end of A5 add recovery and semantic assessment under the same A2 budget.
Retain immutable initial outcomes and link later attempts to the original trial.
A corrected success is a recovered/final success, never a first-pass success.
Report complete-task denominators including failures and unreached steps. A6
predeclares separate first-pass/final thresholds and compares versioned profiles;
the original critical/frozen gates are not relaxed. Do not treat offline fixtures
or the existing failed live-12 score (1/5 turns, 0/2 dialogues) as new model-quality
acceptance. No further live campaign is authorized by this planning amendment.

### Copyable implementation prompt: first A5 core pass

```text
Реализуй первый блок оставшегося этапа A5 в VoltCanary по порядку в
openspec/changes/README.md. A1/A2/A4 заново не реализовывай.

Используй voltcanary-openspec и профильные skills. Примени
migrate-ai-assistant-workflows-to-domain-skills и прочитай proposal/design/tasks/spec.
В этом запуске выполни A5 tasks2.1–2.2 и подготовь диагностический профиль из 2.3:
1. Разбери ошибки двух исходных dashboard-сценариев по стадиям и добавь
   безопасные воспроизводимые фикстуры в репозиторий.
2. Сделай компактные версионируемые skills: цель, входы, контекст, разрешённые
   операции, ограничения, условия вопроса, схема ответа, примеры и критерии.
3. Передавай актуальные widget keys/роли/привязки/размеры/порядок, точный текущий
   текст, нужную историю, открытый вопрос и подтверждённые факты.
4. Подключи strict JSON Schema/tool output там, где выбранный профиль это
   поддерживает. Сохрани каноническую серверную проверку и явную совместимость
   JSON_TEXT без скрытого переключения модели или отката режима после ошибки.
5. В диагностическом профиле отключи автоматические исправления и модельного
   проверяющего. Обязательные planner/step/context-вызовы учитывай через A2.
   Проверки схемы, прав и подтверждения должны работать всегда.
6. Храни первый результат отдельно от любых будущих исправлений. Успех после
   retry не должен менять исходную статистику. Грейдинг ожидаемых эффектов
   выполняй независимо; не используй собственную маску генератора как эталон.

Переиспользуй существующие компиляторы, историю, traces, reviews, receipts,
подтверждения и preview. Не добавляй семантические regex/keyword fallback,
новый конструктор дашбордов, вложенные retry или второй бюджет.
Не трогай базы/volumes и чужие dirty/staged/untracked изменения.

Проверь узко две исходные семьи сценариев и нужные контрактные случаи офлайн.
Не меняй критерии тестов ради pass. Платные вызовы, смену провайдера/модели,
широкие проверки, включение defaults и A6 в этом запуске не выполняй.
V/R и recovery UI оставь для финального блока A5 после first-pass checkpoint;
существующие защитные проверки не удаляй. Не выдавай офлайн pass за качество AI.
Обнови docs/tasks только по фактическим результатам и запусти strict OpenSpec.
В конце сообщи, что реализовано, что проверено и что осталось в A5 перед A6.
```

The prompt intentionally scopes the next implementation to core mechanics;
remaining parity, final V/R integration and A6 are not silently marked done.
Future live authorization must specify the profile, corpus, trials and budget;
first-pass runs must keep correction/judge calls disabled.

Preserve current local v2 enablement, deployment default-off, legacy readers,
reviews/execution and all failed reports. Do not reset/clean the shared workspace,
copy credentials into files, restart historical campaigns or archive changes until
their required acceptance really passes. A3 is not complete merely because an
individual reload test passes. No new AGENTS workflow or agent framework is needed.

The six new changes have 58 tasks: A1/A2 completed 16, A3 completed 8 of 9 and A4
completed 8. A5 completed4 of15 engineering/acceptance tasks and has11 open;
A6 has10 open:22 remain in the new program,
including A3's integration task. V/R tasks are separate delegated ownership,
not additional program stages. Planning edits complete none of these tasks.

| Existing unfinished owner | Delegation and evidence |
| --- | --- |
| C3 tasks1.1–1.3 | A1 contracts, A3 receipt facts/selection, A4 actual capabilities; A5 integrates |
| C3 tasks2.1–2.2 | A4 parameter contracts, A5 domain skills, R typed failure; A2 owns the only attempt budget |
| C3 tasks3.1–3.3 | A5 offline parity + A6 original/varied model/browser acceptance and full checks |
| V tasks1.*,3.1–3.2 | V owns deterministic postconditions/no-op/summary; used by A5, not reimplemented there |
| V tasks2.*,3.3–3.4 | V frontend/visual integration; A6 can provide shared live evidence and final checks |
| R tasks1.1–1.4,2.1–2.4 | R owns recovery taxonomy/UX/integration; task1.2 consumes A2's sole budget ledger |
| R tasks3.1–3.6 | A5 regression/rollback plus A6 shared frozen quality/browser/default gate evidence; no duplicate paid campaign |
| Preview tasks11/12 | Existing V/R traceability remains; no reopened completed preview implementation |

One capped qualification campaign may supply evidence to several owners. Keep
unreached/failed cases and archived scores unchanged. If credentials, pricing or
budgets prevent required trials, the relevant claim remains incomplete. No silent
escalation, auto-resume of paused trials, or default enable from proposal status.

---

<a id="ai-dashboard-reliability-program"></a>

## Priority corrective work — 2026-10-25

The reported bus22 dialogue exposed lost chat history, missing created-device
selection and insufficient per-attempt diagnostics. The table preserves the
previous corrective ownership; the new orchestration program above owns order.

| Order | Change | Responsibility | Hard prerequisites |
| --- | --- | --- | --- |
| C1 (completed) | [persist-ai-assistant-conversations](archive/2026-10-25-persist-ai-assistant-conversations/proposal.md) | Durable complete chats, recovery, ordered messages, idempotency and shared UI history; [acceptance](../../docs/current/flows/ai-creation-verification.md#complete-conversation-history-2026-10-25) | Existing reviewed execution/task state |
| C2 (completed) | [trace-ai-assistant-turns](archive/2026-10-25-trace-ai-assistant-turns/proposal.md) | Safe persistent observable steps, rejected candidates/checks and diagnostic inspection/export; [acceptance](../../docs/current/flows/ai-creation-verification.md#observable-assistant-trace-acceptance-2026-10-25) | C1 |
| C3 | [ground-ai-device-dashboard-continuations](ground-ai-device-dashboard-continuations/proposal.md) | Confirmed created-device referents, actual capability reads, useful widgets and device-contract recovery | C1, C2; existing device setup/capability/compiler baseline |

C1/C2 are implemented, verified and archived. C3 remains unfinished as acceptance
traceability; its old standalone path was stopped, while its requirements remain
active through A5/A6 as delegated above.
Keep archived stage evidence unchanged. Stage5 retains outcome verification;
stage6 retains recovery integration/UX. A2 now owns the sole shared budget ledger,
and A6 owns the shared new-program qualification campaign, reusing C2 storage.
This planning request does not authorize implementing the queue by itself.

# AI dashboard reliability program - 2026-10-23

Status: stages1-4 implemented and archived; stages5-6 remain unfinished integration
owners under the new orchestration program. Stage4 remains opt-in; model-quality
release gate is FAILED. This preserves the reported multi-turn bus/tram requirements. Existing reviewed
creation, shared preview, history and widget settings remain the baseline.
[Target architecture and engineering sources](../../docs/target/ai-dashboard-assistant.md).

Historical program coverage before the 2026-10-28 task amendments:73
implementation/verification tasks (46 completed,27 open),
19 added requirements and42 WHEN/THEN scenarios across six changes. Stage1 records
known failed model outcomes; its completion is not model-quality acceptance.

| Order | Change | Responsibility | Hard prerequisites |
| --- | --- | --- | --- |
| 1 (completed) | [establish-ai-dashboard-conversation-evals](archive/2026-10-23-establish-ai-dashboard-conversation-evals/proposal.md) | Real-dialogue harness and recorded failed-quality baseline; see [evidence](../../docs/current/flows/ai-creation-verification.md#multi-turn-conversation-evaluation) | Existing authenticated reviewed-task/preview baseline |
| 2 (completed) | [persist-ai-dashboard-task-state](archive/2026-10-24-persist-ai-dashboard-task-state/proposal.md) | Durable names/facts/pending work, revisioned turns, retry deduplication and branch recovery | 1 |
| 3 (completed) | [resolve-ai-dashboard-widget-capabilities](archive/2026-10-24-resolve-ai-dashboard-widget-capabilities/proposal.md) | Actual source/field/metric choices joined with existing widget descriptors | 1, 2; implemented shared catalogue |
| 4 (completed) | [compile-ai-dashboard-semantic-edits](archive/2026-10-24-compile-ai-dashboard-semantic-edits/proposal.md) | Typed operations, stable reuse, targeted edits and ordinary preparation | 1-3; default enable waits for 5 and 6 |
| 5 | [verify-ai-dashboard-edit-outcomes](verify-ai-dashboard-edit-outcomes/proposal.md) | Goal/postcondition checks, collateral-change rejection, truthful summaries and visual acceptance | 1-4 |
| 6 | [repair-ai-dashboard-planning-failures](repair-ai-dashboard-planning-failures/proposal.md) | One repair budget, typed failures, recovery UX, safe traces and final rollout | 1-5 |

Stage4 corrective follow-up (completed and archived;5 additional tasks): [fix-ai-dashboard-operation-contract](archive/2026-10-24-fix-ai-dashboard-operation-contract/proposal.md)
repairs unchanged reviews, local titles, replacement scope and history reuse before
stage5. It preserves the archived stage4 measurement and keeps default enable off.

Stage4 scenario follow-up (2026-10-26, completed and archived;7 tasks):
[harden-ai-dashboard-stage-four-scenarios](archive/2026-10-26-harden-ai-dashboard-stage-four-scenarios/proposal.md).
Durable-history replay recorded9/12 dialogues,24/28 turns; a separate hint cohort
recorded0/4,5/9. Final source-question check1/1,2/2 and exact compound private
creation43/43 pass. Shared preview is readable at1100/420px; editor clipping and
remaining outcome/preservation failures are explicit stage5 inputs. Historical
scores and default-enable gate are unchanged. C3 acceptance remains a hard
requirement before v2 workflow acceptance; it is not a cyclic prerequisite to
implementing the new architecture/verifier seams.

For implementation/continuation requests in this scope, follow the new
orchestration order above and its integration gates. Stage1 is a
measured baseline and may contain known model failures; final quality acceptance
belongs to stage6. Planning approval is not implementation or model-quality evidence.
Do not implement this queue merely because the user asks to review its order.

The unfinished sections11/12 of
[redesign-ai-assistant-dashboard-preview](redesign-ai-assistant-dashboard-preview/tasks.md)
are delegated to these change owners with per-task links. Retain their unchecked
acceptance until successor evidence closes it; do not implement the same work in
both places or require that old change to finish/archive first (a dependency cycle).
Existing completed tasks and published acceptance evidence are not reopened.
Dashboard deletion and completed device-creation work remain outside this scope.

Release requires five trials of each of eight critical conversations, zero hard
preservation/access violations, the published corpus quality gate, real browser
acceptance and exact reviewed-versus-created draft comparison. Use normal signed-in
API/browser workflows and isolated test resources; no bypass or fabricated readings.
A required provider/stack failure blocks that gate rather than becoming a pass.

---

<a id="ai-creation-program"></a>

Active follow-up: [conversational assistant and faithful dashboard preview](redesign-ai-assistant-dashboard-preview/proposal.md)
adds independent window modes, a shared dashboard renderer and bounded panel-layout
refinement. Implementation verification is tracked in its tasks and current AI creation flow.

Active follow-up: [dashboard deletion](add-dashboard-deletion/proposal.md) adds
owner-only deletion and confirmation in catalogue/viewer/editor management.
Implementation is present; Docker/browser verification is deferred by the user.

Completed follow-up: [AI plan clarification](archive/2026-10-21-add-ai-plan-clarification/proposal.md)
adds replies and plan refinement on the page and drawer with durable scoped
continuation. Docker and small-model/browser evidence is recorded in
[clarification acceptance](../../docs/current/flows/ai-creation-verification.md#clarification-replies--2026-10-22).

Completed follow-up: [real-device AI handoff](archive/2026-10-21-fix-ai-real-device-handoff/proposal.md)
fixes observation/device quantity confusion, empty YAML fallback, saved-plan
navigation and real GPS source visibility. See the
[authenticated HSL acceptance](../../docs/current/flows/ai-creation-verification.md#real-hsl-device-handoff--2026-10-22).

# AI: безопасное создание устройств и дашбордов — 2026-10-20

Completed follow-up: [reviewed real-device setup](archive/2026-10-25-complete-ai-real-device-setup/proposal.md)
adds separate device intent memory, fixed owner-authorized HSL provisioning,
truthful waiting/fresh statuses and replay-safe setup without changing dashboard
composition. Local rollout uses AI_DEVICE_SETUP_ENABLED; release default is false.

Статус: `harden-user-identity-boundary` проверен и архивирован 2026-10-20. `isolate-ai-creation-execution` проверен и архивирован. `create-devices-with-ai-workflows` проверен и архивирован. `create-dashboards-with-ai-workflows` проверен и архивирован 2026-10-21. Программа завершена.
Существующая авторизация owning services остается единственной доменной
политикой. Новая система ролей/PDP и обязательный canCreate endpoint не нужны.
AI использует текущий пользовательский JWT и ограниченный typed intent;
сервер собирает команды и проверяет контекст до передачи модели.

| Порядок | Change | Scope | Зависимости |
| --- | --- | --- | --- |
| 1 | [harden-user-identity-boundary](archive/2026-10-20-harden-user-identity-boundary/proposal.md) | JWT вместо доверия X-User headers, миграция fixtures/scripts с сохранением самостоятельного тестирования | Нет |
| 2 | [isolate-ai-creation-execution](archive/2026-10-20-isolate-ai-creation-execution/proposal.md) | Actor/account/task isolation, bounded context, durable reviewed execution и recovery | 1 до выпуска |
| 3 | [create-devices-with-ai-workflows](archive/2026-10-20-create-devices-with-ai-workflows/proposal.md) | Typed single-device creation, уточнения, owning API idempotency, обычное source setup | 1, 2 |
| 4 | [create-dashboards-with-ai-workflows](archive/2026-10-21-create-dashboards-with-ai-workflows/proposal.md) | Существующие templates/manifests, authorized bindings, private draft и editor | 1, 2; 3 только для handoff нового устройства |

Явный запрос на эту AI-программу использует данный порядок, а не историческую
UI/dashboard очередь. Выбор и продолжение закреплены в
[OpenSpec skill](../../.codex/skills/voltcanary-openspec/SKILL.md#ai-creation-and-identity-hardening-sequence);
данный индекс владеет очередью, proposals — обязательными зависимостями.
Security fix может выпускаться отдельно, но header-only
positive tests и smoke scripts должны быть мигрированы в том же change.
Codex сохраняет возможность по запросу пользователя создавать и очищать
test resources через login/JWT, gateway, authenticated direct ports и browser;
runtime bypass или подмена идентичности не входят в способ тестирования.

Не входят: workspace publication/grants, удаление ресурсов через новые AI
workflows, произвольные API/SQL/code, автоматическая настройка hardware и
расширение ML/RAG. Legacy инструменты не получают новых полномочий.
Критерии: два accounts, forged headers/refs/context, restart/concurrency,
lost responses, реальные browser/stack fixtures и versioned Russian
small-model evaluation. Planning validation не доказывает runtime безопасность
или пригодность конкретной модели. Текущие API/security docs и main specs обновляются по мере завершения проверенных changes.
Покрытие новой программы: 32 задачи (32 завершены), 19 требований, 24 сценария.

---

<a id="device-variables-program"></a>

# Переменные устройств: программа реализации — 2026-10-16

Статус: первая версия реализована в шести changes за opt-in flags.
Проверки и доказательства отмечены в tasks.md каждого change и в
[приёмке](../../docs/current/flows/device-variable-verification.md).
Шесть changes проверены повторно и архивированы 2026-10-20; это не включение функций в production.
Текущие контракты: [device variables](../../docs/current/architecture/device-variables.md).
Общая [целевая архитектура](../../docs/target/device-variables.md) описывает
владение, данные, контракты, исполнение, ошибки, rollout и границы первой версии.
Эта программа независима от автомобильных changes и исторической UI/UX очереди.
Явный запрос на переменные выбирает эту последовательность, а не dashboard-only
изменения из старой программы. Индекс владеет зависимостями, не runtime readiness.

| Порядок | Change | Ответственность | Зависимости |
| --- | --- | --- | --- |
| 1 | [define-device-type-variables](archive/2026-10-20-define-device-type-variables/proposal.md) | Definition/revision, type defaults, source bindings, lifecycle в device | Нет внутри программы |
| 2 | [propagate-variable-processing-contracts](archive/2026-10-20-propagate-variable-processing-contracts/proposal.md) | Secret-free bundle events, input contracts, pinned acceptance context, recovery | 1 |
| 3 | [materialize-device-variable-telemetry](archive/2026-10-20-materialize-device-variable-telemetry/proposal.md) | Evaluator/preview, observed+derived storage, lineage, accepted event | 1, 2 |
| 4 | [query-device-variable-series](archive/2026-10-20-query-device-variable-series/proposal.md) | Catalogue/history/latest/export, SQL graph buckets, typed dashboard reads | 3 |
| 5 | [alert-on-device-variables](archive/2026-10-20-alert-on-device-variables/proposal.md) | Source-bound threshold rules, analytics evaluation, alert evidence/lifecycle | 3, 4 |
| 6 | [configure-device-variable-console](archive/2026-10-20-configure-device-variable-console/proposal.md) | Editor/preview/rollout/selectors и сквозная distributed приёмка | 1–5 |

Сценарий приёмки: переменная типа «Температура камеры», raw 235 → 22.7 °C,
два устройства/источника, история и дашборд, пороговая тревога, новая ревизия,
повтор старого события после restart, maintenance/backfill/denied access.
Первые пять этапов можно проверять через API; интерфейс и конечная приёмка
завершают программу. Нельзя включать источники/правила до готовности consumer
контрактов. Завершение документации не закрывает implementation tasks.

Покрытие: 29 требований, 58 сценариев WHEN/THEN в delta specs,
60 implementation/verification задач.
Произвольный код, stateful окна/межустройственные формулы, исторический
перерасчёт и автоматические ML-признаки не входят. Graph-only агрегации
вычисляются при чтении и не создают новые хранимые ряды.

---

Завершено 2026-10-12: [configure-active-bus-dashboard](archive/2026-10-12-configure-active-bus-dashboard/proposal.md)

Завершено 2026-10-12: [chart-configured-boolean-fields](archive/2026-10-12-chart-configured-boolean-fields/proposal.md)

# UI/UX и пользовательские дашборды: завершённая OpenSpec программа

Завершено: [compact-fleet-map-controls](archive/2026-10-11-compact-fleet-map-controls/proposal.md)
— сворачиваемая таблица транспорта и скрываемые настройки справа сверху карты.

## Реальный транспорт Хельсинки — 2026-10-11

Завершено 2026-10-12: [configure-telemetry-field-templates](archive/2026-10-12-configure-telemetry-field-templates/proposal.md)
— переиспользуемые шаблоны хранения полей, применение к источникам и типам,
числа/текст/состояния в телеметрии и независимый выбор полей карты. Проверены
реальная фильтрация HSL и восстановление конфигурации после перезапуска.

Завершено 2026-10-12: [connect-hsl-night-buses](archive/2026-10-12-connect-hsl-night-buses/proposal.md)
— пять живых ночных автобусов 570N/600 добавлены к десяти трамваям на одной карте;
проверены реальные GPS, история, данные рейса и автобусные иконки.

Завершено 2026-10-12: [store-hsl-journey-context](archive/2026-10-12-store-hsl-journey-context/proposal.md)
— дополнительные данные рейса сохраняются вместе с GPS и доступны в деталях
выбранного транспорта. Проверены контракты, хранение и готовность развёрнутого
коннектора; получение живого контекста ожидает возобновления передач трамваев.

[connect-hsl-live-vehicles](archive/2026-10-11-connect-hsl-live-vehicles/proposal.md): HSL HFP MQTT,
реальные устройства и одна общая карта выбранных трамваев.
[Эксплуатация и проверка](../../docs/current/operations/hsl-live-vehicles.md).

Завершённое дополнение: [show-fleet-gps-tracks](archive/2026-10-11-show-fleet-gps-tracks/proposal.md)
— видимые GPS-треки за 15 минут и бледные прямые соединения пропусков.

## Завершённый автомобильный мониторинг — 2026-10-21

[expand-vehicle-monitoring-console](archive/2026-10-21-expand-vehicle-monitoring-console/proposal.md):
общая карта, поездки, воспроизведение, экспорт, геозоны и автомобильная эмуляция.
Базовый GPS-сценарий ниже сохраняет совместимость. Все15 задач выполнены:
[tasks](archive/2026-10-21-expand-vehicle-monitoring-console/tasks.md),
[приёмка](../../docs/current/flows/vehicle-monitoring-verification.md).

## Завершённый базовый сценарий: автомобиль и GPS-карта — 2026-10-21

[add-vehicle-gps-simulation-map](archive/2026-10-21-add-vehicle-gps-simulation-map/proposal.md) —
новый базовый сценарий: VEHICLE, виртуальный GPS-датчик в simulator-service,
один CITY_LOOP, принятые GPS-точки и карта одного автомобиля в карточке/дашборде.
Реализация и все30 задач проверены в Docker и браузере. План и решения:
[design](archive/2026-10-21-add-vehicle-gps-simulation-map/design.md),
[tasks](archive/2026-10-21-add-vehicle-gps-simulation-map/tasks.md),
[приёмка](../../docs/current/flows/vehicle-gps-verification.md).
Геозоны, OBD, fleet-map, ML и проигрывание поездок исключены из первой версии.
Этот change независим от завершённой ниже исторической UI/UX очереди.

## Canonical energy selection — 2026-10-11

Completed change: [narrow-dashboard-energy-reading-selection](archive/2026-10-11-narrow-dashboard-energy-reading-selection/proposal.md).
Canonical sources and physical boundaries are selected in SQL; streams normalize
once and use indexed interval bounds with preserved quality diagnostics. Verification
is recorded in the [research follow-up](../../docs/current/flows/dashboard-optimization-research.md#canonical-energy-selection-follow-up--2026-10-11).

## Dashboard optimization implementation — 2026-10-11

Completed change: [optimize-dashboard-read-and-render-path](archive/2026-10-11-optimize-dashboard-read-and-render-path/proposal.md).
It applies the research follow-ups: compact evidence/details, isolated clocks,
typed owner reads, indexed historical latest, interval energy batches,
maintenance device batches, progressive loading/cancellation, bounded versioned
cache and private delivery. Implementation verification and deployment limits
are recorded in the [research report](../../docs/current/flows/dashboard-optimization-research.md#implementation-follow-up--2026-10-11).

## Завершённое исследование — 2026-10-11

[investigate-dashboard-optimization](archive/2026-10-11-investigate-dashboard-optimization/proposal.md)
выполнен по запросу пользователя. [Отчёт](../../docs/current/flows/dashboard-optimization-research.md)
содержит HTTP/payload/SQL measurements, изолированные call/render experiments,
стандартный checklist, ограничения измерений и десять приоритизированных
рекомендаций. Подтверждены energy-cycle N+1, DTO duplication, тяжёлый latest
SQL и idle React commits; общий fleet HTTP N+1 не подтверждён. Все 14 задач
research закрыты. На момент исследования продуктовые оптимизации не внедрялись; proposed follow-up
scopes приведены в отчёте. Production browser profiling и saturation остаются
явно непроверенными, а не считаются пройденными.

## Исторический checkpoint исходной программы

Checkpoint 2026-10-10: все 16 исходных changes завершены; 225 задач исходного
плана закрыты. Последние пять changes и дополнительный visualization change
(9 задач) проверены и архивированы 2026-10-10. Активных changes нет.
Энергия, workspace/resources, team publication, тарифы, подтверждённые операции
и восемь видов представления включены. Результаты и ограничения:
[приёмка](../../docs/current/flows/workspace-dashboard-business-verification.md).
Дальнейшие датированные абзацы сохраняют историю предыдущих checkpoints;
их прежние pending/active статусы не описывают текущую очередь.

Дата: 7 октября 2026; checkpoint 2026-10-09. **Программа из 16 changes: первые семь, private dashboard domain и widget query engine закрыты и архивированы (UTC archive date 2026-10-08). Accessibility/page delivery принят по указанию пользователя с исключением непроведённых native zoom/speech проверок.**
48 delta requirements, 87 GIVEN/WHEN/THEN scenarios, 225 задач исходного плана; 152 задачи закрыты: 78 в первых шести, 13 в accessibility/page delivery (две с явно документированным исключением приёмки), 15 в private dashboard domain 16 в widget query engine и 16 в visual editor и 14 в task templates. 2026-10-09 пользователь возобновил выполнение активной очереди по порядку, затем разрешил закрыть и архивировать accessibility с ограничениями инструментов. Visual editor реализован, проверен и архивирован 2026-10-09. Task templates реализован, проверен и архивирован 2026-10-09. По уточнению пользователя приоритет перед energy — набор именованных рабочих экранов и явное размещение виджетов. Native проверки не считаются пройденными; процедура отложенной проверки приведена в docs/current/flows/console-interface.md.
Числа описывают этот план, не выполненные проверки или завершённые feature.

Источники: [UI/UX audit](../../docs/target/ui-design-requirements.md),
[custom dashboard requirements](../../docs/target/custom-dashboards.md).
Этот индекс владеет dependencies/coverage; документы target владеют продуктовой
мотивацией. Порядок выбора закреплён в
[навыке voltcanary-openspec](../../.codex/skills/voltcanary-openspec/SKILL.md)
и его [execution sequence](../../.codex/skills/voltcanary-openspec/references/ui-dashboard-sequence.md).
Архивированные UI changes не возобновляются.

## Changes And Dependencies

Следующее уточнение пользователя — убрать текст из графиков и ещё уменьшить
верхнюю панель — выполнено:
[минимальные подписи панелей](archive/2026-10-09-minimal-dashboard-presentation/proposal.md).
Четыре дополнительные задачи закрыты отдельно от исходного плана. Вместо
вкладок используется селектор экранов; заголовки, легенды, пояснения, сравнения
и подробности включаются в настройках. Состояния stale/partial/estimate/denied
сохраняются. Desktop холст начинается на80px, mobile со скрытой навигацией
на144px. Проверены сохранение опций и reload; frontend212 тестов,
typecheck/build, OpenSpec39 и structure прошли. Исходные energy и последующие
changes продолжают оставаться активными.

Уточнение компактного рабочего места выполнено:
[холст, правая панель и скрываемая навигация](archive/2026-10-09-compact-dashboard-workspace/proposal.md).
Ещё четыре дополнительные задачи закрыты отдельно от исходной программы.
Верхняя панель компактна; настройки открываются справа; левую навигацию можно
скрыть и восстановить. Browser: desktop панели начинаются на177px,
mobile390px — на232px без горизонтального overflow. Frontend210 тестов,
финальные35 dashboard/dialog тестов, typecheck/build и strict/structure прошли.

Приоритетное исправление перемещения карточек выполнено и архивировано:
[перемещение на холсте](archive/2026-10-09-improve-dashboard-card-movement/proposal.md).
Четыре дополнительные задачи закрыты отдельно от исходных 225: ручка Drag,
подсветка направления, отмена, видимые кнопки, независимые раскладки и
сохранение/перезагрузка. Полный frontend: 70 файлов, 209 тестов; после финальных
уточнений 32 dashboard-теста, typecheck и build прошли. Pointer-проверки
автоматические; физический drag в DOM-only браузере не проводился.
Energy и следующие исходные changes остаются активными до завершения их
собственной приёмки.

Дополнительное уточнение пользователя от2026-10-09 выполнено и архивировано:
[набор рабочих экранов и явное размещение](archive/2026-10-09-improve-dashboard-screen-navigation-and-placement/proposal.md).
Его10 задач закрыты отдельно от225 задач исходной программы. Monitoring,
Analytics и Incidents имеют свои панели; legacy, публикация, клавиатурный
перенос и независимая mobile-раскладка проверены. Backend35, frontend200,
typecheck/build, strict OpenSpec36 и structure прошли. Приоритетное уточнение
завершено перед продолжением очереди с `add-dashboard-energy-aggregates`.

| № | Change | Результат | Этап | Hard dependencies |
| --- | --- | --- | --- | --- |
| 1 | [fix-console-evidence-state-transitions](archive/2026-10-08-fix-console-evidence-state-transitions/proposal.md) | Достоверные состояния ресурсов и свежесть данных | UI P0 | Baseline |
| 2 | [fix-ml-pipeline-lineage-readiness](archive/2026-10-08-fix-ml-pipeline-lineage-readiness/proposal.md) | Готовность ML по выбранной цепочке данных | UI P0 | `fix-console-evidence-state-transitions` |
| 3 | [improve-console-context-and-session-recovery](archive/2026-10-08-improve-console-context-and-session-recovery/proposal.md) | Контекст навигации, восстановление сессии и черновики | UI P1 | `fix-console-evidence-state-transitions` |
| 4 | [improve-fleet-browsing-and-device-activation](archive/2026-10-08-improve-fleet-browsing-and-device-activation/proposal.md) | Пагинация, экономный поиск и первое измерение | UI P1 | `fix-console-evidence-state-transitions`, `improve-console-context-and-session-recovery` |
| 5 | [improve-console-command-feedback](archive/2026-10-08-improve-console-command-feedback/proposal.md) | Результат команд, локальный pending и понятные ошибки | UI P1 | `fix-console-evidence-state-transitions` |
| 6 | [improve-telemetry-history-and-readable-evidence](archive/2026-10-08-improve-telemetry-history-and-readable-evidence/proposal.md) | Исторические метрики, значимые точки и доступные графики | UI P1 | `fix-console-evidence-state-transitions` |
| 7 | [improve-console-accessibility-and-page-delivery](archive/2026-10-08-improve-console-accessibility-and-page-delivery/proposal.md) | Доступность, мобильные рабочие экраны и загрузка по маршрутам | UI P1/P2 | `fix-console-evidence-state-transitions`, `improve-console-command-feedback`, `improve-console-context-and-session-recovery` |
| 8 | [add-private-dashboard-domain](archive/2026-10-08-add-private-dashboard-domain/proposal.md) | Серверные личные дашборды, версии и предпочтения | Dashboards 1 | Baseline |
| 9 | [add-dashboard-widget-query-engine](archive/2026-10-08-add-dashboard-widget-query-engine/proposal.md) | Типизированные запросы виджетов и полные агрегаты | Dashboards 1 | `add-private-dashboard-domain`, `fix-console-evidence-state-transitions`, `improve-telemetry-history-and-readable-evidence` |
| 10 | [add-dashboard-visual-editor](archive/2026-10-09-add-dashboard-visual-editor/proposal.md) | Визуальный редактор и персональный стартовый экран | Dashboards 1 | `add-private-dashboard-domain`, `add-dashboard-widget-query-engine`, `improve-console-context-and-session-recovery`, `improve-console-accessibility-and-page-delivery` |
| 11 | [add-dashboard-task-templates](archive/2026-10-09-add-dashboard-task-templates/proposal.md) | Бизнес-шаблоны и привязка к реальным данным | Dashboards 1 | `add-dashboard-visual-editor`, `add-dashboard-widget-query-engine` |
| 12 | [add-workspace-resource-membership](archive/2026-10-10-add-workspace-resource-membership/proposal.md) | Workspace, участники и отдельные права на ресурсы | Dashboards 2 prerequisite | `add-private-dashboard-domain` |
| 13 | [add-team-dashboard-publication](archive/2026-10-10-add-team-dashboard-publication/proposal.md) | Командные дашборды, публикация и совместный доступ | Dashboards 2 | `add-workspace-resource-membership`, `add-private-dashboard-domain`, `add-dashboard-widget-query-engine`, `add-dashboard-visual-editor` |
| 14 | [add-dashboard-energy-aggregates](archive/2026-10-10-add-dashboard-energy-aggregates/proposal.md) | Расход энергии, покрытие и защита от двойного счёта | Dashboards 1 extension | `add-dashboard-widget-query-engine` |
| 15 | [add-dashboard-tariff-cost-estimates](archive/2026-10-10-add-dashboard-tariff-cost-estimates/proposal.md) | Версионированные тарифы и оценка стоимости энергии | Dashboards 3 | `add-dashboard-energy-aggregates`, `add-dashboard-visual-editor` |
| 16 | [add-dashboard-operational-period-metrics](archive/2026-10-10-add-dashboard-operational-period-metrics/proposal.md) | Рабочие расписания, подтверждённые циклы и простой | Dashboards 3 | `add-dashboard-widget-query-engine`, `add-dashboard-energy-aggregates` |

Номера — ссылки в программе, не требование выполнять всё строго по очереди.
Изменения backend private domain можно готовить независимо от UI, но его
интеграцию принимают только после соответствующих queries/editor prerequisites.

## Fixed Execution Policy

С 8 октября 2026 default execution queue находится в
[reference проектного OpenSpec-навыка](../../.codex/skills/voltcanary-openspec/references/ui-dashboard-sequence.md).
Это единственный полный упорядоченный список; номера таблицы выше — ID
программы, а не позиции очереди.

Общий маршрут: P0 truth/ML → контекст и команды → fleet/telemetry/accessibility →
private domain/queries/editor/templates → проверенные energy aggregates →
workspace membership/team publication → tariff/operational metrics.
При запросе «следующий» навык продолжает начатый active change либо выбирает
первый незавершённый по подходящей очереди и его prerequisites. Dashboard-only
запрос включает необходимые UI prerequisites; private MVP не ждёт командных прав.
Energy template capability-gated до настоящих aggregates. Явный выбор пользователя
имеет приоритет; проверка hard dependencies сохраняется.

## Requirement Ownership Rules

- Primary owner ниже отвечает за contract и основную acceptance; supporting
  changes интегрируют его, а не создают конкурирующий source of truth.
- В shared main specs используются уникальные **ADDED Requirements**. Existing
  baseline не переписан как будто ещё не реализован; archive delta requirements
  следует последовательно после fulfilled dependencies.
- DB-39 split: private CRUD/revisions/preferences у private domain; query/types
  endpoints у query engine; templates у task templates; grants у team publication.
- DB-08/09/10 split: server versions/conflicts у domain, autosave/editor UX у
  visual editor. DB-33 private ownership у domain, shared membership у workspace,
  dashboard grants у team. DB-43 domain/service structure у domain, feature module
  boundaries у editor, schemas/query cache у engine.
- Никакой task не закрывается созданием этого proposal. Перед implementation:
  `npm.cmd run openspec:apply -- <change-id>`, read proposal/design/tasks/specs,
  relevant project skills. Archive только после кода, docs и acceptance evidence.
- Права, full-data aggregates, unknown/stale и mathematical provenance — release
  gates. Нагрузка/latency targets подтверждаются evidence, не schema validation.

## UI/UX R01–R28 Coverage

| Audit ID | Primary owner | Supporting integration |
| --- | --- | --- |
| R01 | [fix-console-evidence-state-transitions](archive/2026-10-08-fix-console-evidence-state-transitions/proposal.md) | — |
| R02 | [fix-ml-pipeline-lineage-readiness](archive/2026-10-08-fix-ml-pipeline-lineage-readiness/proposal.md) | — |
| R03 | [fix-console-evidence-state-transitions](archive/2026-10-08-fix-console-evidence-state-transitions/proposal.md) | — |
| R04 | [fix-console-evidence-state-transitions](archive/2026-10-08-fix-console-evidence-state-transitions/proposal.md) | — |
| R05 | [fix-console-evidence-state-transitions](archive/2026-10-08-fix-console-evidence-state-transitions/proposal.md) | — |
| R06 | [improve-fleet-browsing-and-device-activation](archive/2026-10-08-improve-fleet-browsing-and-device-activation/proposal.md) | — |
| R07 | [improve-fleet-browsing-and-device-activation](archive/2026-10-08-improve-fleet-browsing-and-device-activation/proposal.md) | — |
| R08 | [improve-fleet-browsing-and-device-activation](archive/2026-10-08-improve-fleet-browsing-and-device-activation/proposal.md) | — |
| R09 | [fix-console-evidence-state-transitions](archive/2026-10-08-fix-console-evidence-state-transitions/proposal.md) | — |
| R10 | [fix-console-evidence-state-transitions](archive/2026-10-08-fix-console-evidence-state-transitions/proposal.md) | — |
| R11 | [improve-console-accessibility-and-page-delivery](archive/2026-10-08-improve-console-accessibility-and-page-delivery/proposal.md) | — |
| R12 | [improve-console-context-and-session-recovery](archive/2026-10-08-improve-console-context-and-session-recovery/proposal.md) | — |
| R13 | [improve-console-context-and-session-recovery](archive/2026-10-08-improve-console-context-and-session-recovery/proposal.md) | — |
| R14 | [improve-console-command-feedback](archive/2026-10-08-improve-console-command-feedback/proposal.md) | — |
| R15 | [fix-console-evidence-state-transitions](archive/2026-10-08-fix-console-evidence-state-transitions/proposal.md) | — |
| R16 | [improve-console-command-feedback](archive/2026-10-08-improve-console-command-feedback/proposal.md) | — |
| R17 | [improve-console-context-and-session-recovery](archive/2026-10-08-improve-console-context-and-session-recovery/proposal.md) | — |
| R18 | [improve-fleet-browsing-and-device-activation](archive/2026-10-08-improve-fleet-browsing-and-device-activation/proposal.md) | — |
| R19 | [improve-telemetry-history-and-readable-evidence](archive/2026-10-08-improve-telemetry-history-and-readable-evidence/proposal.md) | — |
| R20 | [improve-telemetry-history-and-readable-evidence](archive/2026-10-08-improve-telemetry-history-and-readable-evidence/proposal.md) | — |
| R21 | [improve-console-accessibility-and-page-delivery](archive/2026-10-08-improve-console-accessibility-and-page-delivery/proposal.md) | — |
| R22 | [improve-console-accessibility-and-page-delivery](archive/2026-10-08-improve-console-accessibility-and-page-delivery/proposal.md) | — |
| R23 | [improve-telemetry-history-and-readable-evidence](archive/2026-10-08-improve-telemetry-history-and-readable-evidence/proposal.md) | — |
| R24 | [improve-console-accessibility-and-page-delivery](archive/2026-10-08-improve-console-accessibility-and-page-delivery/proposal.md) | — |
| R25 | [improve-console-accessibility-and-page-delivery](archive/2026-10-08-improve-console-accessibility-and-page-delivery/proposal.md) | — |
| R26 | [improve-console-accessibility-and-page-delivery](archive/2026-10-08-improve-console-accessibility-and-page-delivery/proposal.md) | — |
| R27 | [improve-console-command-feedback](archive/2026-10-08-improve-console-command-feedback/proposal.md) | — |
| R28 | [improve-console-context-and-session-recovery](archive/2026-10-08-improve-console-context-and-session-recovery/proposal.md) | — |

## Dashboard DB-01–DB-43 Coverage

| Product requirement | Primary owner | Supporting integration |
| --- | --- | --- |
| DB-01 | [add-dashboard-visual-editor](archive/2026-10-09-add-dashboard-visual-editor/proposal.md) | — |
| DB-02 | [add-dashboard-visual-editor](archive/2026-10-09-add-dashboard-visual-editor/proposal.md) | `add-team-dashboard-publication` |
| DB-03 | [add-dashboard-task-templates](archive/2026-10-09-add-dashboard-task-templates/proposal.md) | `add-dashboard-visual-editor` |
| DB-04 | [add-dashboard-task-templates](archive/2026-10-09-add-dashboard-task-templates/proposal.md) | — |
| DB-05 | [add-dashboard-task-templates](archive/2026-10-09-add-dashboard-task-templates/proposal.md) | `add-dashboard-visual-editor`, `add-team-dashboard-publication` |
| DB-06 | [add-dashboard-visual-editor](archive/2026-10-09-add-dashboard-visual-editor/proposal.md) | — |
| DB-07 | [add-dashboard-visual-editor](archive/2026-10-09-add-dashboard-visual-editor/proposal.md) | — |
| DB-08 | [add-dashboard-visual-editor](archive/2026-10-09-add-dashboard-visual-editor/proposal.md) | `add-private-dashboard-domain` |
| DB-09 | [add-private-dashboard-domain](archive/2026-10-08-add-private-dashboard-domain/proposal.md) | `add-dashboard-visual-editor` |
| DB-10 | [add-private-dashboard-domain](archive/2026-10-08-add-private-dashboard-domain/proposal.md) | `add-dashboard-visual-editor`, `add-team-dashboard-publication` |
| DB-11 | [add-dashboard-visual-editor](archive/2026-10-09-add-dashboard-visual-editor/proposal.md) | `add-team-dashboard-publication` |
| DB-12 | [add-private-dashboard-domain](archive/2026-10-08-add-private-dashboard-domain/proposal.md) | `add-dashboard-visual-editor` |
| DB-13 | [add-dashboard-visual-editor](archive/2026-10-09-add-dashboard-visual-editor/proposal.md) | — |
| DB-14 | [add-dashboard-visual-editor](archive/2026-10-09-add-dashboard-visual-editor/proposal.md) | — |
| DB-15 | [add-dashboard-visual-editor](archive/2026-10-09-add-dashboard-visual-editor/proposal.md) | — |
| DB-16 | [add-dashboard-widget-query-engine](archive/2026-10-08-add-dashboard-widget-query-engine/proposal.md) | `add-dashboard-task-templates` |
| DB-17 | [add-dashboard-widget-query-engine](archive/2026-10-08-add-dashboard-widget-query-engine/proposal.md) | `add-dashboard-task-templates`, `add-dashboard-tariff-cost-estimates`, `add-dashboard-operational-period-metrics` |
| DB-18 | [add-dashboard-widget-query-engine](archive/2026-10-08-add-dashboard-widget-query-engine/proposal.md) | `add-dashboard-task-templates` |
| DB-19 | [add-dashboard-widget-query-engine](archive/2026-10-08-add-dashboard-widget-query-engine/proposal.md) | — |
| DB-20 | [add-dashboard-widget-query-engine](archive/2026-10-08-add-dashboard-widget-query-engine/proposal.md) | `add-dashboard-operational-period-metrics` |
| DB-21 | [add-dashboard-widget-query-engine](archive/2026-10-08-add-dashboard-widget-query-engine/proposal.md) | `add-dashboard-energy-aggregates`, `add-dashboard-tariff-cost-estimates`, `add-dashboard-operational-period-metrics` |
| DB-22 | [add-private-dashboard-domain](archive/2026-10-08-add-private-dashboard-domain/proposal.md) | `add-dashboard-visual-editor`, `add-dashboard-task-templates`, `add-team-dashboard-publication` |
| DB-23 | [add-dashboard-widget-query-engine](archive/2026-10-08-add-dashboard-widget-query-engine/proposal.md) | `add-dashboard-energy-aggregates` |
| DB-24 | [add-dashboard-widget-query-engine](archive/2026-10-08-add-dashboard-widget-query-engine/proposal.md) | — |
| DB-25 | [add-dashboard-energy-aggregates](archive/2026-10-10-add-dashboard-energy-aggregates/proposal.md) | — |
| DB-26 | [add-dashboard-widget-query-engine](archive/2026-10-08-add-dashboard-widget-query-engine/proposal.md) | `add-dashboard-energy-aggregates`, `add-dashboard-tariff-cost-estimates`, `add-dashboard-operational-period-metrics` |
| DB-27 | [add-dashboard-widget-query-engine](archive/2026-10-08-add-dashboard-widget-query-engine/proposal.md) | `add-dashboard-energy-aggregates`, `add-dashboard-operational-period-metrics` |
| DB-28 | [add-dashboard-widget-query-engine](archive/2026-10-08-add-dashboard-widget-query-engine/proposal.md) | `add-dashboard-visual-editor` |
| DB-29 | [add-dashboard-widget-query-engine](archive/2026-10-08-add-dashboard-widget-query-engine/proposal.md) | `add-dashboard-visual-editor` |
| DB-30 | [add-dashboard-visual-editor](archive/2026-10-09-add-dashboard-visual-editor/proposal.md) | `add-dashboard-widget-query-engine` |
| DB-31 | [add-dashboard-visual-editor](archive/2026-10-09-add-dashboard-visual-editor/proposal.md) | `add-dashboard-widget-query-engine`, `add-team-dashboard-publication` |
| DB-32 | [add-dashboard-widget-query-engine](archive/2026-10-08-add-dashboard-widget-query-engine/proposal.md) | `add-dashboard-visual-editor` |
| DB-33 | [add-private-dashboard-domain](archive/2026-10-08-add-private-dashboard-domain/proposal.md) | `add-workspace-resource-membership` |
| DB-34 | [add-team-dashboard-publication](archive/2026-10-10-add-team-dashboard-publication/proposal.md) | `add-workspace-resource-membership`, `add-dashboard-tariff-cost-estimates` |
| DB-35 | [add-team-dashboard-publication](archive/2026-10-10-add-team-dashboard-publication/proposal.md) | `add-workspace-resource-membership` |
| DB-36 | [add-team-dashboard-publication](archive/2026-10-10-add-team-dashboard-publication/proposal.md) | `add-workspace-resource-membership` |
| DB-37 | [add-team-dashboard-publication](archive/2026-10-10-add-team-dashboard-publication/proposal.md) | `add-workspace-resource-membership` |
| DB-38 | [add-private-dashboard-domain](archive/2026-10-08-add-private-dashboard-domain/proposal.md) | — |
| DB-39 | [add-private-dashboard-domain](archive/2026-10-08-add-private-dashboard-domain/proposal.md) | `add-dashboard-widget-query-engine` |
| DB-40 | [add-dashboard-widget-query-engine](archive/2026-10-08-add-dashboard-widget-query-engine/proposal.md) | `add-private-dashboard-domain` |
| DB-41 | [add-dashboard-widget-query-engine](archive/2026-10-08-add-dashboard-widget-query-engine/proposal.md) | — |
| DB-42 | [add-dashboard-widget-query-engine](archive/2026-10-08-add-dashboard-widget-query-engine/proposal.md) | — |
| DB-43 | [add-dashboard-visual-editor](archive/2026-10-09-add-dashboard-visual-editor/proposal.md) | `add-private-dashboard-domain`, `add-dashboard-widget-query-engine` |

## Widget W01–W15 Coverage

| Widget | Query/domain owner | Release dependency |
| --- | --- | --- |
| W01 | [add-dashboard-widget-query-engine](archive/2026-10-08-add-dashboard-widget-query-engine/proposal.md) | Template/editor используют capability только после implementation query/mathematical contract. |
| W02 | [add-dashboard-widget-query-engine](archive/2026-10-08-add-dashboard-widget-query-engine/proposal.md) | Template/editor используют capability только после implementation query/mathematical contract. |
| W03 | [add-dashboard-widget-query-engine](archive/2026-10-08-add-dashboard-widget-query-engine/proposal.md) | Template/editor используют capability только после implementation query/mathematical contract. |
| W04 | [add-dashboard-widget-query-engine](archive/2026-10-08-add-dashboard-widget-query-engine/proposal.md) | Template/editor используют capability только после implementation query/mathematical contract. |
| W05 | [add-dashboard-energy-aggregates](archive/2026-10-10-add-dashboard-energy-aggregates/proposal.md) | Template/editor используют capability только после implementation query/mathematical contract. |
| W06 | [add-dashboard-energy-aggregates](archive/2026-10-10-add-dashboard-energy-aggregates/proposal.md) | Template/editor используют capability только после implementation query/mathematical contract. |
| W07 | [add-dashboard-widget-query-engine](archive/2026-10-08-add-dashboard-widget-query-engine/proposal.md) | Template/editor используют capability только после implementation query/mathematical contract. |
| W08 | [add-dashboard-widget-query-engine](archive/2026-10-08-add-dashboard-widget-query-engine/proposal.md) | Template/editor используют capability только после implementation query/mathematical contract. |
| W09 | [add-dashboard-widget-query-engine](archive/2026-10-08-add-dashboard-widget-query-engine/proposal.md) | Template/editor используют capability только после implementation query/mathematical contract. |
| W10 | [add-dashboard-widget-query-engine](archive/2026-10-08-add-dashboard-widget-query-engine/proposal.md) | Template/editor используют capability только после implementation query/mathematical contract. |
| W11 | [add-dashboard-widget-query-engine](archive/2026-10-08-add-dashboard-widget-query-engine/proposal.md) | Single-account matrix в query engine; workspace scope после team publication. |
| W12 | [add-dashboard-widget-query-engine](archive/2026-10-08-add-dashboard-widget-query-engine/proposal.md) | Template/editor используют capability только после implementation query/mathematical contract. |
| W13 | [add-dashboard-widget-query-engine](archive/2026-10-08-add-dashboard-widget-query-engine/proposal.md) | Template/editor используют capability только после implementation query/mathematical contract. |
| W14 | [add-dashboard-tariff-cost-estimates](archive/2026-10-10-add-dashboard-tariff-cost-estimates/proposal.md) | Stage 3; не притворяется готовым widget в первом релизе. |
| W15 | [add-dashboard-operational-period-metrics](archive/2026-10-10-add-dashboard-operational-period-metrics/proposal.md) | Stage 3; не притворяется готовым widget в первом релизе. |

## Validation And Scope

Для этого planning request выполняются OpenSpec strict validation, dependency
DAG/coverage/artifact/link checks и structure check. Они подтверждают связность
предложений, а не execution UX/runtime/capacity. Future implementation выполняет
focused frontend/Maven/integration/browser checks из каждого tasks.md; ML
production smoke нужен только когда соответствующий runtime/lifecycle/feature
contract действительно меняется. Evidence сохраняется в ignored artifacts.

В созданных changes отсутствуют completed checkboxes. Main specs и application
code для этой подготовки не менялись. AGENTS.md/skills не меняются: workflow
остаётся прежним.

## Dashboard concept alignment — 2026-10-09

The current product baseline is [named working screens](../specs/dashboard-working-screens/spec.md),
[card movement](../specs/dashboard-card-movement/spec.md),
[compact workspace](../specs/compact-dashboard-workspace/spec.md) and
[minimal presentation](../specs/minimal-dashboard-presentation/spec.md).
Each screen has its own widget set and responsive layout; no Overview/Analytics
screens are mandatory. Configuration is in the right drawer, left navigation
is optional, and normal evidence prose does not occupy the canvas.
Energy, tariff, operational and team extensions inherit this baseline; optional
comparisons and information disclosures do not weaken coverage or authorization.
Local synthetic demo content illustrates these layouts and is not a mandatory
seed, fabricated production evidence or acceptance of the five pending changes.
This audit updates current specs and active plans, preserves archived history and
leaves implementation task checkboxes unchanged.

The grid-editing refinement replaces hand-written card-edge dragging with
react-grid-layout, explicit resize handles and a visible Edit grid. Lucide SVG
controls and named settings sections replace symbolic primary editing controls;
keyboard movement remains in panel options. Physical browser gestures are not
independently verified with the DOM-only tooling; installed-library mouse-event
integration tests and live UI inspection are recorded in the change design.

Grid editing completed and archived as
[2026-10-09-improve-dashboard-grid-editing](archive/2026-10-09-improve-dashboard-grid-editing/proposal.md)
with four verified tasks. The original five pending changes remain active.

The [visual widget palette](archive/2026-10-09-add-dashboard-widget-palette/proposal.md)
was implemented and archived with four verified tasks. Add widget now opens
a nonmodal catalog with search and drag-to-grid previews, plus keyboard/mobile
Add buttons. Native browser dragging, configuration opening and Undo were
exercised; the original five pending changes remain active.

Panel arrangement and management actions now live in the right settings drawer
under Layout. The card ellipsis/floating form is removed; pointer grid gestures
and keyboard alternatives remain. This refinement changes presentation only and
does not complete the original five pending changes.

The panel-settings refinement was completed and archived as
[2026-10-09-move-dashboard-panel-actions-to-settings](archive/2026-10-09-move-dashboard-panel-actions-to-settings/proposal.md)
with three verified tasks; the original five pending changes remain active.

The [panel-information/navigation refinement](archive/2026-10-09-polish-dashboard-details-and-navigation/proposal.md)
was completed and archived with four verified tasks. Tile Add buttons were
removed, evidence disclosures reformatted and desktop/mobile navigation
consolidated. The original five pending changes remain active.

## Dashboard navigation alignment - 2026-10-10

[Dashboard navigation](../specs/dashboard-navigation/spec.md) and
[sidebar/catalog management](../specs/dashboard-sidebar-management/spec.md)
own the current agreed entry points. Dashboards opens /dashboards; its children
open concrete dashboards. The sidebar contains links only, while creation,
search, item management and personal menu visibility belong in the catalog.
Data/time/refresh use structured right settings; the canvas remains compact.
There is no separate My dashboards destination. The personal startup/default
route /dashboard remains supported independently of the catalog menu entry.
[Grid restoration and sizing](../specs/dashboard-grid-restoration/spec.md)
requires reversible neighbour previews, numeric per-screen grids, flexible panel
sizes and charts filling their available area. The four active dashboard
extensions inherit these contracts. Their implementation tasks remain unchecked;
this documentation audit does not deliver their pending domain capabilities.

## Varied diagram presentation - 2026-10-10

[add-dashboard-visualization-types](archive/2026-10-10-add-dashboard-visualization-types/proposal.md)
is an active user-requested extension of the existing editor and palette.
It adds compatible line/area/bar/stacked/pie/donut presentation alongside numbers,
without a new navigation destination or duplicate business-query widget types.
Initial authorized count/series renderers can be delivered independently of the
five pending domain changes; their future widget evidence inherits compatible
presentation options. The implementation tasks are not yet complete.

## Requirements, nested specialists and RAG clarification

The [AI collaboration/retrieval contract](../../docs/target/ai-assistant-collaboration-and-retrieval.md)
and consultation grammar extend pending G7/A5/A6/G8 tasks with typed requirements,
bounded nested consultations, exact metrics, optional ACL-aware PostgreSQL/pgvector
retrieval and separately reserved embedding/reranker calls. This creates no new
independent implementation queue and does not reopen completed framework migration.
The AI-first order controls implementation. Live evaluation follows its owning change’s authorization and evidence gates. Documentation-only checks:
`npm run vcl:check` and `npm run ai-contracts:check` (PowerShell7).

Second implementer audit: the same [collaboration contract](../../docs/target/ai-assistant-collaboration-and-retrieval.md) now defines exact RequirementsAnswer/MetricEvidence, dependency-specific freshness/rebase, absolute deadline preservation, ID-only private hydration, requirement-to-effect coverage and AI01-AI24. Role/model/RAG/delegation improvements require predeclared independent qualification/ablation; additional agents alone do not qualify quality.

## Spring and Spring AI implementation bindings

The [implementation contract](../../docs/target/ai-assistant-spring-implementation.md)
and [proposed ADR-014](../../docs/adr/ADR-014-ai-spring-extension-boundaries.md)
map existing A5/A6/G7/G8 work to S0-S6, two non-recursive Advisors, a narrow
observation aspect, explicit ledger/owner guards, Boot registry wiring and durable
worker/transaction boundaries. SPR01-SPR15 require actual framework evidence;
AI01-AI24/A01-A66 and frozen model quality gates remain. This is documentation,
not resumed runtime/dependency/deployment or live-campaign work.
