# Localization and domain values

The console and the services speak English, Russian, Spanish, German and Simplified
Chinese. `frontend/src/i18n/languages.json` maps each language code to the name that the
language picker shows; `PlatformLanguage` in common-web lists the same codes for the
services. `npm run i18n:check` fails when the two lists differ.

The console uses i18next, react-i18next and the browser language detector.
`frontend/src/i18n/locales/<code>.json` own presentation text. English is the
fallback and part of the main bundle; the other languages are loaded when they are
selected, and a page renders after `languageReady`. A saved `voltcanary.language`
preference takes precedence over browser
language. The picker is available on authentication screens and in desktop/mobile
navigation. Changing language preserves forms and active work. The document
language, date/number formatting and API `Accept-Language` follow the selection;
pass `activeLanguage()` to `Intl` and `toLocale*String`, never the browser default.

Use `useTranslation()` in React components and `Trans` for complete sentences
containing markup. Use named interpolation and i18next plural forms rather than
concatenating translated words or branching on language. Non-React presentation
helpers use the shared `t` function. Translation keys are checked by TypeScript.
Module-level labels resolve at use time, so a language switch cannot freeze them
in the startup language. User names, entered data and retained chat messages are
not translated retrospectively.

Show a status, severity, type or other platform code with `codeLabel(code)`. It reads the
`code.<CODE>` texts; a code without a text is shown in a readable form, so give every new
enum value a text. Do not choose behavior by comparing the text of a server message:
it depends on the language, unlike the HTTP status and the error code.

To add a language:

1. Add its code and own name to `languages.json`, and the code to `PlatformLanguage`.
2. Add `locales/<code>.json` and a `*-messages_<code>.properties` file next to every
   `*-messages.properties` file of the services.
3. Run `npm run i18n:check`. It names the missing keys, plural forms and inserted values.
4. Optionally add phrases of the language to `ai-agent-input-patterns.properties` with
   examples in `recognized-requests.csv`. Without them the assistant still works: the
   patterns only save a question when a name or a period is written in a known form.

Server-owned messages in ai-agent-service, dashboard-service, device-service and
identity-service
use typed message enums and UTF-8 `*-messages.properties` / `*-messages_<code>.properties`.
`LocalizedMessages` uses Spring's request locale with the bundle's English fallback,
independent of the host's fallback locale. These services set `spring.web.locale: en`,
so a request without `Accept-Language` is answered in English. An error response is
translated when it is written; the exception and the log keep the English text.
Account emails are written in the language of the request that caused them. Write a
message as one whole sentence with inserted values, because word order and quotation
marks differ between languages.
Recognition patterns and model examples
live in the invariant bundles `ai-agent-input-patterns.properties` and
`ai-agent-prompts.properties`. They are multilingual
input data and must never vary with the current presentation locale. Model-generated
content and existing persisted messages retain their own language; selecting a
console language does not translate their history.

The assistant answers in the selected language. `AnswerLanguage` adds this rule to every
model call, so prompts stay in English and name no language. Names that a person gives to
devices, dashboards and tables stay as written. The assistant passes the selected
language on to the owner services.

The dashboard service writes the detail of a failure in English. In the other languages
`DashboardFailureText` explains the failure code instead. The stream of dashboard panels is
written after the request thread is released, so its executor keeps the language of the
request, and the language is part of the key of the query cache.

The gateway answers some errors itself, in English and with a fixed code. The console
explains these codes in the selected language (`api/gatewayFailure.ts`).

Alert notifications by email and Telegram, and the error texts of the analytics,
telemetry, alert and simulator services, are in English only.

Closed business sets use domain enums or const objects with derived TypeScript
types, rather than display labels. Assistant plan/step/control/consultation states
and identity roles/statuses are validated with Zod at the changed API boundaries.
Preparation failures use stable `PlanningFailure` diagnostic codes, transported in
the existing safety-note list; failure classification and automatic replies never
match summary prose or provider-error sentences. Assistant enum parity is checked
against the canonical protocol schema. Intent IDs
and provider types remain catalog-owned extensible identifiers. Do not put arbitrary
names, metric keys or every transport string into one global enum.

Dashboard navigation groups, catalog tabs and editor states have stable machine
values with separate presentation keys. Delivery attempts persist the
`NotificationEventType` enum as its existing string representation:
`ALERT_CREATED`, `ALERT_ESCALATED`, `NOTIFICATION_TEST`. Unknown delivery events are
rejected before lookup or persistence. Public JSON labels and persisted event names
retain their existing wire values. Conversation titles are initialized from the
first input event, without comparing translated placeholder text.

Run `cd frontend; npm run i18n:check; npm run typecheck; npm run lint; npm run test; npm run build`.
The localization check covers the keys of every language in the console and the services,
language-specific plurals, inserted values and components, visible JSX text and Cyrillic in Java, Python and
TypeScript source. Multilingual test inputs live in JSON/properties fixtures.
Run backend tests for message loading, notification persistence and conversation
title behavior; resource changes are executable behavior and need verification.

## Domain types and numerical policy

Analytics jobs carry `AnalyticsJobStatus` and `AnalyticsJobType` through their JPA
entity, repository filters, transitions and public DTO. JPA stores enum names,
so existing SQL/JSON values remain `PENDING`, `RUNNING`, `COMPLETED`, `SKIPPED`,
`FAILED`, `CANCELLED` and `RECALCULATION`. The frontend validates these closed sets
with Zod at job reads. Claiming, starting and committing use the same
`AnalyticsJobLease.TTL`; do not duplicate its duration in seconds or minutes.
Dashboard records likewise use `DashboardStatus`, with string conversion confined
to JDBC reads/writes. Catalog queries carry `DashboardStatusFilter` from Spring
query binding through the application and storage port. Its `ALL` selection
never becomes a stored dashboard state; `ACTIVE` and `ARCHIVED` bind the owning
enum names in SQL. Exact query names and default `ACTIVE` behavior are preserved,
including seek pagination and owner/deletion filters. `DashboardCatalogLimits`
shares the default owner quota and catalog page/probe policies. Persisted state
JSON accepts named states and rejects numeric ordinals and the filter-only `ALL`.
ML inference responses use Pydantic-validated `StrEnum`
prediction statuses and risk bands, preserving their JSON string values.

Frontend API domain sets use const objects with derived union types. Consumers
compare the owning domain value, including when another enum happens to contain
the same serialized word. For an external value, use `isOneOf(value, values)`
instead of casting to satisfy a narrowed array's `includes` signature. HTTP codes
have their own `HttpStatus` constants and never serve as unrelated numeric limits.

Give even single-use numeric policies names that explain purpose and units.
Timeouts, poll intervals, lease horizons, history/page limits, scoring thresholds,
weights and confidence adjustments belong to their owning flow. Runtime settings
remain typed configuration. Share constants only for the same meaning; equal
numbers with different units or policies remain independent. Empty counts, loop
increments and mathematical identities are ordinary literals, not business policy.
Tests may keep explicit JSON/SQL contract values and independent expected results.
Use Biome's `style/noMagicNumbers` audit on touched frontend flows and inspect
backend/Python literals during review. The backend, frontend and ML project skills
require correcting this legacy style when changing a flow.

Workspace membership uses `WorkspaceRole`, `WorkspaceMemberStatus` and
`WorkspaceAuditAction` in the identity owner. Role/status parsing occurs at JSON
and JDBC boundaries; repository queries bind the owning `WorkspaceLimits` rather
than maintaining separate SQL page sizes. Password bounds share `PasswordPolicy`,
while opaque token entropy and recovery mail encryption sizes retain separate
policies and units.
`WorkspaceRole` accepts its named JSON values and rejects numeric ordinals,
coerced scalars and unsupported names before membership administration.

ML lifecycle impact reads use `MlLifecycleAction` across query binding, application
services and response DTOs. `MlLifecycleActionConverter` preserves trimmed,
case-insensitive input and the default `delete` action. JSON still contains
lowercase `archive` / `delete`; unsupported actions fail HTTP binding with 400
before lifecycle reads. The current enum contains only those supported actions.

Native import compiler and owner share `VclImportMode` and `VclImportFormat`.
`VclImportProfile` owns the atomic row bound; `NativeImportLimits` selects owner
row budgets for each mode. Returned owner state is `NativeImportStatus`.
Chunk sizing is bound into SQL from the same policy used by progress verification.
Artifact count, job count, retention, display errors and reference lookup batches
have independent limits even when initial numeric values match.

Common event/VCL consumers use `JsonIntegerRange` for exact JSON integer bounds.
Dashboard wire identifiers keep their format constant inside their own module,
without introducing an event-module dependency solely for UUID text length.

