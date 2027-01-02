---
name: voltcanary-backend
description: VoltCanary Java backend workflow for Spring Boot services, Maven modules, REST controllers, internal service boundaries, Kafka consumers/producers, Flyway migrations, shared common modules, and backend tests. Use when Codex modifies or reviews files under backend/ or backend-facing API/event contracts.
---

# VoltCanary Backend

Use local Maven tests independently with isolated containers and random ports. Reserve shared services, migrations and fixed-port checks through the Docker lease. See [parallel development](../../../docs/current/operations/parallel-development.md).

## Before Editing

Use `$voltcanary-openspec` first for non-trivial API, event, database,
security, deployment, ML/analytics, or cross-service behavior changes.

Read the local service shape before editing:

- Parent build: `backend/pom.xml`
- Shared modules: `backend/common/common-events`, `common-web`,
  `common-security`, `common-test`, `common-vcl`, `common-business-contracts`
- Services: `api-gateway`, `identity-service`, `device-service`,
  `ingestion-service`, `simulator-service`, `ai-agent-service`,
  `telemetry-service`, `analytics-service`, `alert-service`, `dashboard-service`
- Contracts: `docs/current/api/*.md`, `docs/current/events/*.md`,
  `docs/current/architecture/02-service-boundaries.md`

## Spring Boot 4 and Spring AI

