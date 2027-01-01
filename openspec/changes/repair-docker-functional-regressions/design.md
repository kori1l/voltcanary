## Context

First-pass evidence is retained under ignored `artifacts/regression-20261123`.
A source read-through snapshot was inserted at revision zero. Delayed CREATE
events could replace that snapshot, producing Invalid source token halfway
through an accepted import. Conversely, recovery of a just-rotated credential
could lose to an older nonzero cached revision and fail UI simulator startup.
Token renewal also cleared revocation time without restoring REVOKED status.

The populated inventory exhausted the telemetry connection pool. PostgreSQL
chose a time-only scan for device-wide `max(recorded_at)` (1,929 ms in the
captured plan). Empty SMTP environment configuration enabled Boot's default
localhost mail probe. Webhook adapters supplied no configuration validation.

## Decisions

December 8 real-model acceptance produced an OPEN_TELEMETRY_WINDOW command with
invented ACTIVE_POWER and a successful but empty route; persisted telemetry
actually contains activePowerW. The second request failed planner dependency
validation twice before any dashboard preview. Retain these failures. Read
metric discovery through the caller's telemetry owner API, supply exact names
in workflow context, reject unsupported names before an immutable review, and
repeat the owner check before returning a navigation result. Do not add aliases
or turn the navigation workflow into an unimplemented latest-value answer.
For graph feedback, retain strict dependency validation and expose only bounded
step IDs/allowed predecessors to the existing correction call. Do not repair
or silently remove model dependencies and do not add retries or change providers.
Also reject a proposed dashboard dataRef against current owner choices even when
the choice catalogue is absent/empty. The prior recorded f47bdb_power failure
must reach bounded format feedback with explicit workflow.context guidance,
before bulk domain revalidation/recovery can consume the trace event limit.

The latest-reading acceptance requires an actual answer, not navigation. Register
READ_LATEST_TELEMETRY through the same catalogue, workflow loader, model budget,
review and execution receipt. Its numeric metric is owner-discovered; execution
reads GET /telemetry/devices/{id}/latest?metric=<exact-name>. The telemetry owner
must seek the latest timestamp for that metric rather than choose the device's
newest batch containing another metric. No raw SQL or observation fabrication in
the assistant. Empty metric discovery returns NO_DATA; authorization, transport,
identity and malformed-evidence errors remain failures. A result records the
owner timestamp and asOf, numeric value/unit and signed age. Freshness uses the
console's existing ten-minute threshold, with explicit FUTURE for clock skew;
replayed receipts retain their original asOf and are never presented as a new read.
The existing execution summary is persisted in conversation history and rendered
in the ordinary assistant UI. No second model call is needed to phrase measured
values, no background mutation or notification is introduced.

The combined repeat exposed two confirmation representations: the immutable
action was read-only but its orchestration review was hardcoded to require
confirmation. Derive that flag from saved actions. The primary HTTP bridge must
also accept confirmed=false only when the actual authorized review requires no
mutation confirmation, while preserving the same graph, owner, version, digest
and receipt checks. Mutation reviews still reject false before dispatch.
The UI reproduction remains independent from a fixture sending confirmed=true.

Model repeats also substituted device UUIDs for receipt-backed fact IDs. Scope
the planner's provider schema to offered facts[].factId and omit fact_ref when
the list is empty. Keep canonical reference shapes, model-selected meaning and
strict graph validation. Context-dependent commands must explicitly request
NEED_CONTEXT with the declared workflow loader and requested deviceIds before
PREPARED, including a request made from the global assistant without UI selection.
The live dashboard repeat showed that an absent data-choice key still generated
an unscoped provider operation schema. In the context-scoped skill projection,
default absence to an empty catalogue, removing data-bound operations until
discovery. Retain the general registered protocol shape and supported note-only
operations. Verify the actual STRICT_JSON and NATIVE_TOOLS wire schemas as well
as post-proposal validation; instructions alone did not prevent invented refs.
Removing data operations alone allowed the model to substitute a preview note.
Until a creation's catalogue is explicitly initialized, project only the
NEED_CONTEXT outcome and reject PREPARED at admission. An explicit workflow load
with deviceIds records an empty catalogue when no data choices exist, preserving
supported note-only operations after discovery. Do not increase the trace limit
or weaken owner revalidation to accept an uninitialized proposal.

The final December runtime log scan found a second job for the same telemetry
window failing with EntityExistsException. Risk and anomaly IDs are deterministic;
persist cannot insert them again, including when the previous-risk query already
loaded that identity. Merge these results under the existing device write fence,
retaining the current recalculation, supersession and outbox deduplication rules.
Do not skip prediction re-evaluation merely because telemetry is unchanged.
The completed-job counter must use the same status tag for all outcomes;
exception class stays in the bounded failure log, not a second metric schema.
Qualify duplicate-window persistence and mixed outcomes with a real Prometheus
registry, then repeat the ordinary simulator flow on the full Docker stack.