Reviewed execution uses `ReviewedPlanStatus` for immutable plan eligibility and
durable outcomes, and `ActionExecutionStatus` for individual action journals and
receipts. Pending action snapshots include `READY` and `RUNNING`; these are also
part of the console's action type. JDBC parses states on reads and binds enum
names for guarded transitions. The orchestration receipt adapter preserves those
types, keeping reviewed `SUCCESS` separate from orchestration `SUCCEEDED`.
The execution lease and minimum retention use named durations. Dashboard review
history/restoration shares `DashboardReviewPolicy`; clarification reply length,
round limits and layout classification thresholds retain their own policies.

Durable dashboard working intent uses `DashboardTaskState.Status`, while an
accepted planning turn uses `DashboardTurn.Status`. A completed turn can still
leave the task needing input; these lifecycles remain distinct from executable
review and orchestration states. The owner summary carries the task enum and a
separate selection-availability enum. Stored JSON retains the named values,
rejects numeric ordinals, and keeps the same public summary projection. JDBC
binds turn states for acceptance, completion and interrupted-turn recovery.
`DashboardTaskLimits` owns task/name/selection bounds; clarification admission
shares the same reply-length policy. Task expiry, minimum retention, turn leases
and cleanup delay have named durations or unit-bearing constants.

Orchestration `PlanStatus`, `StepStatus`, `GoalDisposition` and `ControlAction`
match the canonical assistant schema and remain typed in persisted state, graph
transitions, context assembly and recovery. Control dispatch uses an exhaustive
enum switch. JSON creators reject unknown names and numeric ordinals; contract
tests compare the protocol sets with the independent schema.

`PlanResponse` also carries a routing question before an executable review
exists. Its `PlanResponseExecutionStatus` is a finite transport union with
exhaustive mappings from the owning review and orchestration enums. It does not
broaden either domain state machine. The console models the same field as
`ReviewedPlanStatus | PlanStatus`. `PlanningStatus` separately describes review
preparation. `AssistantProtocol.VERSION` and graph size bounds have one named
contract owner; question TTLs, context pages and diagnostic limits have their own
runtime policies.

Model call journals and budget attempt projections use `ModelAttemptStatus`;
budget availability uses `BudgetStatus`. `AttemptLedger.finish` accepts the
terminal-only `ModelAttemptOutcome`, so pending states cannot be supplied to
completion. JDBC parses the stored status once and binds its enum name on writes.
Replayed completion still requires the same outcome, usage and response; an
uncertain call retains its reservation and cannot invoke the provider again.
These states are independent of trace diagnostics such as `UNKNOWN`.
Embedding query bounds, vector counts, token overhead and diagnostic truncation
caps have named policies; elapsed-time conversion uses `TimeUnit`.

Native collection and row reviews share the infrastructure-independent
`NativeReviewStatus` lifecycle contract in `common-business-contracts`.
Each operation keeps its transition guards and existing database constraints:
the collection owner still rejects a stored `FAILED` state, while row dispatch
can record failure through the terminal-only `NativeRowOutcome` command.
JDBC reads and guarded writes, owner response DTOs and the AI owner client retain
the enum. The AI transport adapter accepts only a known textual state and rejects
numeric, boolean and unknown input before execution. Controller HTTP mappings use
exhaustive enum switches.

Reservation admission and response validation share `NativeFieldReservationLimits`.
`NativeReviewLimits` owns the review TTL and separate collection/row admission
quotas. Owner client deadlines, buffers and closed response field counts have
named policies. AI depends on the shared business contract rather than importing
owner service classes or placing business state in the VCL grammar module.

Schema migrations load `NativeSchemaMigrationReview` once at the JDBC boundary:
review state, UUIDs, versions and expiry remain typed across preparation,
generation cutover, archive and recovery. Canonical request/plan/impact payloads
retain their persisted strings because their exact bytes participate in review
hashes. An independent golden snapshot verifies the existing digest and public
JSON projection. `NativeSchemaDataMode` controls `PRESERVE`, `RESET` and `ARCHIVE`;
unknown or non-text input is rejected before owner reads. `NativeGenerationStatus`
is separate from review and dataset status.

The generation enum also covers initial catalog provisioning, staged import
cutover, account archive, retained-history reads and generation reclamation.
JDBC binds generation names in all journal transitions and eligibility queries;
the history port exposes the same type and JSON rejects numeric ordinals.
Import decisions use shared `VclImportMode` and owner `NativeImportStatus`
instead of comparing the generation enum with job states. Replacement plans
share their profile and scan/overflow budgets through `NativeImportLimits`.
`NativeHistoryReadLimits` owns retained-schema byte limits, generation page and
field bounds, and read timeouts. Retention has separate named minimum grace,
scan batch, timeout and scheduling policies. The generation list retains its
seek pagination and each operation's original eligibility predicates.

Native dataset and index manifests use separate `NativeDatasetStatus` and
`NativeIndexStatus` enums matching their owner lifecycle vocabularies. Catalog
provisioning, current-head reads, reference checks, snapshots, shared access and
archive bind the owning states into SQL. Catalog admission/cache/list limits and
initial versions use `NativeCatalogLimits`; generation states remain separate.

Device variable revisions carry `VariableRevisionState` from JDBC through
publication and binding admission. Rollout storage, resume and result DTOs use
`VariableRolloutStatus`; default inheritance has its own `VariableDefaultStatus`.
Default-binding requests, persisted defaults and source authorization snapshots
retain the existing `DataSourceType` enum rather than reparsing strings inside
application decisions. Named JSON values remain unchanged and reject numeric
ordinals. `VariablePolicy` owns definition/revision admission, rollout batches,
diagnostic/list caps, default propagation batches and binding version sentinels.

The shared variable wire contract carries `VariableOrigin` and `VariableOperation`
through device drafts/revisions, published processing bundles, telemetry
evaluation, series descriptors and accepted-measurement events. JSON retains
`OBSERVED`/`DERIVED` and the existing operation names; unsupported operations and
numeric ordinals fail decoding. `VariableLanguage` supplies the same language
version, input/node/depth budgets and metadata bounds to validation and evaluation.
An independent v1 contract fixture pins the original serialized bytes and digest
for qualification. Temperature conversion coefficients have named units/purpose
and retain the original arithmetic order.

Evaluation steps carry the operation enum and results carry the separate
`VariableEvaluationStatus`. The evaluator's own failure type holds that code;
diagnostic prose no longer determines result state. Live processing compares
the enum and JDBC stores its name. General telemetry quality remains a distinct
contract.

Variable units use the shared `VariableUnit` vocabulary across drafts, published
contracts and inputs, stored definitions, expression validation/evaluation and
series DTOs. JSON preserves the exact supported symbols, including the empty
dimensionless symbol and the separate `C`/`°C` and `F`/`°F` aliases. Compatibility
uses typed canonical units while serialization retains the supplied spelling.
Generic retained-field metadata and measurement storage exchange unit symbols
at their adapters. The variable vocabulary is scoped to the variable language.

Parked variable input processing carries `PendingVariableEventStatus` and
`VariableParkingReason`; retry reads map locked rows to a typed immutable record.
Capacity checks, initial attempts, retry batch/interval and the dead-letter
threshold use `VariablePendingPolicy`. SQL binds state names while retaining the
original guard lock, per-event transaction and dispatch/update ordering.

Accepted variable measurement events carry `MeasurementEligibility` through
telemetry publication and analytics admission. Live/backfill lineage stores the
same enum names. Processing-context schema and event versions have owning
contract constants; binding/node and accepted-measurement budgets belong to their
respective shared contracts.

Variable series requests use `VariableSeriesReducer`; response aggregation modes
use `VariableAggregationMode` with exhaustive reducer mappings. Lineage outcomes
are typed records with `VariableEvaluationStatus`. SQL binds eligible evaluation
state, aggregation interval and page/probe values. `VariableSeriesPolicy` names
range/page/bucket bounds, latest/lineage sizes and display gap/bucket policies.
Analytics variable rules retain separate cooldown, deduplication, live-age,
dry-run window, evidence and observation-page policies. Reconciliation scheduling
and bundle page sizes also have named limits.

Source lifecycle status is the infrastructure-independent `SourceStatus` in
`common-business-contracts`. Device entities and internal response DTOs, ingestion
cache/resolution and adapter runtime configuration retain that type. Runtime
events still decode their transport text once at the ingestion adapter; the
owner HTTP lookup uses its own strict enum reader. The shared module has no
Jackson or Spring dependency. Source protocol and adapter protocol vocabularies
remain owned by their respective contracts.

`SourceTokenPolicy` shares source-token entropy, token marker, lookup-prefix
length and digest algorithm between generation and verification. Both use the
JDK `HexFormat` lowercase encoding. Registry HTTP deadlines, response-character
budget and minimum configuration revision have names; reconciliation metrics
use `SourceReconciliationOutcome` while preserving existing lowercase tags.
Source CSV column positions/count and identifier bounds also have named policy.