For AI-first work, follow the
[priority index](../../../openspec/changes/README.md#ai-first-execution-priority).
LangGraph4j core1.9.9 is now integrated through AgentGraphRunner and the single
adapter/langgraph4j implementation; preserve Spring AI exchange, budget and
domain ports rather than adding stock agent/tool executors. New plans pin the
engine/definition in schema2; native checkpoints commit inside the authoritative
plan JSON using existing revision/lease transactions. Legacy schema1 reads and
saved-review execution remain supported. Generation requires an explicit new
plan. The serial emitter stays on the caller thread for trace context.
Registered name consultations use compiled in-turn subgraphs and the same
plan fences, ledger and trace. Keep dispatch authority in the application
and apply G7's own acceptance to independent worker wakeup.
See [implemented boundaries](../../../docs/current/architecture/spring-ai-assistant.md#langgraph4j-core-integration--2026-11-11).
Qualify a different released artifact before changing the pinned version.

The shared platform uses Spring Boot 4 / Spring Cloud 2025.1 and the assistant
uses Spring AI 2. Use modular webmvc/restclient/Flyway/test starters and relocated
Boot 4 test annotations. Let the Boot BOM manage framework, Kafka and Micrometer.
Application Jackson 2 contracts are retained through `spring-boot-jackson2` and
`JacksonRestClients.builder()` for programmatic domain HTTP clients. Spring AI
provider models live in `ai-agent-service/adapter/springai`; never reintroduce
handwritten LLM HTTP transports or implicit retries/tool loops outside the durable
reservation and reviewed execution boundaries. Persisted conversation projections
are the memory source; avoid a second in-memory ChatMemory store. See
[the current runtime](../../../docs/current/architecture/spring-ai-assistant.md).

For non-trivial AI extensions also read the target
[Spring implementation contract](../../../docs/target/ai-assistant-spring-implementation.md)
and its reuse/advisor/AOP matrix before choosing framework hooks. Keep budget,
confirmation, idempotency and semantics explicit; custom CallAdvisors guard the
prepared manifest/existing dispatch reservation, and the narrow observation aspect
adds telemetry only. Wire Boot observation registries into manually built models.
Do not introduce hidden ToolCallingAdvisor/validateSchema retry loops, a second
ChatMemory, or @Async-only durability. Test real proxy/chain behavior (SPR01-SPR15),
not annotation presence. These are target extensions, not existing implementation.

## Architecture Rules

Preserve the hexagonal boundary described in `openspec/project.md` and
`openspec/specs/backend-architecture/spec.md`:

- Keep business decisions in domain/application services.
- Keep controllers, Kafka consumers/producers, repositories, HTTP clients, and
  SDK clients as adapters.
- Do not make domain code depend on controllers, repositories, Kafka, HTTP, or
  external SDKs.
- Keep analytics resilient when ML service is unavailable.
- Preserve maintenance exclusion semantics: `excludeFromAnalytics` affects
  analytics input; `excludeFromMl` is sent to ML as `excludedIntervals`.
- Keep runtime configuration in `config` packages as typed
  `@ConfigurationProperties` or bean wiring. Do not add new generic
  `*ConfigService` or `*SettingsService` classes in `service` packages for
  user-managed policy, preferences, simulator YAML, or model-selection behavior;
  use business names such as policy, preferences, profile, selection, or
  lifecycle use cases.
- Keep application services focused on one use case or closely related
  workflow. When a production `@Service` is already large, has many constructor
  collaborators, or owns validation, defaults, serialization, persistence,
  external I/O, and DTO mapping together, extract focused collaborators before
  adding more behavior.
- Avoid wildcard imports and compressed multi-statement one-line methods in
  production Java code; they make boundary drift harder to review.

## Implementation Notes

Keep a bounded read's published row cap, counter and SQL overflow limit tied to
one owning policy. Bind SQL limits and preserve account/range parameter order;
keep total owner budget separate from query timeout. Use Duration for elapsed
padding and deadlines. Parse protocol components with named groups rather than
fixed substring offsets, retaining the admission grammar and error contract.

Keep FailureRiskBand separate from inference/deterministic risk policies. Carry
FailureRiskDriver records and RiskDriverDirection through HTTP, trace JSON and
read DTOs; require finite numbers and explicit direction instead of Map/string
guesses. String-wire enum creators must reject numeric ordinal input. Preserve
signed contribution metadata, including negative zero, without inferring effects
from the displayed rounded contribution.

Use MlRuntimeModelType for inference preferences/results and family projection;
PredictionModelType separately adds the empty unavailable trace value. Runtime
types are implementations, not algorithm names. Preserve lowercase wire values
and reject arbitrary strings such as gradient_boosted_tree as a model type.

Keep PredictionAvailability, PredictionPath and inference-service status distinct.
MlInferenceStatus and MlInferenceRiskLevel follow the Python inference contract;
PredictionStatus projects inference/availability explicitly and adds SHADOW for
stored traces. Carry enums through the DTO/entity/worker and convert only at wire
or metric boundaries. Reject missing/unknown inference states and wrong-device
replies through the existing unavailable fallback, without new status aliases.
Policy fallback reasons are a narrower domain than prediction fallback reasons;
project them explicitly. Preserve empty no-fallback wires through
PredictionFallbackReasonConverter and JSON wire values, rather than persisting
the enum name NONE. Reject unsupported stored codes and validate real API replies.

Bind closed ML lifecycle query values with MlLifecycleFilterConverter and carry
MlLifecycleFilter through application services. Keep dataset latest-version,
training failure/cancellation, model rejection and disabled-policy selection
semantics separate in the owning filter methods. Reject unknown query values
before service calls; do not add String overloads or silent default branches.

Carry source mapping types as VclSourceFieldType through preview and AI consumers.
Keep source mapping methods separate from the wider import conversion set; shared
boolean token spelling belongs to VclBooleanTokens. Compare raw persisted field
types with TelemetryFieldType wire values at the boundary. Reuse the reviewed
mapping configuration key and name profile shape/duration limits. Preserve exact
token matching, digest bytes, snapshot fences and existing validation errors.

VCL uses common-vcl for strict grammar, types, registry and checked scalar/graph
IR, with pure scalar execution in analytics-service's `vcl` package. See
[the current boundary](../../../docs/current/architecture/vcl-compiler-front-end.md).
Keep owner authorization/snapshots outside the pure kernels and preserve numeric
AST v1. Grammar membership does not establish spatial/runtime readiness.
Pure VclWindowPlan projects compiled window_aggregate declarations into exact
bounded elapsed/calendar assignments and pins timezone rules for replay. Keep
aggregation, completeness/watermarks and durable state/effects outside that
assignment kernel; its existence does not qualify a temporal runtime.
VclIntervalUnionKernel separately computes exact union/exclusion arithmetic on a
bounded supplied batch. Preserve UNKNOWN/open/null eligibility and scope/version
fences. Its known duration (including empty-batch zero) is not a completeness or
negative-evidence acknowledgement. Do not infer grouping, deduplication, reference
cutoffs, state/correction persistence or effect authority from pure arithmetic.
VclWindowAggregateKernel projects shared compiled graph IR into pure bounded
COUNT/SUM/MIN/MAX/AVG reduction plans. Preserve the canonical rule decimal policy,
types/units, exact window membership and empty/null/unknown distinctions. These
batch results do not authorize ON_CLOSE/LOWER_BOUND_PROVEN emissions or establish
coverage/finalization, durable grouping/corrections or effect admission.
VclDurationWitnessKernel shares pure observed_within/sustained batch arithmetic:
zero duration requires an actual eligible TRUE witness, positive duration needs
actual endpoints and an explicit pinned bounded hold. Preserve full partition,
scope/plan and unknown/gap/error fences; no extrapolation or absence proof. Owner
coverage/session-occurrence routing and durable evaluator/effect gates stay separate.
VclTimingPlan supplies pure root timing arithmetic only: exact skew quarantine,
minimum qualified supplied progress minus root lateness once, UNKNOWN required
progress and independent idle expiration. It qualifies no actual progress owner
or input generation; idle time never proves an exit/absence. Persisted monotone
watermarks, coverage/reference completeness and effect gates remain separate.
KeyedStateStore/JdbcKeyedStateStore (V035) provide isolated bounded state/inbox
infrastructure, not an activated evaluator. Preserve full key tuple/hash checks,
immutable registration/execution pins, database-clock lease fences, bounded SQL/
lock waits and atomic CAS/state/input receipts. Exact replay after lost ACK or
lease expiry is metadata only. Timers/derived/rekey/outbox and actual owner/grant/
generation/coverage admission must share the eventual fenced runtime boundary;
do not expose this infrastructure as execution authority.
V036 adds atomic complete timer schedules, restored with key acquisition, plus
bounded account-scoped due discovery. TIMER/OBSERVATION inbox namespaces are
separate. Consume only the current scheduled state revision and exact saved timer
digest after fresh database due/lease/CAS checks. Timer discovery is not a lease,
owner authority, observed exit or finalization; no active scheduler exists yet.
V037 adds immutable bounded output/owning-receipt ACK metadata to the same keyed
state/timer/inbox commit. Preserve full rekey account/rule/epoch fences, exact
output reuse/conflicts, retained dedup budgets and post-SQL fresh lease checks.
V038 adds atomic local REKEY consumption into a supplied target transition and
source ACK, with full identity/pin fences, ordered dual-key locks and verified
immutable local receipts. Both leases must survive the final SQL; retained
target inbox budgets include rekeys. No autonomous evaluator/derived/rekey worker
or external sender exists; supplied external receipt hashes
cannot replace actual owner receipt verification, grant/generation/coverage
admission or alert/notification authority.
V039 adds integrity-checked input/output-set receipts without backfilling legacy
rows. DurableDurationWitness integrates the shared kernel with a128-sample/64KiB
single-witness keyed profile and immutable result intents. Preserve original-result
replay after corrections/lost ACK, lookup/acquire races, rule/partition/window pins
and explicit failure for unbound legacy receipts. No autonomous graph worker,
actual owner/generation/coverage admission or derived/alert effect is qualified.
The scalar registry fingerprint includes VclScalarContracts. Spatial evaluation
uses versioned WGS84/circle snapshots plus fresh owner authorization. Bundle
preparation/storage live in the same focused module, with JDBC in `vcl/adapter`;
test attestations do not replace real configurable owner adapters. The stored
OWNER_VALIDATED_IR envelope is not a rule activation grant.
device-service's `configurable` module owns native collection
schema/review/provision/describe, reviewed single-row CAS/history capture, bounded
LIVE seek queries and the real SQL-backed metadata adapter.
See [its implemented API](../../../docs/current/api/configurable-native-data.md).
AI native-table authoring is default-off in `nativeops`, using the existing
primary pipeline and PlanStore. Preserve reserved IDs, owner-bounded review TTL,
exact receipt/schema readback and GET-only expired UNKNOWN recovery. Controlled
transport/preparation tests do not qualify model quality or compound workflows.
The LIVE profile advertises explicit pushdown/order restrictions; historyReady
stays false until historical reads exist. Bounded atomic imports and reviewed
native generation replacement now use the same owner module. Route native SQL
through NativeSqlLayout(NativeDataset), using the refreshed physical pointer
and generation journal; schema-only layouts identify initial provisioning, not
the current table after replacement. Keep shadow DDL outside active-data
transactions, verify exact READY contents/history and preserve the shared
account/head fence for cutover, receipt and outbox. Retired generations and sealed
snapshots remain retained. Full import/migration/sharing/retention/performance
and UI/AI gates remain open. Provisioning must never recreate
a missing READY table as an empty dataset.

The same module journals immutable source binding schemas during ordinary source
writes, even with Kafka publication disabled. Signed `/data/source-bindings/{id}`
reads never backfill or repair metadata. `legacy-source-schema-1` exposes retained
Boolean/text fields and explicit numeric mapping gaps; it has no input generation,
coverage proof or RULE readiness. SourceBindingSnapshots and shared transport/codec
checks preserve that boundary. Metadata snapshots cannot replace actual capture,
grant, evidence-policy and bundle owner validation.

alert-service's `configurable` module owns RULE identity reservations and their
SQL key/quota/expiry fences. Fresh account authority is mandatory even with the
legacy authorization toggle disabled; the local account fence is not authority.
Reserved rule/output/receipt IDs do not create grants or activate rules. Use the
existing owner control protocol for subsequent reviewed grant/effect lifecycle.

Alert-service reviewed grants use `source-native-fields-grant-1`, exact signed
source/native field pins and the original RULE reservation lease. Keep durable
APPLYING before grant effects and atomic effect/receipt commits. Reconcile must
not dispatch; completed create receipts do not become current grant state.
Subtractive owner revocation survives account/source loss, with atomic epoch and
receipt updates. Use a fresh database clock after locks (not PostgreSQL transaction
CURRENT_TIMESTAMP). Permission metadata does not qualify capture/runtime or the
unfinished atomic alert/effect admission boundary; no delivery channels are granted.

Reviewed `private-reference-evidence-1` policy metadata uses the same local grant
fence, with exact epoch/scope and bounded retention/reference limits. Keep policy
creation/receipt atomic after durable APPLYING. Same-key reservation replay is
owned metadata, including after grant expiry/revoke; it never renews usability.
GET policy refreshes actual grant/source owners and checks local epoch again after
remote I/O. Compiler policy pins require the separately authenticated grant
snapshot. Metadata does not implement evidence storage, retention cleanup or
autonomous alert/effect admission.

Telemetry `observation/` owns the opt-in accepted Boolean/TEXT event journal.
Schema pins come from source-owned `source.binding-schema.v1` envelope publication,
not incoming metrics. Preserve exact event replay/conflict, same-timestamp facts,
pending exact-schema recovery and atomic journal/checkpoint/outbox commits. Raw
capture failures must hold delivery; device deletion uses the existing local fence.
Keep upstream coverage UNKNOWN and capture/RULE readiness false until their actual
contracts are qualified. This journal is not a temporal evaluator or complete
upstream transition feed; legacy numeric AST behavior remains separate.

V019/profile2 binds new accepted facts to a real persisted input generation and
explicit checkpoint/time cutover; legacy facts/receipts remain generation-less.
Assign generation only inside the actual first observation transaction, never
from schema identity or reads. Internal observation readiness is a mandatory-token
consistent SQL read. Signed source capture describe renews actual source/account
scope after its RPC; the base source describe stays independent of telemetry.
Compiler capture snapshots preserve cutover and a captured head, allow head
progress and reject rollback/retargeting/generation drift. Journal readiness does
not authorize temporal evaluation, negative evidence or sealed snapshot reads.

V020 stores canonical-payload checksums only for newly accepted observations;
replay/reads never backfill legacy facts. Bounded observation pages use exact
schema/generation/checkpoint cuts and fail on gaps, checksum absence/corruption or
schema drift instead of filtering rows. Signed source owner reads renew authority
before and after telemetry I/O. Analytics pins the original head, checks actual
schema fields and preserves UNKNOWN/UNQUALIFIED/false quality flags. Local prefix
continuity is not upstream coverage, a sealed snapshot or runtime admission.

Assistant observability uses the shared `AssistantTraceRecorder`/`AssistantTraces`
port and request-local `AssistantTrace` spans. Keep required starts/outcomes before
further side effects, preserve receipt-based recovery, and never retry a mutation
because a diagnostic write failed. Capture only bounded observable artifacts;
exclude credentials, headers, raw upstream bodies and private reasoning. New
verification/recovery stages reuse this recorder rather than creating another store.

Public endpoints usually live in `controller` packages; internal endpoints use
`/internal/*`. Java services expose `GET /actuator/health` and
`GET /internal/ping`.

For database changes, add Flyway migrations under the owning service's
`src/main/resources/db/migration` directory and update OpenSpec/docs when the
schema or retention semantics change.

Telemetry keeps portable migrations in `db/migration` and database-specific SQL
in `db/vendor/{vendor}` (PostgreSQL/Timescale and H2), both configured in Flyway.
Use the vendor location for PostgreSQL-only covering/partial indexes and retain
H2 compatibility; verify migrations in both environments.

For Kafka changes, update the owning common event type and `docs/current/events/*.md`
with topic names, versions, and compatibility expectations.

## Domain Values and Numeric Policy

Mandatory preflight and completion gate: apply the repository's
[domain values and constants rules](../../../AGENTS.md#mandatory-domain-values-and-constants)
to new files as well as edits, including helpers, adapters and tests. Find the
owning enum before writing a closed-set field or branch; define it first when
absent. A `String` constant, `Set<String>` or cast does not replace an enum.
Extract meaningful textual tokens and numeric policy values into named constants
or typed configuration; localized presentation stays in message resources.
Inspect the diff AND new/untracked files with `rg` before declaring completion.
Do not ship new violations with a TODO for later cleanup. Literal wire fixtures
remain valid for independent serialization and rejection assertions.

When writing or changing code, replace the legacy stringly typed style in the
changed flow; do not copy it into new code. Closed states, roles, modes, kinds,
and outcomes use the owning Java enum. A const-object alternative applies to
TypeScript contracts, not Java domain values.
Reuse existing definitions. Never add a global enum combining unrelated domains,
compare `"RUNNING".equals(entity.getStatus())`, call `.name()` to compare an enum
to a literal, or bypass the type with casts. Carry the type through entities,
records/DTOs, repositories and application decisions; parse/validate once at
external boundaries. Keep existing serialized and database values explicit.

Platform authentication uses `common-security.UserRole` (`USER`, `ADMIN`,
`SUPPORT`) from JWT issuance through verified claims and human principals. Do not
create another service-local platform-role enum or accept workspace `OWNER` as
a user token role. Workspace membership and worker actor roles have separate
contracts; use an exhaustive typed projection when an application must represent
both human and worker actors. Serialize names only at JWT/header/JSON boundaries.
Keep JSON-specific validation in the owning transport adapter when the shared
security module has no Jackson dependency.
Workspace membership uses `common-security.WorkspaceRole` (`OWNER`, `MANAGER`,
`MEMBER`) through owner DTOs and authority ports. Use `canManage()` for its
management permission and strict transport decoding for membership snapshots;
never infer resource grants from a workspace role.
Explicit resource capabilities use `common-security.ResourceAction` through
ports and authorization decisions. Preserve dotted lowercase wire/database
values with `wireValue()` at adapters; do not compare Java enum names with
transport strings or merge dashboard-sharing capabilities and AI skill IDs into
this vocabulary. Use strict JSON/query decoding and keep the security module
free of transport dependencies.

Dashboard sharing uses its own `DashboardCapability` vocabulary, while
`DashboardPermission` projects lowercase view permissions including owner-only
`delete` and lifecycle `restore`. Keep these additional view actions outside
sharing grant inputs; permission collections and authorization callers retain
types instead of repeatedly lowercasing names or checking raw labels.
 Gateway authorization must use its
verified claims, not an unverified role header. Invalid-role tests must sign raw
claims through a test fixture rather than weaken the production issuer type.

For polymorphic assistant protocol bindings, keep the canonical discriminator
as `BindingKind` and enforce its match to the sealed record variant. Planner
`resource_refs` is a projection shape, not an executable canonical binding.
Planner decisions use `PlannerDecision`; neither enum replaces registered schema
validation, resource/provenance checks or budget-owned model correction.

Routing profiles/selections use `ModelCallPhase`. The budget ledger uses the
separate `ModelAttemptPhase`, including internal `EMBEDDING`; map calls with
`fromModelCall` instead of string/ordinal conversions or expanding route phases.
Keep persisted phase names and typed qualification-tuple equality intact.

Model proposal exchanges use `ModelOutputMode`; ledger candidates use
`ModelAttemptOutputMode`, including internal EMBEDDING. Preserve the candidate
JSON shape with `ReservedCandidate` and explicit projections rather than adding
embedding to canonical route formats or relabeling its output. Routing and
unknown-price decisions use their owning policy enums; configured provider
response-format strings remain a separate adapter contract.

Internal reservation codes use `ModelRouteReason`, `RequestSizePrecision` and
`ModelAttemptPurpose`. Do not apply the internal reason enum to canonical
`routeReason` explanation text merely because the field names resemble each
other. Preserve stable enum-name inputs to embedding reservation hashes.

Reviewed resource references and confirmed resource outputs use
`PlanningResourceKind`, including its lowercase and hyphenated wire values.
Carry it through selection, compilation, access revalidation and JDBC reads;
bind `wireValue()` at JDBC writes. Keep canonical binding/choice discriminators
and extensible field/metric identifiers separate. Enum membership establishes
neither current access nor review freshness: preserve owner reads, descriptor
settings checks, source ownership and native review identity/digest fences.

Dashboard evidence carries owner `DeviceStatus`, shared
`DashboardFreshnessPolicy` and `DashboardCadenceSource` separately. Pure shared
enums keep transport annotations in common-web/DTO adapters; cadence provenance
retains its lowercase wire values. Reuse `MeasurementFreshness` for measurement
age thresholds and states. Registration, connectivity, owner interval provenance
and widget threshold provenance are independent; never map them to one status.

Dashboard query columns use `MatrixColumn`; widget manifests retain
`WidgetEvidenceKind` and `ManifestTimeBasis`, while resolved frames independently
retain `ComparisonIntervalBasis`. Keep these types through preparation and owner
request normalization. Preserve wire labels, manifest-specific row/series bounds,
calendar timezone behavior and comparison interval provenance. Widget IDs remain
extensible registry keys; recognize source-bound position variants through
`PositionWidgetKind` without rejecting unrelated registered widgets. Metric and
vehicle field identifiers remain open strings validated by their named grammar.

Owned widget settings retain `WidgetSettingType` and `WidgetSettingSection`
through descriptor construction, JSON schema generation and validation. Require
both discriminators; use exhaustive enum switches for value shapes. Section and
control type are closed contracts, while display groups/labels and extension
setting keys remain text. Preserve false, null/reset and historical-extension
semantics rather than deriving them from displayed labels.

Owned setting labels/groups/choices use `WidgetCatalogText` and the invariant
`widget-catalog-text.properties` bundle. Emit explicit `labelKey`/`groupKey`
metadata for UI translation. Keep fallback English and settings-schema prose
independent of request locale; never call locale-sensitive translation while
building model or review contracts. AI model projections omit UI translation
keys from copied setting contracts but preserve full owner metadata for access
revalidation. Update matching frontend keys in every language together; i18n checks enforce
catalogue fallback parity. Extension labels without known keys remain text.

Keep shared `WidgetDataKind` (four descriptor kinds) distinct from
`DashboardDataFamily` (three selectable families); use the exhaustive
`widgetKind()` projection. Operator text never becomes a data choice. Keep
`CapabilityPeriod`, `CapabilityPurpose` and `CapabilityReadiness` through request
binding, selection and view creation. Common-web owns strict JSON readers for
pure shared enums. Serialize enum names explicitly in existing identity/hash
inputs, and qualify an independent pre-refactor identity anchor. Enum admission
does not prove observed/current/history data or authorize a source.

Position owner responses use shared `PositionFreshness` (FRESH/STALE/NO_DATA).
Dashboard capability metadata separately uses `CapabilitySourceFreshness`, which
adds adapter UNKNOWN and projects known owner states explicitly. Observation
state and history evidence remain separate enums; UNKNOWN history never proves
that recorded history exists or is empty. Reject malformed source-state JSON
rather than treating arrays/objects as missing evidence. `PositionReadPolicy`
owns age/window/row budgets and the extra history truncation probe; bind its
limits in SQL and preserve the existing time interval and ascending output.

Source telemetry policies and owner field reads use `TelemetryFieldType` with
seven lowercase wire values. Keep its type through policy validation, source
normalization, retention guards and binding projections. Raw configured-field
maps admit textual wire values only; emit `wireValue()` rather than enum objects
into those maps. `ConfiguredFields` validates values with an exhaustive enum
switch. Reuse `TelemetryFieldConstraints` for source/value limits and grammars.
Exact decimals remain canonical strings; do not convert them to floating point.

Keep the dashboard's three-value `VehicleFieldValueType` separate from its
five-value `CapabilityValueType`. Explicit projections reject owner types the
vehicle capability path cannot support; membership in the seven-value owner
contract does not imply widget or VCL readiness. Serialize wire values explicitly
in choice identities. Existing record-based snapshot inputs depend on lowercase
type rendering; preserve and qualify those bytes when introducing enums.

Source-binding publication, capture projection and journal field validation use
`VclSourceFieldType` for their six admitted VCL types and `VclSourceMappingGap`
for the two explicit conversion gaps. The full VCL kind registry is broader;
never admit another kind through a default-to-TEXT branch. Projection of legacy
NUMBER metadata to DECIMAL does not make that field ready: preserve the exact
conversion gap. Keep `VclObservationKnowledge` distinct from coverage/readiness.
Raw schemas and observations retain explicit wire names; validate before enum
parsing and preserve the existing canonical bytes, digest and source/generation
fences. Observation page text bounds count Unicode code points; source field
text bounds count UTF-16 units. Do not silently merge those validation units.

Telemetry receipt SQL uses `ObservationInputStatus`, independently of capture
outcomes and journal-readiness states. Map stored receipts into typed records
and bind enum names in capture, recovery and readiness queries. Carry
`ObservationFailureCode` on `ObservationCaptureUnavailable`; controllers and
recovery logs use `code()`, never branch on exception messages. Preserve held
delivery, sanitized owner responses and pending/replay atomicity.

Journal readiness retains `VclJournalState` through owner responses, source
capture wrappers and actual codecs. Pagination uses its independent
`VclObservationTruncationReason`; a completed page has no reason. Keep the
state/ready flag, generation identity, checkpoint progress and conservative
evidence guards together; enum membership alone does not prove readiness.
Do not reuse receipt ACCEPTED/PENDING for journal state or page truncation.
`VclObservationRead` owns page/request bounds; `SourceBindingSchemaPin` owns
shared source-id/revision bounds. Checkpoints retain canonical decimal strings
over the full nonnegative signed-long range, not floating-point JSON numbers.

Source coverage uses `VclSourceCoverageStatus` separately from conservative
journal metadata. The owner emits `VclSourceCoverageReason` (five reasons);
`VclCaptureCoverageReason` adds the reader's captured-cut restriction. Use the
exhaustive `fromOwner` projection and reject reader-only reasons at the actual
owner codec. Keep UNKNOWN reason-bearing and COVERED reason-free. Enum admission
does not replace generation, gap, contradiction, interval or accepted-time checks.

Coverage proof/evidence time basis uses nullable `VclSourceEventTimeBasis`:
absence remains unsigned evidence, not source-event-time qualification. Bind
explicit names in JDBC and JSON/hash inputs; never pass enum objects to SQL or
implicitly stringify them inside canonical digests. Preserve part order and
the composite-ID namespace. `VclSourceCoverage` owns single-proof interval and
composite part bounds; owner storage/search/probe quotas remain separately named.

Journal and preview metadata retain `VclJournalCoverage.UNKNOWN` and
`VclJournalTimeProvenance.UNQUALIFIED`. Keep these restricted profiles separate
from `VclSourceCoverageStatus.COVERED` and source event-time proof basis. Carry
the types through readiness, pages, position progress and diagnostic previews;
emit explicit names in raw observation/capability JSON. Required markers and
strict readers must reject proof values, ordinals and missing metadata. A
contiguous producer sequence does not supply source completeness or event-time
qualification. Preserve canonical observation bytes and false readiness flags.

Signed worker requests retain `VclWorkerOperation` across scope construction,
JWT claim parsing, callers and owner verification. The fourteen-operation
contract includes source/dataset reads, grants/policies, circles and window-alert
effects/receipts/settlements. `VclWorkerRequestMethod` independently admits GET
and POST; use it in request-digest framing. Parse claims once with strict enum
lookup, serialize explicit names into signed data, and keep common-security free
of Jackson/Spring annotations. Reuse the assertion header and lifetime policy;
request deadlines remain a separate named policy even when durations coincide.
Operation membership does not replace audience, method/path/body binding,
target/actor/deployment/grant scope or fresh owner authority checks. Keep narrow
as-of and alert route choices typed and mapped explicitly to signed operations;
never dispatch with an unknown string suffix falling through to an effect.

For bounded owner HTTP clients, retain `OwnerReadFailureCode` in exceptions and `OwnerRevisionKind` in
revision dispatch. Use Spring `HttpMethod`/`HttpStatus` and declarative response
policies rather than numeric status chains or concatenated error names. Unknown
HTTP statuses must retain the operation's sanitized fallback. Preserve distinct
user/worker, readiness/evidence and account authentication mappings; equal HTTP
codes do not imply equal domain outcomes. Convert typed failure names only at
an external adapter boundary and audit catch/recovery consumers for string/enum
comparisons that still compile. Request and response byte budgets are separate
policies even when their values coincide.

Scalar expressions use
`VclExpressionOperation` (CONST/FIELD/CALL) and `VclScalarMethod` (21 calls).
Carry the scalar method through registry maps, type inference, scalar IR,
evaluation and native SQL pushdown. A CALL has a method; constants and fields
must not be represented by fake scalar-method strings. Preserve lowercase
`wireValue()` in registry descriptors/capabilities and sort by that value.
Keep expression depth/node limits named in the type checker. Native SQL retains
its supported subset and never gains pushdown merely from enum membership.
Use `VclDurationUnit` for exact us/ms/s/min/h factors in scalar duration calls
and native imports; general physical-unit registry IDs and import conversion
methods remain separate domains. Preserve exact decimal multiplication and
single existing rounding points, UNKNOWN propagation and failure precedence.

Import conversions independently
use `VclImportConversionMethod` for the nine declared transformations, including
identity and reference resolution. Carry its enum through validation, execution
and reference discovery; do not reuse scalar methods because convert_unit happens
to share a spelling. Use `VclImportEmptyValue`, `VclImportRounding`,
`VclImportDecimalSeparator`, `VclImportInstantFormat` and `VclImportDstPolicy` for
their separate closed policies. Unknown values must not select preserve-empty,
HALF_EVEN, local timestamp parsing or an earlier offset as an implicit default.
Keep RFC3339's optional local-time metadata optional; local timestamps still
require actual timezone and overlap/gap checks. Map rounding explicitly to the
JDK RoundingMode and preserve exact decimal/time behavior and failure codes.
Boolean token sets stay exact, disjoint and bounded by named code-point policies.

Graph IR uses `VclGraphMethod` for the twelve graph operators and
`VclGraphOutputKind` for the six port outputs. Keep scalar methods and import
conversions separate. Carry graph types through `VclCompilation.Node`, registry
descriptors/maps, kernel dispatch, evaluator profile sets and execution
`operatorVersions` keys. Parse persisted/authored JSON at its boundary; never
leave string `contains`/set equality after mapping `Node::method`. Graph method
wire names are lowercase and use `wireValue()`/Jackson value and key mappings,
not Java enum names. Sort capability entries by the explicit wire value to
preserve ordering. Keep canonical graph/bundle JSON and operator-version map
keys stable; verify independent wire hashes and actual strict node/map decoding.
Enum membership does not establish owner authority or runtime readiness.

Native queries use
`VclQueryReadMode` for LIVE/SNAPSHOT requests; response consistency separately
uses `VclQueryConsistency`, which also admits HISTORY. Keep query completeness
and page reasons typed through `NativeQueryPage`. UNKNOWN live drift is not a
partial page or completed historical read. Exact-one snapshot results use
`VclAsOfStatus`/`VclAsOfReason` with guarded row/reason tuples, independently of
telemetry observation knowledge. Lookup graph temporal mode is
`VclLookupTemporalMode`; reject unknown modes rather than falling back to point
reads. Preserve explicit enum names in raw JSON, canonical documents and hashes.
`VclAsOfProfile` owns key/segment/time-precision wire bounds; owner SQL timeouts,
probe rows, row-byte budgets and compilation-cache policies remain separately
named. Carry string-oracle tests through explicit wire projections when changing
response fields to enums, including benchmark and history fixtures.

When replacing a workflow string with an enum, include valid intermediate states
exposed by pending snapshots, not only terminal receipts. Keep action, reviewed
plan and orchestration states distinct. Bind enum values into SQL transitions;
do not leave a second collection of raw status literals inside query strings.

Audit all consumers when changing a state type: `String.equals(enum)` and
`Set<String>.contains(enum)` still compile but always reject the value. Check
context loaders, reconciliation, replay and tests as well as the direct writer.
Verify that JSON rejects numeric enum ordinals and unknown names; use strict
Jackson configuration or a string creator backed by `Enum.valueOf`.
If an existing DTO projects multiple workflow kinds, define its finite transport
union and map the owning enums exhaustively. Do not broaden a domain enum to
absorb another workflow or round-trip through a string inside application logic.
Keep query selections distinct from stored states: an `ALL` filter belongs to a
filter type, not to the entity lifecycle enum. Carry that filter through the
controller, application port and repository; use Spring conversion at the HTTP
boundary and bind the selected domain state into SQL. Verify default filters,
invalid names/ordinals, owner scope and pagination through the actual endpoint.
Converter unit tests alone do not establish rejection: Spring binding can fall
back to another conversion path after a converter fails. Qualify the real binder.
When a command accepts only terminal outcomes, give that parameter an outcome
type instead of accepting every lifecycle state and rejecting a string list at
runtime. Keep diagnostic trace states distinct from durable execution states.
When a failure determines an outcome, carry a typed failure code in the owning
exception/result. Never derive a status from `Exception.getMessage()` or compare
diagnostic prose; messages are presentation, not a domain contract.
Keep `common-business-contracts` infrastructure independent: no Jackson, Spring
or adapter annotations. Validate a shared enum's textual wire value in its
transport adapter before `Enum.valueOf`, or configure its actual decoder with
strict enum handling such as `FAIL_ON_NUMBERS_FOR_ENUMS`. Test numeric, coerced
scalar and unknown inputs at the actual HTTP boundary; default-mapper tests alone
do not qualify the configured reader. A shared lifecycle vocabulary does not replace each
operation's database constraints or transition guards.
Map persisted lifecycle metadata to typed immutable records at the JDBC boundary;
avoid passing a mutable JSON object between business decisions and repeatedly
reading states, UUIDs and counters with `path(...).asText()`. Keep canonical
payload bytes and hash-envelope fields unchanged during this refactor, and verify
an independent golden digest plus replay behavior.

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

Import persistence separates `NativeImportReviewState` (four stored review
states), `NativeImportProgressState` (five durable execution states) and the
eight-value `NativeImportStatus` API union. Use exhaustive `toStatus()` projections;
never round-trip through names or broaden a stored subset to the API union.
JDBC maps saved rows to `NativeImportSaved` and progress to `NativeImportProgress`.
Keep canonical document/plan/error strings intact for integrity and replay.
Bind state names and named revision/rank/batch policies in SQL, preserving every
account/actor/revision/status fence and parameter position. The public progress
shape keeps an explicit null outcome; response status/outcome must match durable
progress. Run queue due/fairness/CAS, decoder/hash and full H2/Postgres import
qualification after the implementation batch.

Use shared `VclImportMode`/`VclImportFormat` in import compiler and owner paths;
do not recreate service-local aliases. `VclDocument` retains the selections after
grammar validation. Pass these types alongside the normalized spec in compiler
checks; substituting raw document JSON would lose canonical normalization.
`VclImportProfile.MAX_ATOMIC_ROWS` is shared language/owner admission policy;
`NativeImportLimits.maxRows(mode)` independently selects replacement/chunk
budgets. Capability values serialize with the same enum names and order.

Keep orchestration request kinds and their three-state lifecycle separate from
conversation request status (which also includes FAILED), plan status and review
status. Carry the owning type through store ports, requirement edits, replay and
SQL bindings; use enum names only at persistence and digest framing boundaries.
Journal message kind determines its stored user/assistant role. Preserve original
request digest framing, stable message namespaces, leases and revision fences.
Stored plan schema versions select state-only versus graph execution independently
of optimistic plan revisions. Qualify actual JDBC replay, completion, corruption
and graph-shape rejection after the implementation batch.

Conversation history keeps request status4, journal kind5/role2, review status9
and resource availability4 as distinct domains. Legacy planning completion accepts
only COMPLETED/FAILED through ConversationCompletion; interruption is a separate
reconciliation transition. Bind the owning enum in SQL and retain digest/receipt
UUID framing and idempotent reconciliation. Validate journal role against kind
when admitting stored rows. Do not branch on formatted HTTP diagnostic strings;
use HttpStatusCode comparisons and preserve diagnostics separately.

Native sharing keeps NativeAccessAction5 and NativeRowScopeMode2 separate
from review status3, grant status2 and workspace ResourceSubjectKind2. Retain
these through actual policy admission, history and mutation checks, stored rows
and SQL. Sort serialized action names alphabetically; enum ordinal sorting would
change canonical policies and grant hashes. Keep each grant's field/row scope
coherent and never cross-multiply multiple grants. Saved NativeAccessReviewRow
retains original canonical strings and actor/schema/generation/membership/expiry
pins; verify them before admitting shared reads. SQL selector changes must retain
all placeholder positions, including optional TEAM discovery clauses. Qualify
actual H2/Postgres prepare/apply/replay/discover/describe/revoke and authority
loss, plus independent policy/review hash fixtures after the implementation batch.

Use grammar-owned VclMutationOperation3 across VclDocument, normalized compiler
checks, owner validation, shared access projection and receipt SQL. It is distinct
from access action5 and import mode4. VclDocument retains the selection after
admission; do not repeatedly read operation strings in business decisions.
Internal key-only upserts deliberately validate as INSERT and then apply the
owner-resolved matched version as UPDATE with empty values. Preserve that sealed
batch transition without weakening the public UPDATE grammar or revalidating the
internal spec as a public document. Keep exact operation names/canonical hashes,
row version/tombstone semantics and one dataset-head increment per mutation/batch.
Bind the named head version step while retaining account/generation/version/status
CAS fences; qualify all three actual SQL operations, history and import replay.

Use Spring Boot DatabaseDriver.fromProductName at JDBC metadata boundaries;
retain its enum through SQL selection instead of comparing vendor strings or
using substring detection. The common-web module explicitly depends on the
BOM-managed spring-boot-jdbc artifact. All current production common-web
consumers already own a JDBC/JPA starter; do not introduce JDBC auto-configuration
into unrelated consumers while adding a helper dependency. Qualified profiles
remain PostgreSQL and H2. Preserve each owner's existing fallback/failure policy;
lease/execution clocks reject other drivers rather than using another clock.
Keep lock timeout Duration separate from query timeout and express each SQL
vendor's units explicitly. Name telemetry batch width/cap and result limits;
retain exact affected counts, idempotency, row ordering and raw uncapped reads.
Qualify actual H2/Postgres SQL branches and fresh statement clocks in the
combined functional campaign; enum selection or compilation is not SQL proof.

Keep executable source and comments in English. Localized presentation belongs
in the owning service's typed message enum and UTF-8 message bundles, using
`LocalizedMessages`. Recognition patterns and model examples are invariant
resources, independent of request locale. Multilingual test data belongs in
properties fixtures, read through common-test's `LanguageFixtures`. Never compare
translated labels to make domain or lifecycle decisions. See
`docs/current/architecture/localization-and-domain-values.md`.

Carry VclReferenceTarget through reference type checks and owner authorization;
do not reconstruct DATASET/RESOURCE strings or treat an unknown target as a
resource. Its resource enum covers all seven grammar kinds; each owner's shared
access and source-observation subsets remain independent eligibility checks.
Preserve the canonical string type key when serializing VclType, and retain
unbound REF literals and fields without targets. Grammar membership grants no
resource authority.

Use the existing VclType.Kind for native field/literal decisions and emitted
type codes. SQL BOOLEAN/NUMERIC and database metadata aliases are a distinct
physical schema vocabulary, not VCL kinds. Use VclStorageMode and VclHistoryMode
for collection storage/history decisions. Optional projection checks may match
absent unrelated paths as false; mandatory target mode admission must fail
closed. Preserve external opaque text keys during normalization of both full
documents and standalone specs. Name timestamp precision and enum-column width
without changing generated SQL.

NativeRowCodec uses VclType.Kind for explicit NULL decisions and emitted type
codes. Preserve scalar versus point/interval SQL null width, exact long/decimal
strings, dimensionless-unit omission and the NATIVE_KEY/1 tuple identity.

Keep VclCircleGeometryPolicy bounds separate from CircleFeaturePolicy lifecycle
quotas and analytical snapshot cardinality. Normalize radius with BigDecimal;
preserve the VCL_CIRCLE/1 digest and signed-zero normalization. Format protocol
regex limits with Locale.ROOT. RuleDependencyKind2 describes compiled analytics
dependencies; discovery admits raw deployment ACTIVE/STAGED only. Bind scan
states and byte/row limits, preserving repeatable-read/account scope and integrity
checks. Deployment revision zero is valid for STAGED and is not a row version.

NativeDatasetAction owns table operation availability independently of sharing
actions and row mutation operations. Retain enum keys through capabilities and
reason maps; presentation text belongs in DeviceMessages bundles. NativeQueryProfile
owns the SQL pushdown subset of VclScalarMethod and field kinds. Use the same
profile for emitted metadata and SQL eligibility, preserving ordered method
wires and unsupported errors; the complete VCL registry is not pushdown support.

Current SQL `timestamp` storage uses UTC. Surefire test forks and Docker Compose
Java processes pin `-Duser.timezone=UTC`; use the same JVM option for other local
Java launchers. Do not weaken historical range assertions to accommodate a
regional default timezone or its repeated DST hour.

Run the narrowest meaningful Maven command:

For a repository-wide refactor, implement substantial related batches before
functional qualification. When the user asks to defer tests, carry all affected
types, consumers and fixtures together; use interim compilation for changed
signatures and run the agreed systematic tests after the implementation batch.
Do not restart a test campaign after each enum or constant extraction.

For shared signature changes, verify that downstream sources actually recompile.
Incremental up-to-date results can hide incompatible consumers. When needed, use
`mvn -DskipTests clean test-compile` across the backend; this checks compilation
without starting the deferred functional qualification campaign.

```powershell
cd backend
mvn -pl services/<service-name> -am test
```

Run `mvn test` from `backend/` for shared modules or broad backend changes.

For explicitly requested validation without Docker, use `mvn -Plocal-tests test`.
This profile excludes tests tagged `docker`; ordinary Maven tests retain container
coverage. Run `npm run architecture:check` from the repository root after changes
to package or Maven module dependencies. Shared business records belong in
`common-business-contracts`; keep `common-web` focused on transport concerns.