The deterministic AI campaign also exposed optional boundary observation tag
drift: rejected calls added outcome while successful calls omitted it. Initialize
outcome before starting the observation, preserving optional-exporter isolation
and the original application exception. Exercise the real AOP proxy with the
Prometheus registry. The enabled HSL setup adapter needs the HSL Compose overlay;
an absent connector must not be mistaken for model/planner failure. Its live-feed
freshness remains separate from synthetic-identity provisioning acceptance.

Use the owner's existing nanosecond-comparable updated-at revision in both
runtime events and internal source snapshots. Require a positive revision for
HTTP recovery, preserve it in the cache, and serialize revision check and
replacement. A later event must still supersede an older recovered snapshot;
read-through is not an infinite-version override. Keep current secret hashing,
source/device/account checks and no synchronous lookup on a populated hot path.

Issuing a new token restores only REVOKED source status. DISABLED sources remain
disabled. Device/account lifecycle authority remains unchanged.

Add a portable `(device_id, recorded_at DESC)` measurements index and select
the first timestamp in descending order. PostgreSQL's MIN/MAX optimization can
still choose time-only chunk scans with the aggregate form even after indexing.
The ordered one-row query preserves empty and latest timestamp semantics. Verify the
same existing populated database and query before/after, plus current migrations
on H2 and PostgreSQL. This is a functional-read regression check, not capacity
qualification.

Replace the default mail health contributor with a focused contributor that
skips blank-host senders and delegates configured senders to Boot's mail probe.
Unconfigured recovery requests continue returning an explicit 503; configured
SMTP failures must not be hidden.

Webhook adapters validate absolute HTTP(S) URLs with a host before persistence,
through the existing provider validation boundary. Keep local fixture URLs valid.

## Validation

## Enum qualification resume — 2026-12-07

Run all repository, Java reactor, frontend and Python 3.12 suites, including
native PostgreSQL tests, then exercise the ordinary Docker API workflows.
Preserve failures and repeat the affected checks after repairs.

Jackson's enum key annotation overrides the value accessor in the current
serializer: removing redundant `JsonKey` keeps the explicit `JsonValue` for
both map keys and ordinary values. Pin both shapes in a wire regression test.
Widget setting types from the Jackson-free business module use an explicit
text-only HTTP deserializer. Dashboard body binding errors return sanitized
HTTP 400; query filters, domain validation and quota errors retain HTTP 422.

Device creation receipt replay must compare DeviceStatus directly. A retained
receipt for a decommissioned device returns conflict, preserving the existing
no-recreation boundary. Test persisted maintenance records against their first
read, since SQL timestamps have microsecond precision; compare native receipt
replay through canonical JSON, independent of Jackson integer node width.
Mutation tests must advance from the actual provisioned head version.

The real Compose pass also found two independent runtime failures. A retained
frontend node_modules volume lacked newly added dependencies because startup
used the presence of `.vite` as an installation sentinel. Always run `npm ci`
and launch Vite only after success in Compose and the local Kubernetes manifest.
The simulator's default enum binding accepted numeric protocol/profile ordinals.
Use text-only creators on those owning enums and test the actual controller
boundary before persistence, then repeat the real producer-to-telemetry flow.
The Windows bind-mounted frontend also served an old transformed module after
a host source edit. Enable one-second Chokidar polling for local container
source watching, preserving explicit Compose overrides and Kubernetes parity.
Inventory telemetry 404 is the existing no-measurements result; project it as
empty evidence just as device details already do. Preserve 403/500 errors and
clear retained readings on a confirmed empty response.

## Resume findings — 2026-11-24

Account lifecycle writes did not publish source.runtime-config events, and
internal source reads ignored account/device status. Project effective source
status from all three owners, publish every actual account/device status
transition in its transaction, and lock source rows in a consistent order.
Advance a persisted microsecond-precision revision so lifecycle snapshots cannot
lose to earlier credential events. Re-enable only sources that remain enabled
and ACTIVE in their own configuration. Deleted sources remain REVOKED. Schema
publication must not claim sourceActive while the account/device is inactive.
Repair already inactive owners with a device-owned 100-account seek sweep,
starting after 30 seconds and repeating every five minutes. Identity's existing
account-status reconciler cannot detect this source-only drift. Compare the last
stored source publication before creating a new source revision; index its
topic/message/time lookup. Replayed same-state account events use the same repair.