Notification attempt responses and channel diagnostics retain
`NotificationAttemptStatus`; provider commands and notification requests retain
`NotificationEventType`. The event vocabulary includes the existing configurable
rule producer's `CONFIGURABLE_RULE_MATCHED` and the migration's persisted `MANUAL`
value as well as alert creation/escalation and delivery tests. Retraction SQL
binds the owning attempt/event enum names. A separate `NotificationAlertStatus`
projects real alert states plus synthetic `TEST` without expanding `AlertStatus`.
Provider payload mapping writes the original string values at the wire boundary.

The console validates notification event/status values with Zod at attempt-list,
test-delivery and diagnostics reads. Notification text limits, retry floors,
executor bounds and scan defaults have named policy. Metric delivery outcomes
keep their own vocabulary and original lowercase tags, including suppression.
Provider/channel identifiers remain catalog-owned strings; the built-in
configurable-rule alert identifier is shared through `AlertTypeNames`.

Migration scan limits and overflow probes, reference batches, error caps,
prepared revision and profile identifiers use `NativeSchemaMigrationLimits`.
SQL binds review/generation states and scan limits from their owning types and
policies. Integration coverage includes identity-preserving migration, empty reset
generations and archive with retained rows, cancelled reviews and exact replay.

Configurable-rule grant reviews, evidence-policy reviews, grant revocations,
rule reservations and effective grant/policy views retain separate owning state
enums through JDBC records, application views and controllers. Policy reviews
exclude cancellation, matching their database constraint; effective grant expiry
is derived without adding a persisted state. SQL predicates and mutations bind
the enum names, including authority locks and native dependency scans. Review
quotas/TTLs, scope bounds, polling delays and dependency scan limits have named
policies; dependency queries preserve their overflow probe and byte budgets.

Alert responses and action results retain `AlertStatus`; alert responses also
retain `AlertSeverity`. Both enums reject non-vocabulary JSON values. Event
payload records preserve the lifecycle type until serialization. Configurable
window mutations, dashboard incident predicates and inbox history deletion bind
the owning enum names; alert list limits and page sizes have separate policy.
The console validates lifecycle/severity at alert-list/page reads and lifecycle
at acknowledgement/resolution reads with Zod, retaining the existing wire values.

The alert-rule protocol shares `AlertRuleType`, `AlertRuleConditionType`,
`AlertSeverity` and `RuleEvaluationStatus` from `common-events` between the rule
owner and analytics. Rule entities persist names with `EnumType.STRING`; request,
response, snapshot and preview records retain their types. Rule scope remains
owner-local. Separate type/scope filter enums include `ALL` without broadening
persisted values, and the actual controller binder applies their parser.

Rule admission limits, metadata deadlines and configured-rule evaluation defaults
have named policies. The console uses a shared Zod rule contract for API reads,
form selections and draft recovery; type casts do not validate stored drafts.
Rule labels and preview outcome labels are localized resources, independent of the
wire names. Wider anomaly-type/severity storage remains its own contract.

Account, identity-user and device lifecycle vocabularies are independent shared
wire enums in `common-events`. Owner JPA entities still persist string names.
Account lifecycle events, HTTP snapshots, identity drift reconciliation, alert
access and dashboard/AI ownership adapters retain the appropriate type. One
exhaustive identity-to-account projection serves both outbox and reconciliation.
The dashboard explicitly depends on the shared protocol module; projections
ignore unrelated response fields while validating their own status and identity.

Account authorization predicates bind owning enum names in registry, native,
shared access, variable processing and template SQL. Source predicates use the
separate `SourceStatus`. Lifecycle scans, metadata deadlines and bounded target
lookahead have named policy. Frontend device/account decoders validate these
vocabularies; device catalog types remain extensible strings.

Platform roles use the single `common-security.UserRole` vocabulary issued by
identity: `USER`, `ADMIN`, `SUPPORT`. JWT issue/verification, identity entities,
human principals and Alert/ML controller/service paths carry this enum. JSON
role deserialization lives in the identity adapter, keeping `common-security`
free of Jackson. ML writes share an owning typed role policy; resource access
checks still apply. Gateway authorization reads typed verified claims instead
of reinterpreting a header generated earlier in its filter chain.

Workspace roles are separate. The device application actor projection includes
`VCL_WORKER` without adding that marker to platform user roles; only its human
cases map back to `UserRole`. JWT/header serialization writes enum names at the
transport boundary. Malformed role fixtures sign raw claims independently of
the typed issuer so validation tests can exercise unknown and non-textual input.

The common event publisher and its identity/device/telemetry/analytics producers
share infrastructure-independent `EventOutboxStatus` (`PENDING`, `PROCESSING`,
`PUBLISHED`, `FAILED`). Analytics JPA/repository fields retain the enum, while
SQL writers and fenced transitions bind its names. `common-web` explicitly
depends on the pure contract module. Publication metrics use a separate typed
`OutboxPublishOutcome` with unchanged lowercase tags: a failed attempt can
return to `PENDING` without representing a durable terminal failure.

`EventOutboxPolicy` names claim batch size, attempt limits, lease/retry/send
intervals, initial attempts, error length and table identifier bounds. Owner
reconciliation configuration keeps separate named defaults. Operational metrics
bind owning outbox/job/dataset/training/model/label enum values and retain their
original selected series and time windows. Claim renewal/completion still fence
by publisher ID and attempt number; this refactor does not alter retry counting,
locking, replay or event payload bytes.

Maintenance windows and operations use shared derived `MaintenanceStatus` with
one date/cancellation resolver and one owner Criteria specification. DTOs and
alert/analytics snapshots retain that type; stored dates/cancellation remain the
source of truth. `MaintenanceStatusFilter` owns query-only `ALL` and is bound
through controller advice with Spring property editors. Filtering still precedes
pagination and preserves the independent operation cancellation flag.

`MaintenanceWindowEventType` retains the four event names independently from
audit action identifiers. Maintenance policy names text, list and initial-revision
limits. The console shares one const-derived status contract for windows,
operations, nested child summaries, filters and Zod reads; calendar page/roster
sizes, breakpoint/week/selection defaults have names. Status labels are localized
resources, with generic catalog-type formatting kept separate.

Maintenance outcomes share distinct `MaintenanceOutcomeType`,
`MaintenanceOutcomeSeverity` and `MaintenanceOutcomeSource` contracts from the
device owner through its HTTP change feed, analytics persistence and ML label
classification. Enum fields use string persistence and strict textual JSON
creators. Outcome severity is independent of alert severity. Named outcome
policy supplies text bounds, finite confidence range/default, downtime minimum,
change-page limits and initial revision. The console validates outcome response
states and DOM selections with Zod; outcome and severity labels use localized
resources. Optional severity and source/confidence defaults remain explicit.

The workspace role vocabulary (`OWNER`, `MANAGER`, `MEMBER`) now lives in pure
`common-security.WorkspaceRole`, separate from platform user and worker roles.
Identity membership requests and device/dashboard authority reads use strict
Jackson deserializers in transport code; the shared security module has no
Jackson dependency. Membership records and the native workspace port retain the
enum. Manager checks use its exhaustive permission method. The native membership
digest retains the same role name and canonical envelope.

Workspace membership SQL binds `WorkspaceMemberStatus` and `UserStatus`
independently, and revision increments have an owner policy name. The console
validates role/status responses with Zod, restricts assignable roles, and keeps
explicit role option values independent of translated labels. Resource
grant subject/scope/action contracts remain a separate vocabulary.

Workspace resource actions use pure `common-security.ResourceAction` through
`WorkspaceAuthorization.Decision`, owner authorization, native resource reads,
business/maintenance actions, dashboard capability intersections and service
scope protocols. Its explicit `wireValue()` retains dotted lowercase names;
common-web serializers/deserializers and the decision HTTP adapter keep Jackson
out of the shared security module. The internal action query uses a targeted
Spring binder. AI skill names that happen to include `device.read` remain a
separate namespace and are not resource permissions.

Owner grant recipient/scope and audit actions have independent finite enums.
JDBC parses them once and writes their names; actions use their explicit wire
mapping. Grant/read/audit/revision bounds use `ResourceGrantPolicy`, while
`ResourceAuthorizationPolicy` names authority snapshot and decision budgets.
`DashboardReadPolicy` names the internal owner-read detail/series/metric/row/
offset/range admission budget. Device location-filter count keeps a separate
policy from the authorized device subset even though both currently equal500.
The console shares const-derived grant contracts and Zod validation, with
localized presentation and explicit option values.

Dashboard collaboration carries `DashboardCapability` through audience records,
JDBC, permission collection, application authorization and lifecycle/publication
checks. `DashboardRecipientKind` and `DashboardSharingAuditAction` own their
separate finite vocabularies. Candidate queries bind dashboard status/recipient
types, and grouping/duplicate checks use typed recipient identities instead of
concatenated strings. `DashboardSharingPolicy` names audience/preview/candidate/
audit/revision limits; the unpublished revision belongs to catalog policy.

