> **A3** · [Current queue and completion rules](../README.md#execution)
> Start at 1.9 with an in-flight review, completed receipt and reload. Compare graph revision and UI recovery against PostgreSQL. Reserve 99.1 for generic resources and 100.x for optional retrieval work.

# Implementation and verification

2026-11-11: task1.9 is checked against the
[library-backed slice](../archive/2026-11-13-adopt-langgraph4j-agent-orchestration/tasks.md) under
[AI-first priority](../README.md#ai-first-execution-priority). Existing checked
tasks remain historical baseline; no second handwritten graph traversal is
required or authorized by them. Full G0–G4 is not a prerequisite for1.9.

- [x] 1.1 Implement bounded planner requests/decisions without semantic regex; let known-step replies use its skill directly, with model-returned REPLAN_REQUIRED instead of a mandatory router call on every reply.
- [x] 1.2 Add additive migrations/ports for scoped versioned plans, steps, goal references, facts, receipt bindings, pending question IDs and focus/resource chronology; reuse conversation identity and retain resource links across completed plans.
- [x] 1.3 Validate unique step IDs, registered intents, dependency cycles, output/input types, forward dependencies and bounded plan size.
- [x] 1.4 Implement PLAN/CONTINUE/AMEND/ASK/UNSUPPORTED, explicit supersession and typed source-message provenance for retained requirements.
- [x] 1.5 Resolve fact_ref/step_output only from current authorized confirmed results; proposed/failed/unknown creation never creates a resource fact.
- [x] 1.6 Implement revisioned controls and per-review confirmation, partial success, deleted-resource failure and UNKNOWN receipt reconciliation.
- [x] 1.7 Preserve request deduplication, restart/cancel/late-response behavior, two-account isolation and read-only recovery without model calls.
- [x] 1.8 Add multilingual/paraphrase, multi-intent, two-device, optional-field, unknown-intent and no-preconfirmation-mutation regressions.
- [x] 1.9 Align conversation/plan APIs and frontend recovery during implementation; run PostgreSQL, frontend and strict repository checks.
- [x] 1.10 Plan devices named in a sentence as independent steps, let independent reviewed steps execute together, keep an undecided name open and retain earlier user messages. Qualify with DEVICE-02, PLAN-01 and ASK-03 on a real model.

## Evidence - 2026-10-26

Implemented A3 application/domain/persistence/receipt boundaries under
`orchestration.plan`, additive V008, owner-scoped read-only recovery routes and
shared-trace/A2 model integration. Existing conversation messages remain the
source of raw text; actual reviews/action receipts remain execution authority.
No semantic regex/keyword/question-text routing was added. Generation and mutation
HTTP writers are not enabled; A4 request assembly and A5 domain compilers remain
separate owners. Legacy UI/history/reviews/receipts continue to work.

Narrow command: `cd backend; mvn -pl services/ai-agent-service -am
-Dtest=IntentWorkflowScenarioTest,IntentPlanningSafetyScenarioTest
-Dsurefire.failIfNoSpecifiedTests=false test`. Two offline scenarios pass using
actual H2 migration/JDBC/review persistence and the existing receipt adapter;
provider/domain transport is simulated, not language-quality evidence. Scenario 1
covers dependent create/connect/dashboard work, exact question/reload/short reply,
no preconfirmation mutation, failed connection with the created device retained,
UNKNOWN reconciliation without another create, cross-plan identity, deleted
selection and account isolation. Scenario 2 uses actual A2 routing/ledger with
model fixtures for two devices, explicit amendment, review revocation, duplicate
requests/restart, same-budget REPLAN_REQUIRED, in-flight cancel/late output, graph
cycles/forward references/type mismatches, unknown intent and unconfirmed facts.

`npm run structure:check` passes with existing risk warnings. Strict OpenSpec
validation passes 86/86 after documentation alignment. No full Maven suite,
PostgreSQL/Docker run, frontend/browser checks or paid calls are authorized for
this limited-check pass. Task 1.9 intentionally remains unchecked: API docs are
aligned, but PostgreSQL and frontend recovery integration/acceptance still need
verification. Do not archive A3 or claim end-to-end v2 completion/default enable.
No AGENTS or skill change is needed for these internal boundaries.

### Evidence for 1.9, 2026-12-31, branch work/ai-plan-recovery

Reload was compared with the stored plan row for a running request, an interrupted
dispatch, a completed receipt whose result was not recorded, a finished plan and an
expired plan. `PlanRecoveryScenarioTest` runs these on H2 and `PlanRecoveryPostgresTest`
on PostgreSQL 16. Provider and domain replies are scripted. Two defects were found:

- Conversation detail ignored plan expiry, while the recovery reader reported it. A
  plan lives 12 hours and a conversation 30 days, so a later message to an unfinished
  plan returned 410 `PLAN_EXPIRED`. `PlanExpiry` is now the single projection.
- A step left EXECUTING by a stopped process had no receipt check in the console,
  although the server accepted RETRY for it.

Browser recovery ran on 2026-12-31 with a scripted model. The branch assistant, gateway
and identity ran from source on their own database, the branch console ran on Vite and
the domain services came from the shared stack:

- The device was created and the assistant stopped before recording it. After the lease
  ended, the receipt check completed the step and one device existed.
- The assistant stopped while the creation request was held before the owner. The check
  replayed it under the same key and one device existed.
- An expired plan rejected confirmation with 410 `PLAN_EXPIRED`. The next message in the
  same conversation started a new plan, which executed.
- The console showed an expired step as awaiting confirmation and requested its
  consultations, which failed. It now shows the step as not completed and skips the request.

A check pressed before the one-minute review sweep reports UNKNOWN. Repeating it completes
the step. If the process stops before the owner claims the review, RETRY keeps the step
UNKNOWN by design. Cancel the plan and prepare the action again.

One full console run passed 874 of 876 tests. Two page tests outside the assistant timed
out under load and passed when their files ran alone.

2027-01-01: task 1.9 is closed. On the final code of this branch, 832 assistant service tests
passed, including `PlanRecoveryPostgresTest`, and a full console run passed 882 of 882 tests.
Typecheck, build, strict OpenSpec, documentation and structure checks passed. Recovery was not
repeated on packaged images. That run belongs to `standardize-ai-chat-verification` 1.4. The
next open task is 99.1.

Corpus v6 without HSL-01 and HSL-02 ran once on GPT-6 Luna with embeddings disabled:
29 turns, 47 calls. DEVICE-01 was repeated because the test driver had not confirmed it,
and DASH-01 was repeated with it. Nine cases passed. READ-01, DEVICE-02, PLAN-01,
DASH-01, ASK-02 and ASK-03 failed. This is not campaign acceptance.

### Evidence for 1.10 and regression task 1.12, 2026-12-31, branch work/ai-plan-recovery

The six failed cases were corrected and repeated on GPT-6 Luna with embeddings disabled.
The branch assistant, dashboard service, identity and gateway ran from source; the other
domain services came from the shared stack. Three passes used 86 recorded model calls:

- Pass 1, 25 turns: READ-01, DASH-01 and PLAN-01 passed. DEVICE-02 failed because the first
  device's step asked for a new plan on seeing the second name. ASK-03 failed in turn 2,
  where a purpose was taken for a device type. The six control cases passed.
- Pass 2, 19 turns, after both instructions were clarified: DEVICE-02 passed. ASK-03 turn 2
  asked the right question, but the strict decoder rejected a type value without JSON quotes.
- Pass 3, 12 turns, after the decoder accepted a plain word: all ten ASK-03 turns passed.

In DEVICE-02 and PLAN-01 the two confirmations ran at overlapping times and each device was
created once. DASH-01 changed only the name in the owner's draft. A pasted three-row list
still produced one CREATE_DEVICE_GROUP review.

ASK-02 was partial in these passes: the response offered both matching devices and the chosen
one reached the review, but the console showed only the question text. Each case passed once on
its final code, so this does not measure reliability. HSL-01 and HSL-02 were not run.

2027-01-01: the console lists the offered choices under the question, and the server names
device choices from the owner's records. ASK-02 was repeated on GPT-6 Luna in three passes with
12 recorded model calls. The first corpus pass was partial: the stored choices held references
that end with the turn, so the two buses were shown as "(1)" and "(2)". Choices now store real
device IDs, and choosing a device also selects it for the message. On the corrected code, the
corpus pass met every check of both turns. In the console, both buttons showed different short
IDs, and choosing the second one produced a CREATE_DASHBOARD review for that bus. Nothing was
confirmed. `DeviceQuestionChoicesTest` and `AssistantQuestionChoices.test.tsx` cover the change.
ASK-02 passes, once per path, so this does not measure reliability.

Tasks 1.10 and 1.12 are closed: every case they name has passed on a real model. Runs used
services built from source. Packaged images belong to `standardize-ai-chat-verification` 1.4.

## 2. Conversational greetings

- [x] 2.1 Verify the typed greeting decision through contract checks, persisted conversation behavior and the authorized CHAT-01 repeat. On 2026-12-15, the two targeted Maven suites passed all five tests. Docker with GPT-6 Luna and embeddings disabled returned GREETING on the first call, completed the turn and preserved the owner inventory.

## 99. Configurable-platform contract alignment

- [ ] 99.1 Apply the added generic-resource requirement to pending implementation/integration; verify exact VCL/schema/source/receipt contracts and preserve original checked-task evidence and quality gates.

## 100. Catalogue growth

- [ ] 100.1 Prepare a versioned candidate corpus from registered intent manifests. Measure the catalogue and generated response schema separately.
- [ ] 100.2 Add opt-in candidate selection and narrower response schemas. Qualify recall for compound requests, authorized continuations and missing candidates with retrieval enabled and disabled.