Gateway lacks /maintenance-outcomes/**; add it to the device maintenance route.
Replace obsolete webhook urlRef fixtures with valid local url destinations.

A same-body transport probe received 400 Invalid HTTP request received with JDK
HTTP_2 and 200 with HTTP_1_1 from the real ML server. Pin both training/inference
clients to HTTP_1_1. Diagnostics retain bounded structural validation locations,
error types, operation correlation and transport cause class names only; never
log request/response bodies, token headers or exception messages containing them.

## Combined verification

The resumed in-app browser pass found synchronous nested React glyph unmounts
when leaving the fleet, fixed-minimum agenda columns hiding actions, operation
search omitting titles/descriptions, and a capture-only dirty flag still warning
after an outcome was saved. Defer independent glyph-root disposal until after
the parent commit; make agenda columns shrink and stack in narrow containers;
match operation text while retaining existing device/location/type fences; and
let the outcome form report dirty state against its last acknowledged draft.
Keep failed or newer unsaved edits guarded and block drawer closure while saving.
The live provider returned PROVIDER_HTTP_401 in this pass; no provider credentials
are changed and no uncertain or authentication failure is automatically retried.

The resumed Windows run exposed a date-dependent DST boundary: 30 days before
2026-11-24 crosses the repeated Europe/Belgrade hour on 2026-10-25. JDBC binds
to SQL timestamp columns in the JVM timezone, so regional local time loses
ordering/range membership (2398 rather than 2400 fixture points). Keep the
current UTC storage convention; explicitly pin Docker Java and Surefire forks
to UTC and require the same option for other JVM launchers. Do not weaken the
point-count assertion or reinterpret existing Docker UTC data.

Complete all fixes before the combined affected-service checks. Add focused
regressions for source recovery/event ordering, renewal and disabled-source
fences, webhook create/update and optional/configured mail health. Repeat import,
simulator UI navigation, ML failure lifecycle, scoped access and enabled AI
workflows. Retain first-pass failures and distinguish unconfigured mail/external
AI credentials and default-off features from qualified behavior.
## Executed creation followed by an edit

After fact typing, the real planner succeeded structurally but selected
REFINE_DASHBOARD_REVIEW for an executed creation, causing the existing owner
UNEXECUTED_DASHBOARD_REVIEW_REQUIRED fence before another model call. The owner
now advertises unavailableIntents on its review choice. Projection removes only
those intents from the active subject's catalogue/schema and provides exact
lifecycle correction feedback. Explicit selected bases also exclude creation,
matching existing owner admission. Ambient history without explicit selection
does not remove new creation. Other workflows remain available.

The subsequent real planner failure had a single retained dashboardId fact of
owning type dashboard-id. Its UUID shape did not make it a device-id or array.
PrimaryRuntime now supplies immutable registered parameter/confirmed fact types
to the planner transport. The provider's per-intent input alternatives admit only
type-compatible fact IDs. This is independent of output field spelling: a
dataSourceId receipt may still bind sourceId when both own type source-id.
Canonical graph validation remains authoritative; projection rejection reports
the exact expected/actual types and supports empty optional routing inputs.

Generic analytics uses window-scoped numeric owner metadata when its configured
metric list is empty. A supplied list remains an explicit ordered profile.
Discovery errors propagate and an empty catalogue stays empty. Built-in energy
profiles remain optional; they do not define generic device capabilities.
Alert navigation uses a rule's metric only, never interpretation of prose.

Real-model creation succeeded, but the following rename tried to supersede the
completed creation step while also depending on it. Project supersession choices
from actual step state, excluding immutable execution and ancestors whose
replacement would invalidate executed dependents. Keep the canonical graph
fence, reject immutable replacement before generic dependency diagnostics, and
add edits as new steps retaining creation receipts. Terminal plans remain closed:
the next message creates a fresh graph, with the selected executed review as its
subject and no dependency on step IDs from the previous plan. Qualify this transition in
the same conversation, separately from new-conversation draft editing.

The console sends no parent review after a successful execution. A local replay of
create, confirm, save and edit showed that the new plan then had no dashboard
subject, so UPDATE_DASHBOARD_DRAFT had no base. The new plan's focus keeps only the
fact of the latest dashboard receipt. ReviewSubject resolves that fact to its review
for planner choices and for the draft edit step. It does not write the review into
the plan focus: the console shows the focused review as the plan's own answer, and
other skills load it as their base. The subject is marked RECENT_RESULT, so a target
question about another resource stays valid. If the owner refuses this unselected
base, planner choices omit it. The draft edit reads it again and returns the exact
conflict.

DashboardEditAvailability is the single lifecycle rule for planner choices and the
preparation fence. Previously choices offered REFINE_DASHBOARD_REVIEW for expired,
failed, running and unknown creations, which the fence always rejected.

A failed step can contain a successful action. Its replacement passed graph checks
and then failed with REVIEW_ALREADY_DISPATCHED. The graph now treats a step as
performed when a stored fact comes from its receipt. Reviews that register no
outputs, such as device groups, store no facts and keep the later receipt fence.

Graph checks run before canonical admission and use the same codes. They separate
steps invalidated by the proposal from unknown IDs, print a cycle path and name
uncovered goals. A failed producer remains admissible but is not suggested. Output
keys and types come from the skill registry. The existing single correction remains.

PostgreSQL enforces the single model default with an immediate partial unique
index. Hibernate may write the replacement before clearing the previous default.
Acquire the account's provider row lock before reading or writing its model
configuration. Flush the previous default before promoting or inserting its
replacement in the same transaction. Returning the already-selected model is
idempotent. The existing index continues to enforce uniqueness.