`DashboardPermission` is the explicit lowercase dashboard-view projection and
includes owner-only deletion and lifecycle restoration. These actions are not
sharing capabilities. The projection preserves wire names and lexical grant
ordering; grant JSON creators reject numeric ordinals and unknown/foreign names.
Frontend API reads validate sharing matrices and view permissions independently
with Zod. Components retain derived types, parse recipient selections and render
localized labels with explicit machine option values.

Resource scope selection uses pure `common-business-contracts`'
`DashboardScopeMode` in the device owner, dashboard query records, widget
capabilities and scope-producing adapters/templates. The shared business module
has no Jackson dependency; `common-web.DashboardScopeModeJsonDeserializer`
validates textual JSON at the record boundary. Scope defaults remain owned by
each caller: absent dashboard binding is ALL, present dashboard scope defaults
to DYNAMIC, and device requests default to ALL. Resource/time modes stay separate.
`DashboardScopePolicy` shares filter-count/key bounds, while decision device
budgets remain in authorization policy. `DashboardCadencePolicy` names the
existing interval bounds/configuration fields and uses ceiling millisecond
conversion. Source options keep their independent read cap.

The frontend uses one const-derived scope contract and Zod for API/DOM values.
Definition validation preserves the original definition, nullable modes and
unrelated fields. Widget scope labels use localized resources instead of a local
English dictionary or type assertion. Evidence projection reuses the real query
scope decoder instead of testing a raw JSON string.

Canonical assistant planner responses use `PlannerDecision` through protocol
records, graph admission, orchestration and runtime callbacks. `BindingKind`
retains exact lowercase wire values in the sealed literal/fact-reference/
step-output records. Each record checks that its discriminator matches its
variant; Jackson still uses the original canonical subtype names. Skill-registry
planner validation binds the schema-validated response once and examines typed
inputs and binding variants.

The primary planner projection reads retained goals and step states through
existing `PlanSummary`, `GoalDisposition` and `StepStatus` types. Its
`PlannerBindingKind` observes canonical shapes plus projection-only
`resource_refs` while lowering/raising references. Recognizing unknown untrusted
shapes does not admit them: registered schema validation remains mandatory and
still owns model rejection/correction. Planner decision diagnostics use optional
enum recognition without turning malformed diagnostic metadata into a new
execution failure. Projection reference/cardinality bounds have purpose names;
canonical schema files, wire names and projection version are preserved.

Model routing retains `ModelCallPhase` (`PLANNER`, `STEP`, `REPAIR`, `VERIFY`,
`CONSULT`) in policy profiles, qualification tuples, selections, context
preparation and runtime callbacks. Budget persistence independently uses
`ModelAttemptPhase`, which also includes `EMBEDDING`. An exhaustive
`fromModelCall` projection maps routing phases into ledger phases; embedding
attempts cannot enter routing selection/profile admission. Canonical routing
and budget-state model-call fields keep their existing five-value vocabulary;
the ledger's embedding receipt is a separate internal shape.

Attempt JSON keeps uppercase phase names across reservation/replay, and trace
metadata serializes names at its boundary. Consultation gates, repair/verification
correction rules and policy qualification compare typed phases. The primary
runtime's existing turn/plan budgets, candidate limits, unknown-cost reserve and
provider framing allowance use `PrimaryModelBudgetPolicy`. Digest length,
context-byte/target-label bounds and plan lifetime remain independently named
runtime policy. Routing cost arithmetic names the per-million-token divisor and
whole-micro-unit ceiling scale without changing rounding or reserved amounts.

Routing policy and preference records now retain `ModelRoutingMode` (PINNED/AUTO)
and `UnknownPriceBehavior` (STOP/RESERVED_UPPER_BOUND). Canonical candidates,
availability sets, provider proposal normalization, prepared exchanges and replies
retain `ModelOutputMode` (NATIVE_TOOLS/STRICT_JSON/JSON_TEXT). Configuration's
provider response-format strings are parsed by the existing capability adapter;
those spellings are independent from canonical model output modes.

The ledger's `ModelAttemptOutputMode` additionally contains EMBEDDING.
`ModelRouting.ReservedCandidate` keeps the original candidate JSON fields while
retaining this independent reserved-output vocabulary. Canonical candidates
project explicitly into it; a model exchange must project back into one of the
three model-call formats, and embedding cannot cross that boundary. Record JSON
names, canonical schema and persisted attempt structure remain unchanged.
Shared proposal-tool naming, named output-cardinality bounds and TimeUnit-based
elapsed conversion remove duplicated literals without changing wire behavior.

Internal reservation metadata retains `ModelRouteReason`, `RequestSizePrecision`
and `ModelAttemptPurpose` through routing, attempt JSON, context-size records,
embedding dispatch and trace serialization. Purpose includes actual model-call,
consultation, catalogue-index/query and private-knowledge embedding producers.
String UUID/hash inputs serialize the existing enum names explicitly, preserving
stable embedding reservation identities.

Canonical `BudgetStateAttemptsItem.routeReason` remains an explanation string:
the schema and independent examples allow human-readable rationale, unlike the
ledger's finite internal reason code. Context-size estimate is the schema-owned
EXACT/ESTIMATED vocabulary. Enum rejection tests exercise malformed ledger/context
metadata without restricting explanatory text.

Widget-catalogue advisory search owns finite mode/diagnostic enums and named
query/document/catalogue/index/vector/match limits and lexical/semantic weights.
Values and output labels stay unchanged; lexical fallback remains advisory and
does not grant model execution or resource authority. Fixed-point size metadata
iteration has its own named budget.

Dashboard scope metadata now retains the owning `DeviceStatus`, shared
`DashboardFreshnessPolicy` (PERIODIC/SPARSE/MANUAL) and separate
`DashboardCadenceSource` (source_configuration/dashboard_default) types. The
freshness policy is promoted from the query DTO to the pure shared contract;
common-web owns strict textual decoding and cadence wire serialization.
SQL status/source types are parsed at the owner boundary. CSV remains manual;
mixed sources retain periodic policy and the minimum known periodic interval.

`MeasurementFreshness` owns measurement-age states and the existing threshold:
300 seconds without a configured interval, otherwise the larger of 60 seconds
and three intervals. Missing policy still follows periodic behavior. Widget
policy/interval overrides retain precedence. Manual/sparse states, unknown
measurement age, exact threshold inclusivity, registration-active counts and
cadence-basis output labels remain independent. Notes, widget manifest version,
single-device cardinality, unknown evaluated count and confidence bounds now
have named policies; shared constants do not add new owner evidence.

Dashboard query configuration retains six typed `MatrixColumn` values with the
existing lower/camel-case JSON labels. Its limit remains eight requested columns,
independent of vocabulary cardinality; null, unknown and ordinal values fail
admission. Metric and vehicle field keys remain open identifiers with named,
compiled grammar checks. Query row defaults, cadence/source/fleet/column bounds
and variable metric prefixes have purpose names; owner pagination bounds reuse
the existing read protocol policy.

Widget manifests carry `WidgetEvidenceKind` directly, avoiding repeated string
parsing in projections. `ManifestTimeBasis` advertises data time interpretation;
`ComparisonIntervalBasis` separately records resolved comparison provenance.
Both preserve their uppercase JSON names. Position widget variants are recognized
within the extensible registry rather than closing the entire widget vocabulary.
Elapsed preset windows, owner-read pool/queue budgets, latest-only lookback,
manifest versions, series/detail limits and minimum grid sizes are named without
changing values. Calendar boundaries still use the selected timezone and existing
31-day admission limit; previous comparisons retain equal elapsed duration.

Owned widget setting descriptors retain `WidgetSettingType` (BOOLEAN,
AUTO_BOOLEAN,TEXT,SELECT,FIELD_SET) and `WidgetSettingSection` (GENERAL,APPEARANCE).
Both are required; strict textual creators preserve their existing JSON names.
Schema generation and value validation switch over the owning enum exhaustively.
Binding budgets, state-label length, field-key grammar and descriptor version are
named with their existing values; generated settings schemas retain the same
English descriptions and constraints.

The frontend shares setting constants and Zod schemas between catalogue response
validation and editor controls. Automatic boolean DOM selection uses a typed
transform into undefined/true/false. Automatic reset still removes only the
selected setting; explicit false and unrelated legacy presentation survive.
Display groups and labels remain independent text rather than domain selectors.

The nineteen standard setting labels, thirteen group headings and five choice
labels now use `WidgetCatalogText` with an invariant English resource bundle.
Descriptors emit explicit `labelKey`/`groupKey` fields for the frontend's localized
resources. Rendering resolves known keys through i18next and preserves extension
fallback text when a key is absent or unknown. Group identity remains stable
while the displayed language changes; selected values and saved presentation
never contain translated labels.

Settings-schema descriptions and owner fallback text stay invariant across
request locales. AI model contracts omit the UI translation keys from copied
setting metadata, preserving English semantic context without extra rendering
instructions. Complete owner metadata remains pinned for access revalidation.
Newly prepared descriptor metadata includes the keys; persisted reviews created
before this metadata change may require fresh preparation under the existing
descriptor-change guard. The i18n verifier checks catalogue-key coverage and
exact English fallback parity with the frontend resources.

Shared pure `WidgetDataKind` retains four descriptor kinds, while
`DashboardDataFamily` admits the three actual selectable families. Its explicit
projection preserves descriptor compatibility without admitting operator text as
recorded data. Common-web owns strict JSON readers; required descriptor/choice
discriminators cannot be null. AI readers validate the same shared family before
selection, normalization and reference hints, while serialized context maps keep
their wire values.

Capability requests retain five supported relative periods and four view
purposes; views retain the two readiness values. Request defaults stay nullable,
but view purpose/readiness are required. Long-period source restrictions,
authorization-before-evidence ordering, exact identity matching and preparation
requirements are preserved. Choice identities explicitly serialize the existing
family name; descriptor, purpose and readiness JSON names are unchanged. Owner
selection/choice budgets and independent AI context/reference bounds are named.
Frontend catalogue and capability API readers validate the same finite domains
with Zod. Registry IDs, measurement keys and units remain open strings; typed
capability membership grants no access, measurement freshness or history proof.

Position owner responses retain shared `PositionFreshness` with FRESH, STALE and
NO_DATA only. Capability metadata independently retains the adapter's UNKNOWN
case; known position states map exhaustively into `CapabilitySourceFreshness`.
Current observation states UNKNOWN/EMPTY/OBSERVED/MISSING and history state
UNKNOWN have separate types and remain required in capability choices. None
establishes connectivity or a historical-presence/absence proof.

`PositionReadPolicy` names the existing 30-second stale threshold, 15-minute fleet
track window, 24-hour maximum history range, one latest row, 1000 returned points
and one extra truncation probe. Repository queries bind the named limits without
changing time boundaries or newest-point selection and ascending return order.
Dashboard metadata reads name their 400-field/100-character budgets, validate
text keys and reject malformed source-state shapes while retaining UNKNOWN for
an absent/null freshness property.

Individual and fleet frontend API readers validate position freshness; capability
readers independently validate observation/source/history domains. Vehicle
controls use the shared constants, and map markers/tables render translated
status labels and selection text. Rendering a recorded history point retains
the existing presentation-only FRESH marker; it does not update owner evidence.

Source policy fields and owner field reads now retain `TelemetryFieldType` with
seven wire values: number, boolean, string, decimal, point, spatial_ref and
instant. Source normalization, enabled-variable retention, interval/occurrence
field guards and source-binding projections carry this type. VCL kinds are
projected explicitly; legacy JSON numbers still require an exact conversion
before becoming VCL-ready fields. The refactor does not grant that readiness.

`TelemetryFieldConstraints` names the existing policy/value limits, key/path
grammars, numeric magnitude, decimal precision/scale, coordinate bounds and UTC
microsecond resolution. Configured-field maps retain textual discriminators;
validation parses them once and switches exhaustively on the owning enum.
Decimal normalization retains exact canonical strings, including rejection of
out-of-bound precise coordinates before floating-point rounding.

GPS envelope validation names speed, heading, ignition, fuel and odometer bounds,
and reuses the same coordinate limits. Configured-field descriptor keys and the
source-policy mapping key have shared owners rather than repeated string
literals. Template names/counts, device-code grammar, initial version and revision
increment have named policies; repository writes bind version values while
retaining the existing optimistic version check. UI template bounds and field
polling intervals also have names.

Dashboard vehicle-field capabilities retain their existing three primitive
types. `VehicleFieldValueType` explicitly projects that subset of the seven
owner types. `CapabilityValueType` independently adds coordinates and domain
facts for the five capability types. Unsupported owner types remain rejected in
that vehicle path. Choice identity inputs explicitly serialize lowercase wire
types; enum text preserves the existing record-based snapshot representation.
Runtime identity/hash qualification is still required.

Frontend field reads use a discriminated Zod schema to preserve type/value shape.
Decimals remain strings and points remain coordinate objects. Shared presentation
helpers translate type labels and coordinate values; vehicle primitive rendering
does not stringify point objects. Template selectors enumerate the owner types
with explicit wire values and schema-validated DOM selection, so translated
labels never become stored type codes. Localized resources own the new labels.

Source-binding definitions and captured observations retain six admitted types
through `VclSourceFieldType`: BOOLEAN, TEXT, DECIMAL, POINT, REF and INSTANT.
The full VCL type registry is broader. Source metadata explicitly projects into
this subset, with `VclSourceMappingGap` preserving the exact numeric-conversion
and unit-mapping gaps. A projected DECIMAL type for a legacy JSON number does
not imply readiness or a supplied exact conversion.

Projection and observation-page readers use `VclObservationKnowledge` for KNOWN
and UNKNOWN field values, separately from upstream coverage and readiness.
Missing values retain the existing reason and null value. Exhaustive value
switches preserve exact decimal strings, false/empty values, structured points
and canonical reference/time values. Source policy bounds and grammars are
reused; observation-page text validation retains its Unicode-code-point bound,
independent of the source policy's UTF-16 bound. Canonical field identity text
and encoded payload formats are unchanged by enum serialization.

Durable input receipt status uses `ObservationInputStatus` (PENDING/ACCEPTED),
independently of capture outcomes such as REPLAY and journal readiness. Capture,
recovery and readiness SQL bind those names, and stored capture receipts are
read into typed records. `ObservationFailureCode` accompanies capture exceptions
through schema storage, generation, source position/coverage and journal reads.
Controllers select HTTP statuses from that code rather than exception prose;
sanitized owner responses and diagnostic messages retain their wire spelling.

Capture sizes, schema/configuration capacities, checkpoint increments, recovery
batch/delay, query timeouts and ranged-read probes have named policies. Shared
schema-publication constants own the event type/version/producer/topic. The
independent projected-field fixture anchors canonical bytes with digest
`98388846ae2f57a8d86c48aebae2402c28cd6b84c4cf0d80e5d105f207440946`.
Functional projection, HTTP, SQL recovery/replay and canonical-integrity
qualification remains pending; compilation does not establish those results.

Journal readiness now retains `VclJournalState` with DISABLED, SCHEMA_PENDING,
AWAITING_INPUT, INPUT_PENDING and READY through the owner, shared DTO and source
capture wrapper. Its codec rejects malformed or foreign state values. Existing
guards still require READY to agree with the journal flag and actual generation
and checkpoint progress; membership alone never supplies coverage or evaluator
readiness. Source activation and generation scope checks remain independent.

Observation pagination retains `VclObservationTruncationReason` with PAGE_ROWS
and PAGE_BYTES through query results, page factories and JSON parsing. Completed
pages retain null reasons; incomplete pages require a reason, and PAGE_ROWS
still requires the requested row count. Ranged and contiguous-prefix read
semantics and public wire names are unchanged.

Named read policies retain one to 128 rows and the 8192-byte request budget.
Shared source-pin bounds own the 512-character external ID and initial schema
revision. Canonical textual checkpoints still admit the full nonnegative
signed-long range with overflow, leading-zero and numeric-coercion rejection.
Tests added for the actual readiness/page codecs and body budgets compile;
functional owner, wrapper, pagination and analytics qualification remains pending.

Source proof coverage now retains UNKNOWN/COVERED through
`VclSourceCoverageStatus`. Owner results use five `VclSourceCoverageReason`
values; captured-reader results explicitly add PROOF_OUTSIDE_CAPTURED_CUT through
`VclCaptureCoverageReason`. The owner codec parses the narrower vocabulary and
projects it exhaustively. The local reader restriction cannot be supplied as
owner proof evidence. UNKNOWN requires a reason; COVERED has no rejection reason.
These types are independent of conservative journal coverage metadata.

Nullable `VclSourceEventTimeBasis` retains SOURCE_EVENT_TIME_V1 through proof
commands, JDBC storage, owner responses and authenticated consumer evidence.
Absent basis stays unsigned and does not qualify event time. Actual controller
binding rejects malformed basis values before owner effects. JSON, SQL and hash
boundaries explicitly serialize enum names, preserving the existing event-time
digest inputs and composite proof identity format.

The shared contract names the 24-hour single-attestation interval and two to
64 composite parts. Owner attestation/composite capacities, candidate scan and
contradiction probe have independent named limits; SQL binds their values.
JDBC proof reads use column labels, and producer sequence grammar is shared
with `SourcePosition` while retaining its positive 18-digit bound. Existing
generation, source-gap, contradiction, accepted-time and captured-cut checks
remain mandatory.

The independent event-time proof fixture anchors digest
`afd1a6cae96ea77d5caa8902def5087cffc8ae80c268082af44b0b2d4b6aca44`.
New codec and HTTP tests compile with the implementation; functional SQL,
composition, digest, replay and owner-authority qualification remains pending.

Conservative journal and diagnostic-preview metadata now retain
`VclJournalCoverage.UNKNOWN` and `VclJournalTimeProvenance.UNQUALIFIED` through
readiness, page records, stored observation JSON, source capabilities, producer
position progress and window preview helpers. These restricted types are
independent of proof coverage status and source event-time basis. Neither a
journal-ready flag nor contiguous producer positions supply a completeness or
event-time attestation.

Actual readiness/page readers reject malformed, absent and proof-only metadata
values. Constructors preserve the explicit UNKNOWN/UNQUALIFIED profile guards,
and raw observation/capability JSON serializes names with their existing spelling.
Position-range adjacency, initial sequence, empty progress and latest-row probe
have named policies; prefix and latest queries bind their values without changing
range merging or gap reporting. Codec rejection tests compile; functional
position-range SQL, wire/hash and preview qualification remains pending.

Signed worker scope now retains fourteen `VclWorkerOperation` values across
analytics/alert callers, JWT claim parsing and device/alert owner controllers.
The admitted HTTP methods separately use `VclWorkerRequestMethod` (GET/POST).
JWT operations and request-digest methods explicitly serialize their existing
uppercase names. Scope identity, claim set, issuer/audience, key identifier,
target and request framing retain their current wire values and checks.
Common-security remains independent of Spring and Jackson; its actual claims
decoder performs strict enum lookup and rejects malformed/unsupported operations.

Assertion claims, header, key/audience/digest grammar, size bounds and lifetime
limits have named owners. The shared default assertion lifetime remains 20
seconds within the existing one-to-30-second bound. Caller request deadlines
have separate named Duration policies. Private as-of and alert request enums
couple routes to their signed operations and use exhaustive dispatch; paths no
longer select actions through string suffix fallthrough. Fresh deployment,
bundle, grant and owner revalidation remains mandatory around RPCs and effects.

Independent request-framing fixtures anchor GET digest
`03109ee982e7cc3c345835a4cb7d3cf72901b69a1611f6722c4c4b71167bcabf`
and POST digest
`3245b0809ceb4f0d1b3339ca3488eba942ef7c5902de4248c604bb7b9b3c0f8d`.
Actual Nimbus signing/verification, malformed signed claims, method/path/body
binding and crypto/request-bound tests compile. Functional cryptographic,
HTTP authority, replay and alert-effect qualification remains pending.

Bounded owner HTTP clients retain `OwnerReadFailureCode` in transport exceptions
and `OwnerRevisionKind` for the nine revision targets. Each target supplies an
explicit unavailable/fallback pair and separate user/worker response policies;
error names are no longer assembled from a string kind. Concrete client policies
use Spring HTTP statuses and accept exactly OK. Unknown statuses retain the
operation's sanitized fallback. Source-capture user/worker not-found responses,
user revision conflicts, account authentication failures and internal readiness
versus evidence conflicts deliberately remain distinct. Catch/recovery adapters
compare typed codes; conversion into the broader VCL error vocabulary occurs at
the adapter boundary with the existing textual name.

Response bytes, dataset request bytes, control-request bytes, stream buffer and
oversize probe have named policies. Assertion size reuses the signing/verifying
contract's serialized-character limit. Bearer prefix matching remains case
sensitive in these clients, and automatic redirects remain disabled. Window-alert
effect/receipt/settlement routes use a local enum. Protocol tests cover actual
HTTP mappings, unknown statuses, redirect refusal and bounded reads; they are
compiled with this batch, with functional execution deferred to qualification.

Native query requests retain `VclQueryReadMode` (LIVE/SNAPSHOT) on the
grammar-validated document. Their response manifests use the separate
`VclQueryConsistency` union, including HISTORY. `NativeQueryPage` carries typed
completeness and page reasons with consistent cursor/reason guards: partial
pages need a continuation, completed pages have no reason, and UNKNOWN live
drift does not qualify a completed historical or snapshot read.

Exact-one as-of responses retain `VclAsOfStatus` and `VclAsOfReason` through owner
resolution and segment DTOs. KNOWN requires a row and no reason; UNKNOWN requires
one of the three as-of reasons and no row. These vocabularies are independent of
telemetry knowledge and coverage. Graph lookup time selection uses
`VclLookupTemporalMode`; unsupported modes no longer fall through to event-time
reads. `VclAsOfProfile` names shared key, segment, manifest-shape and microsecond
precision bounds. Owner query probes, SQL timeouts, split-row bytes and compiler
cache budgets have separate names; query/digest wire values remain explicit.

The console's `nativeQueryContract` supplies constants and Zod admission for
actual own/shared/history query and temporal API responses. Its status/row/reason,
snapshot identity and page metadata guards reject unsupported combinations while
retaining exact record versions and decimal strings. The temporal pane validates
POINT/SPLIT DOM selection without casts and translates every as-of reason through
localized locale keys. Protocol/schema tests are added and compiled; SQL, HTTP, browser
and canonical replay execution remains part of the deferred qualification.

Graph IR retains the twelve `VclGraphMethod` operations and six
`VclGraphOutputKind` port outputs through compilation nodes, registry descriptors,
kernel selection, evaluator preparation and worker recovery. Graph methods remain
independent of scalar/conversion methods. Authored and persisted JSON is admitted
at the boundary; application comparisons, profile filters and version-key sets
retain enums. `ExecutionPins.operatorVersions` uses typed graph keys.

Graph method values and map keys serialize with their explicit lowercase wire
names. Capability ordering still compares those names, and diagnostics preserve
the same spelling. Registry grammar bytes and canonical bundle envelopes remain
unchanged. An independent graph/node/operator-map fixture anchors SHA-256
`6586493a6c96d7d2df14adf39bd6374dd3f6cb0dda1f9322a92b2bb37e56d132`.
The actual IR/map decoder contract tests reject ordinals, missing/foreign values,
uppercase Java enum names and scalar methods in graph slots. They compile with
this batch; functional canonical/hash, bundle replay, owner/worker and evaluator
qualification remains deferred. Typed graph membership adds no execution authority.

Scalar expressions use `VclExpressionOperation` for CONST/FIELD/CALL and the
independent 21-value `VclScalarMethod` call vocabulary. Registry keys/descriptors,
type inference, scalar IR and evaluation retain these types. Internal scalar IR
stores the node operation and call method separately; constructor guards require
the appropriate literal/field/arguments tuple. These internal program objects
are not the canonical authored-expression JSON. Authored JSON names, grammar and
registry fingerprint inputs remain unchanged.

Native SQL uses the same expression/method types while keeping its restricted
pushdown subset. Native query capabilities emit explicit method wire values.
General physical-unit IDs and import conversion methods are independent of the
scalar vocabulary. `VclDurationUnit` supplies exact us/ms/s/min/h factors for both
scalar duration calls and native imports, preserving integer microseconds and
existing decimal/error handling. Expression depth and node budgets are named.

The independent scalar descriptor fixture anchors canonical SHA-256
`01e4a2e1833e289e78deaaf0cb81d97a09a6eb931f37d491907c6c5049e370ec`.
Contract tests cover the actual compiler's separate node/method types, registry
membership, descriptor JSON spelling, rejected foreign/ordinal methods and exact
duration factors. Tests compile with the change; scalar semantics, pushdown SQL,
import boundaries, canonical hashes and owner/worker execution still require
the deferred combined functional qualification.

Import conversions retain the independent nine-value `VclImportConversionMethod`
through validation, execution and reference discovery. Shared spelling such as
convert_unit does not merge scalar and import contracts. Empty-value, decimal
rounding/separator, timestamp format and DST selection use separate enum policies.
Their existing wire names and authored mapping snapshots remain unchanged.

Scalar methods, import conversions, decimal separators and instant formats use
their explicit `JsonValue` accessor for both JSON values and map keys. Do not
combine `JsonKey` with that accessor: the current Jackson enum serializer then
falls back to Java names for ordinary values. Qualification pins both JSON
shapes, including `add`, `parse_decimal`, `,` and `YYYY-MM-DD HH:mm:ss`.

Unknown policy values no longer select preserve-empty, HALF_EVEN, local-time
parsing or an earlier offset by falling through. REJECT rounding maps explicitly
to UNNECESSARY; HALF_EVEN uses its JDK mode. RFC3339 offset input still needs no
local timezone/DST metadata. Local input retains strict formatting, real timezone
gap/overlap checks and explicit EARLIER/LATER/REJECT behavior. Boolean token shape,
token-count and Unicode code-point limits, atomic row bound, BOM and local-time
formatter policies have purpose names.

`NativeImportConversionContractTest` prepares direct conversion checks for empty
policies, precision loss and malformed rounding/separators, both DST overlap
offsets, rejected ambiguous/unknown settings, RFC3339 and foreign methods/units.
These tests compile with this batch; execution of import/schema/SQL/reference,
exact conversion, temporal and canonical/replay contracts remains deferred.

The current shared import mode/format contract replaces the former device-only
enum classes. `VclDocument` retains typed mode and format after grammar admission;
compiler checks receive those types alongside the already normalized spec.
Owner execution/capabilities use the same contract. The atomic bound has one
shared definition, while replacement and chunked budgets remain owner policies.

The console's `nativeImportContract` validates actual capability and import review
responses, saved mapping discriminators and authored column mappings with Zod.
It retains owner capability subsets and row budgets, rejects foreign states or
conversion names, and parses DOM choices without casts. Existing conversion
configuration and technical JSON remain intact. Saved mapping summaries, empty
policies, delimiters, expired review labels and malformed-mapping guidance use
localized keys; translated labels never select modes or serialized values. The two
locale bundles now contain 4,276 messages. Compile/type/i18n/architecture checks
pass; functional import, API, rendering and locale qualification remains deferred.

Import storage now retains `NativeImportReviewState` (PREPARED, REJECTED,
SUCCEEDED, CANCELLED) separately from `NativeImportProgressState` (RUNNING,
PARTIAL, SUCCEEDED, CANCELLED, FAILED). The existing eight-status API contract is
an explicit exhaustive projection from either stored type, rather than a shared
storage vocabulary. Unknown stored values fail integrity admission.

JDBC maps review metadata into immutable `NativeImportSaved` and execution into
`NativeImportProgress`. Canonical document, plan and error strings retain their
original bytes; integrity verification no longer repeatedly reads mutable JSON
metadata. Queue/transition SQL binds typed states and named rank, batch,
initial/revision and committed-row policies while retaining actor/account,
revision, current-state, retry-time and atomic commit fences. Queue fairness stays
one eligible job per account. API progress preserves an explicit null outcome;
backend and Zod guards require root status/outcome to match durable progress.

An independently framed review fixture anchors SHA-256
`f087da36b38503958ff3a4316f5157ad76ceaa6fc58b96bb56095f19938dc4a8`.
New storage/codec/hash and actual H2 queue SQL tests cover malformed/foreign states,
actor binding, canonical-byte edits, fairness, retry time and deferral fences.
They compile with the implementation; actual SQL, hash, replay, recovery and
frontend contract execution remains part of deferred functional qualification.

Orchestration requests now use four typed kinds (TURN, CONFIRMATION, CONTROL,
REQUIREMENTS_ANSWER) through application calls, the store port, requirement edits,
replay and JDBC. Their PENDING/COMPLETED/UNKNOWN lifecycle remains separate from
conversation requests, which also permit FAILED, and from plan/review states.
Journal kind maps exhaustively to the stored user/assistant role. SQL binds typed
states and named sequence/revision/page policies while retaining existing lease,
owner and request fences. Stored schema versions distinguish state-only and graph
execution; unknown versions and inconsistent stored shapes reject admission.

Request hashes retain the original kind-name, colon and original JSON framing;
an independent TURN:{} fixture yields SHA-256
`e4ec006038a6239fc1ee7cc73a65cc864c25f681f78949c96f97778b0dcd3e84`.
The JDBC storage test covers pending/completed replay, changed-kind conflicts,
foreign persisted status, unsupported schema and graph-shape mismatch. Functional
execution remains deferred.

ConversationStore now carries request status through claims, replay, pending
reads and API details. The legacy completion transition accepts only COMPLETED
or FAILED through ConversationCompletion; timeout recovery remains separate.
Receipt reconstruction uses ReviewedPlanStatus and preserves its stable UUID
framing. Journal DTOs retain five kinds, including EXECUTION, and two roles;
inconsistent role/kind pairs and unknown persisted values reject admission.
Eleven SQL statements now bind fifteen typed state/kind/limit parameters,
retaining owner/account, lease and pending-state fences. The legacy title bound
remains 65 characters, separate from the orchestration adapter's 64-character
policy. Page bounds, lookahead, revision steps and empty counts are named.

Resource availability (NONE/AVAILABLE/UNAVAILABLE/EXPIRED) is independent of
request completion. Primary and legacy application callers retain the types;
HTTP error guidance branches on framework status codes while keeping diagnostic
categories separately. The console validates detail selectors and journal
role/kind pairs at actual API reads using conversationProtocol Zod schemas, then
retains those types through conversation state and polling/retry decisions.
Other message fields and the outcome string's multi-domain vocabulary still
need their own full admission audit; selector validation does not prove it.
New API rejection and JDBC corruption/tuple tests join existing replay, restart,
receipt, lease and authorization tests for deferred functional qualification.

Native sharing now retains five access actions (READ/HISTORY/INSERT/UPDATE/DELETE)
and ALL/IDS row scope through policy admission and authorization consumers.
Review states PREPARED/SUCCEEDED/CANCELLED remain separate from grant states
ACTIVE/REVOKED and existing workspace USER/TEAM subjects. Audit/outbox native
access events remain separate from workspace membership audit actions.
Canonical policy actions sort by their wire names, preserving the original bytes
and independently framed policy SHA-256
`b8bfc978280e11ad6c5752cf00d8818136d83e1f9e1319a262ce69d1dda1db57`.

Immutable NativeAccessReviewRow replaces mutable saved-review JSON metadata.
UUID, counter, status and expiry reads are typed, while canonical definition and
result strings retain their original bytes. The review digest still binds the
same actor/account/workspace/grant/schema/generation/data-version/membership and
expiry envelope. An independent fixture anchors SHA-256
`dc44682dd807e926be9a136e522e208057181560936a50b09faecaf1e15e80a5`.
Grant/review/subject selectors and quota/size/revision policies bind as SQL
parameters, including both optional TEAM and USER discovery paths. Source/device
reference guards reuse their owners' lifecycle enums. No account, consent,
association, lease, revision or idempotency fences are removed.

New tests exercise canonical policy ordering/rejection and review byte/actor
integrity. The existing H2/Postgres row contract now includes actual USER/TEAM
prepare/apply/replay/list/discover/describe/revoke and lost-access behavior.
These tests are compiled but execution remains deferred. Related reference-target
and mutation-review contracts still require their own complete admission audit.

The console now owns nativeSharingContract schemas for access action5, row scope2,
review status3 and grant status2, reusing workspace USER/TEAM subjects. Actual
list/prepare/inspect/apply/revoke/discover/describe API calls parse unknown replies.
Authored definitions and reservation keys validate before transport; read/write
field subsets, required READ, insert row scope, duplicate IDs/actions, caps and
receipt coherence are checked without rewriting wire ordering. Route/review/grant
identities are checked where available. Shared description admission retains
restricted field sets and rejects disclosed fields outside the grant. Its scalar,
reference-resource and query-capability vocabularies remain broader independent
contracts awaiting their own full typing audit.

Identifiers use Zod GUID-shape validation with canonical lowercase, preserving
Java owner's supported UUID bit patterns, including version zero. Digests use
Zod SHA-256 validation. Interface state, DOM recipient selection and shared-row
action eligibility retain the owning types. Access action/subject/status labels
use translation maps; Intl.ListFormat formats action lists, and i18next handles
readable-field/selected-row plurals. The TypeScript lib includes ES2021.Intl for
this standard API while the emitted JavaScript target stays ES2020. No dependency
or payload-format changes are introduced. Fourteen English messages and the
corresponding Russian plural forms bring the English catalogue to 4,264 entries.

New actual API tests cover malformed/foreign selections, UUID shape, restricted
scopes, route/receipt mismatches, invalid keys, field caps and unchanged request
ordering. UI tests cover localized saved summaries, row plurals and TEAM/action wire
values under Russian labels. Type/i18n/static checks qualify source consistency;
Vitest, browser rendering and the combined runtime campaign remain deferred.

Row mutation operations now use shared VclMutationOperation (INSERT/UPDATE/DELETE)
through the admitted immutable document, normalized compiler input, owner
validation, shared-permission projection, import/schema-migration generators,
DML decisions and receipt persistence. Access action5 remains distinct, with an
exhaustive owner projection from operation3. Names are emitted explicitly at JSON
and SQL boundaries; canonical documents and hashes retain their previous framing.
The raw internal DML spec admits its operation at that boundary. Key-only import
matches retain their existing internal UPDATE with empty values after public
INSERT validation; public grammar is not relaxed or reapplied to that sealed spec.
Named row/data version steps and the bound head increment retain all CAS fences.
The repeated row outbox event type is named and bound in PostgreSQL CTE and
fallback SQL; its existing wire name is retained.

Independent native mutation fixture hashes anchor INSERT
`e7f1cf17abac3b080f96a45773ccce7e37fc3b74c29e6dc1d4a9c80105766c27`,
UPDATE `79829e7970e0e3c3d33b077188b4e48f4b7328e85b1a96a24fb8be6b8146bbe5`,
and DELETE `09355758a1fe447f9e6b104a805b6fb93cc7e3371646ae30b86a80e31205fdf5`.
Parser/compiler tests cover those wires, snapshot immutability, wrong-document
access and foreign/ordinal selections. The H2/Postgres row contract adds actual
receipt-operation, record/data version and dense delete-history checks. Tests
compile but remain unexecuted in the deferred runtime campaign.

The console retains its own RowMutationOperation3 schema through authoring,
forms, editors and review titles. NativeReviewStatus8 belongs to the shared
collection/row lifecycle and remains separate from access review3 and import8.
All collection/row review transport helpers parse unknown responses for GUID
shape, hashes, revision, expiry, selectors and key/value-pair JSON structure.
Full scalar literal, typed-diff authority and per-workflow tuple/transition
validation remain independent work; accepting a shared lifecycle does not grant
execution eligibility. Canonical GUID/SHA-256 primitive schemas are shared with
access contracts without sharing their domain vocabularies.

Translated review labels and whole row-operation titles replace raw states and
English suffix concatenation. Empty/unavailable literal presentation is localized;
field authoring defaults, schema revision and review-clock cadence are named.
The collection builder accepts only the reservation properties it reads, keeping
synthetic canonical authoring parity independent of unused lifecycle metadata.
Twelve added localized keys bring the current English catalogue to 4,276 messages.
New API and UI tests cover foreign selectors/structures, exact integer text,
localized presentation and inspect-only unknown outcomes; execution is deferred.

JDBC metadata selection now uses Spring Boot DatabaseDriver in twenty-two
classes across shared helpers, identity/device/telemetry/analytics/alert/assistant
services. Nineteen direct vendor predicates plus transaction/clock switches and
Timescale initialization use the library vocabulary. Raw product text remains
only at the metadata/diagnostic boundary. The Timescale initializer selects a
recognized PostgreSQL product rather than matching arbitrary names containing
postgres. The qualified PostgreSQL/H2 profiles and each branch's SQL/failure
policy remain the scope; the library's other enum values do not establish their
runtime support. Fresh owner/execution clocks still reject unsupported drivers.

common-web explicitly declares BOM-managed spring-boot-jdbc for this API; the
platform stays on the existing Spring Boot 4.0.9. Inspection of current consumers
found JDBC/JPA starters already present in all eight production services using
common-web; the gateway uses the identity service only as a test dependency.
The API/class location was checked against the actual 4.0.9 artifact, avoiding
reliance on a different version present in the local cache.

Telemetry insertion names its batch bound (512) and tuple width (9). Latest-result
limit (1) and series cap (1,000) are SQL parameters; device/metric/time fences,
ascending order, exact insert counts and the separate raw uncapped read remain.
Key-state lock timeout uses one two-second Duration across PostgreSQL seconds and
H2 milliseconds, independently of the existing five-second query timeout. The
rendered timeout statements retain their prior values and SQL shape.

Static validation checked all six fixed telemetry query binding lists and the
nine-column batch stride. New H2/Postgres repository scenarios exercise a batch
beyond the chunk boundary, duplicate delivery, latest reads, device isolation and
capped versus raw series. Their minimal SQL fixture does not qualify Timescale
schema migrations or policies. Owner/execution clock tests exercise actual H2
statement time and reject recognized-but-unsupported/unknown drivers before SQL
preparation. Tests compile; runtime SQL, clock, lock and application startup
qualification remains deferred with the larger campaign.

VCL reference types now carry a sealed VclReferenceTarget: Dataset(UUID) or
Resource(VclReferenceResourceKind). The resource vocabulary matches the seven
grammar kinds. Type checking, spatial eligibility, import resolution and native
mutation authorization use these values. Collection creation and migration
dependency checks use typed dataset identities, including canonical UUID casing.
Scalar fields and unbound REF literals still have no target. Shared mutation
access remains restricted to its existing dataset grants and DEVICE/SOURCE
resource checks; source observations admit only SPATIAL_FEATURE references.

The serialized VclType referenceTarget remains the canonical DATASET:<uuid> or
RESOURCE:<kind> string. Document target objects retain their original shape.
Tests cover grammar vocabulary alignment, stored type serialization, canonical
UUID admission and incompatible reference identities; functional execution is
deferred with the combined qualification campaign.

The console uses nativeReferenceContract for the same target and resource
vocabularies. Draft SELF stays outside wire targets. Form selection uses JSON
and Zod admission instead of prefix lengths; registry extraction retains the
advertised subset and order. Resource pickers retain their independent supported
subsets. Resource and field labels and dataset-reference preview text use localized
resources. Collection preview display admission now uses Zod instead of a manual
guard and unchecked cast. Shared description responses validate reference targets
at their actual API boundary. Complete row literal value admission and query/action capability matrices
remain separate qualification work.

Native field metadata now uses nativeFieldContract's eleven kinds and exact
variant schemas at current dataset, shared description and historical-schema
API boundaries. NULL is excluded from field definitions. Reference targets and
required numeric/text/enum metadata follow the published collection grammar;
decimal scale cannot exceed precision, enum choices are unique, and Unicode
bounds count code points. Form authoring and row editors use the typed kinds;
creation choices come from validated registry structure without unchecked casts.

nativeDatasetContract checks route and head/definition identity, field identity
uniqueness, key/index scope and historical ranges. Shared historical projections
may contain no visible fields. Display previews use the closed field-kind
vocabulary while remaining separate from owner/compiler authority. Complete row
literal value admission, query method/action matrices and exact long-version wire
representation remain separate qualification work.

Backend native decisions and generated type codes reuse VclType.Kind. Collection
storage and history use VclStorageMode (NATIVE/EXTERNAL/PROJECTED) and
VclHistoryMode (NONE/REVISIONS). External opaque text keys retain their original
normalization profile in both spec and document inputs. SQL enum-column width
and fractional timestamp precision are named policies; physical SQL type aliases
remain a separate domain. New grammar/admission/normalization/API tests compile;
functional execution remains deferred with the combined campaign.

Native table capabilities retain NativeDatasetAction through owner decisions
and DTO action/reason-map keys. Human-readable unavailable reasons use
DeviceMessages localized bundles. NativeQueryProfile supplies the eleven SQL methods,
six ordered predicate kinds and three equality-only kinds to both metadata and
SQL admission, independently of the complete VCL scalar registry. Unsupported
methods still fail; enum membership alone establishes no runtime qualification.

The console validates action snapshots and complete query profiles with
nativeCapabilityContract at actual API boundaries. Single-field filters have
their own seven-method schema and translated labels. The capability hook
refreshes localized reasons separately on language changes, retaining row drafts
and row pages. Capability/head pins are also checked while enabling controls.
New signed API locale, metadata, API rejection and localized editor/filter tests
compile; functional execution remains deferred.

Native literal admission now uses nativeLiteralContract's exact twelve variants
at query/temporal row and reviewed value-pair boundaries. Positive record versions
remain checked long strings. BigInt bounds do not change the wire representation;
decimal validation counts significant digits and scale without Number coercion.
UTC calendar/fractional precision and interval order are checked at microseconds,
including open and equal endpoints. Point bounds and text/choice code-point limits
are explicit. Cross-field projection/type/unit relations remain independent work.

nativeCellDraft owns the separate three editor modes, boolean selection tokens
and validated outbound cell conversion. Omission remains distinct from explicit
NULL. Declared choice/text/decimal constraints are retained; reference entry may
normalize a valid UUID's case before canonical wire admission. Response metadata
continues to require canonical lowercase GUIDs. A prior reference test incorrectly
expected uppercase response admission; that expectation is corrected without
weakening the shared primitive guard.

Editor accessibility labels, row/deletion captions and typed boolean/duration/
point/interval presentation use localized resources. Point UI bounds/zoom/style and
circle editor revision/radius limits are named. Circle API geometry/dependency
admission remains a separate audit. New boundary/precision/editor tests compile;
runtime, browser and SQL qualification remains deferred.

Circle geometry uses VclCircleGeometryPolicy's shared WGS84/radius bounds, with
owner lifecycle limits in CircleFeaturePolicy and analytical snapshot limits
kept separate. VCL_CIRCLE/1 geometry normalization and digest wires are preserved.
Analytics dependency discovery emits RuleDependencyKind and binds its ACTIVE/
STAGED states and scan bounds as SQL parameters. Its repeatable-read/account/
bundle-integrity fences remain; deployment revision zero is a valid staged state.

nativeCircleContract validates actual circle and dependency APIs. Radius bounds
use BigInt-scaled decimal comparison and review normalization, preserving values
one trillionth of a metre apart at the maximum. Requests reject blank/invalid
coordinates; replies require canonical geometry, GUIDs and digest shapes. Page
continuation, ID/revision pins and dependency tuples are checked. Review commands
and kind/state presentation use typed values and localized resources. UI digest-shape
checks do not verify cryptographic authority. Added canonical digest/bounds,
H2/Postgres discovery, actual API and locale/lost-response tests compile; all
functional execution remains deferred.
