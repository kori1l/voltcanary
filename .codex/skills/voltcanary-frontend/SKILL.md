---
name: voltcanary-frontend
description: VoltCanary React TypeScript frontend workflow for the Vite web console, routing, pages, API clients, ML settings/workflows, device telemetry views, maintenance calendar, tests, styling, and builds. Use when Codex modifies or reviews files under frontend/ or frontend-facing API workflow contracts.
---

# VoltCanary Frontend

Use dev:design on 3002 for offline prototypes and dev:live on 3003 for an explicit Gateway session. Reserve shared writes through the Docker lease. See [parallel development](../../../docs/current/operations/parallel-development.md).

## Before Editing

Use `$voltcanary-openspec` first for frontend workflows backed by backend or ML
behavior. Read API contracts in `docs/current/api/*.md` and active OpenSpec specs before
changing request/response assumptions.

Start from these files:

- Routing: `frontend/src/app/App.tsx`
- Shell/layout: `frontend/src/app/AppLayout.tsx`
- Shared API client: `frontend/src/api/client.ts`
- Domain API modules: `frontend/src/*/*Api.ts`
- Styling: `frontend/src/app/styles.css`
- Tests: colocated `*.test.tsx` and `frontend/src/test/setup.ts`

## UI Direction

Use mlModelContract for model family/status/origin and validate actual inventory
and lifecycle replies before rendering. Keep provenance distinct from lifecycle
state, allow null system account IDs, and preserve demo precedence when both
provenance flags are true. Use translated origin labels and pin lifecycle replies
to the requested model; never restore an open `| string` escape hatch.

Keep the app as an operational console: dense, scannable, restrained, and
workflow-first. Preserve existing component and CSS conventions unless a task
explicitly asks for a redesign.

Use familiar controls for operational tasks: tabs for views, toggles for binary
state, inputs/sliders for numeric values, menus for option sets, and concise
icon/text buttons for clear commands. Avoid marketing-page patterns inside the
console.

Ensure responsive layouts have stable dimensions for tables, toolbars, charts,
status badges, and repeated cards so loading/error/data states do not shift or
overlap.

AI dashboard reviews must render the prepared definition through the shared
`DashboardDefinitionPreview` / `DashboardCanvas` / `DashboardWidgetPanel` path.
Do not generate a separate mock layout or fabricated readings. Chat refinements
go through server-owned widget composition preparation (legacy template tasks remain compatible); creation uses the immutable reviewed
definition. Keep the assistant in the application-level overlay, not device pages.
Clarification defaults come from structured server metadata, never question-text
matching or hardcoded frontend names. Task memory is owned by the server;
starting input cancels a pending default for the entire question.
Dashboard refinements use server-merged widget edits, preserving omitted fields
and stable widget keys. Review Back/Forward/version selection fetches immutable
authorized plans; it must not ask the model to approximate an earlier layout or
execute the selected review. Recovery gets review ancestry from the server. Vehicle source-field history supports
list and line presentation; boolean histories use recorded source observations,
not an invented numeric metric. Technical preparation errors are repaired server-side
with a bounded same-model retry; names and pending changes survive failed preparation.

Widget settings and palette visualization choices come from dashboard-owned manifest
capabilities. Keep title/header and evidence-detail visibility in General for every
widget; render supported presentation controls by catalogue section/group in Appearance.
Do not reintroduce a per-widget settings matrix in the frontend or AI prompts. Keep
legacy presentation intact and merge typed AI settings by key, including explicit resets.

Use `widgetSettingContract` for setting type/section constants and Zod response
validation at the catalogue API boundary. Keep automatic boolean selection
separate from an explicit false value: parse its DOM selection through the
contract transform and remove a setting only for an automatic reset. Descriptor
labels/groups remain presentation text; never infer control behavior from them.

Translate catalogue setting/group/choice labels from explicit owner-provided
`labelKey`/`groupKey` through i18next at render time. Use `isMessageKey` to admit
bundled keys without casts; preserve the owner's fallback for unknown extension
keys. Group controls by stable metadata identity, never translated text. Do not
mutate fetched descriptors or persist translated labels with widget values.
Keep `widget-catalog-text.properties` fallback text and frontend localized resources
aligned; `i18n:check` verifies their shared keys and English values.

Use `dashboardCapabilityContract` constants and Zod schemas for descriptor kinds,
selectable families, view purpose/readiness and capability request periods.
Validate fetched catalogue/choice metadata at their API boundaries. Keep the
four descriptor kinds separate from the three selectable data families; a text
widget does not establish a telemetry choice. Widget registry keys and metric
identifiers remain extensible; capability codes do not become display labels.

Use `PositionFreshness` and its Zod schema from `positionFreshnessContract` at
both individual and fleet position API boundaries. Adapter UNKNOWN belongs to
capability metadata, not position-owner responses. Render age/status labels via
`positionFreshnessPresentation`, keeping marker accessibility text localized and
reactive to language changes. Never display the raw status code as a label or
derive a history-availability claim from current observation/freshness metadata.


Use `TelemetryFieldType` and its discriminated Zod value schema at telemetry
field API boundaries. Keep seven owner types distinct from the five capability
value types. Exact decimals, references and instants stay strings; point values
are coordinate objects. Render field types/values through
`telemetryFieldPresentation`; never stringify a point as an arbitrary object or
convert an exact decimal to a JavaScript number. Template type options carry
explicit wire `value` attributes and parse DOM selection with the shared schema.
Translations change labels only, never the submitted type.

## Implementation Notes

The /data native table workbench lives in features/native-data. Keep the route
page small; reuse nativeDataApi and server-generated /data/language contracts.
Native review IDs remain in the URL across reload. Unknown/lost responses must
inspect/reconcile the original review and receipt, never generate another effect
or key as recovery. Preserve exact numeric strings, immutable keys and the
Unchanged/NULL distinction. Browser tests use visual fixtures separately from
signed H2/PostgreSQL owner evidence; neither qualifies missing AI/rule/import gates.

Use nativeReferenceContract for VCL target and resource kinds. Decode form
selection with its draft schema; SELF is authoring-only and never a wire target.
Preserve advertised registry subsets/order and each picker's actual subset.
Render reference resource labels through i18next rather than formatting wire
codes. Use nativeFieldContract's eleven field kinds and variant schemas at actual
own/shared/historical metadata boundaries. NULL belongs to literals, never field
definitions. Keep reference targets, numeric precision/scale, text limits and
enum choices coherent; Unicode bounds count code points. nativeDatasetContract
checks current head/definition identity, schema field/key/index scopes and
historical ranges; empty shared historical projections remain supported.
Use nativeCapabilityContract to validate table actions, reason-map keys and
the complete native SQL query profile at actual capability/describe boundaries.
Dataset action10, SQL method11 and single-field filter method7 are separate
vocabularies. Preserve advertised subsets, index eligibility and REF constant
restrictions. Parse filter DOM selections with the schema and translate labels
while keeping submitted wires stable. Refresh localized capability metadata
through useNativeDatasetCapabilities without clearing row drafts or rereading
rows on language changes; verify head pins again before enabling controls.
Use nativeLiteralContract's twelve exact variants on query/temporal rows and
review value pairs. INT64/DURATION use checked BigInt bounds but retain string
wires; DECIMAL precision/scale checks never pass through Number. Validate UTC
calendar/precision and compare interval endpoints at microseconds without Date
rounding. Row identity/value keys stay canonical GUIDs and recordVersion stays
an exact positive long string. NativeCellMode3 is independent of literal kinds;
parse DOM mode and boolean selections, retaining omit/explicit NULL semantics.
Use nativeCellDraft to author validated values and keep field enum choices and
declared text/decimal limits. Translate editor accessibility labels and typed
presentation; locale changes must not alter stored draft modes or value wires.
Cross-field response projection/type/unit relations and reviewed effect authority
still require their own context-bound admission; literal shape is not authority.

Use nativeCircleContract for real circle list/read/save/dependency APIs. Radius
is exact decimal text: compare scaled integers with BigInt, normalize the reviewed
input and require canonical replies. Empty coordinates must not become zero.
Pin read/save IDs and revisions and compare stored geometry to the sealed review.
Keep circle lifecycle revision, staged deployment revision zero and row version
semantics independent. Circle dependency kind2 and discovery state2 are subsets;
unknown kinds, states, incomplete cuts and mismatched owner pins fail admission.
After a lost save response, inspect or retry the same ID/revision/geometry;
do not generate another identity as recovery. Translate state labels only.
Keep native query modes, response consistency, page completeness/reasons and as-of
outcomes in `nativeQueryContract`. Validate actual own/shared/history and temporal
API responses with its Zod schemas; generic `apiRequest<T>` alone supplies no
runtime validation. Request LIVE/SNAPSHOT differs from response HISTORY. Preserve
exact record versions and decimal strings, enforce status/row/reason tuples and
keep UNKNOWN live drift distinct from partial pagination. Render as-of reasons
through locale keys; parse temporal mode selections with the schema rather than
casting DOM strings. UI POINT/SPLIT choices remain separate from graph temporal
EVENT_TIME/INTERVAL_SPLIT values.

Manual and assistant native-table reviews share NativeCollectionPreview. Keep
its authoring parity fixture aligned with common-vcl/native-authoring. An expired
UNKNOWN native review offers receipt inspection only; it cannot renew confirmation.

Assistant transcripts and chat selection are owned by the conversation APIs in
ai-agent-service. Use the shared server conversation hook in every window mode;
local storage holds only owner-scoped redacted unsent drafts and legacy recovery
pointers. History reads must not invoke the model, auto-answer or execute tools.

Keep API access in the existing domain API modules instead of calling `fetch`
from pages. Preserve auth and error behavior from `frontend/src/api/client.ts`.

Keep route pages as shells for route params, top-level data composition, and
layout. Do not append new independent workflows to large pages such as
`DeviceDetailsPage.tsx`, `MlSettingsPage.tsx`, `MaintenanceCalendarPage.tsx`,
`AlertsPage.tsx`, or `DevicesPage.tsx`; extract focused feature components,
hooks, and model helpers first. Wrap localStorage/sessionStorage usage in typed
helpers or hooks for drafts, chart preferences, source ids, and async job state.
Do not introduce generic `*ConfigService`, `*SettingsService`, or catch-all
settings modules for user-managed choices; name helpers for the business
decision they own, such as chart preferences, training drafts, deployment
policy, simulator profile state, or model selection.

When a page visualizes ML, telemetry, alerts, maintenance, or device behavior,
show status and uncertainty explicitly instead of implying exact diagnostics.

For ML Settings feature-snapshot and training workflows, keep failure-prediction
snapshot inputs explicit in the UI (`modelFamily` and positive `horizonDays`) and
cover the submitted payload in tests. Training flows should reject snapshot
family or horizon mismatches before submitting the run.

For the ML Dataset Workbench, render selectable metrics only from the backend
preview response. Do not reintroduce device-metadata/default metric fallbacks.
Changes to scope, metrics, range, model family, horizon, split, feature config,
or quality gates must mark preview stale and keep create disabled until a fresh
preview succeeds. Keep out-of-order preview response guards covered by tests
when changing the workbench state flow.

## Domain Values and Numeric Policy

Mandatory preflight and completion gate: apply the repository's
[domain values and constants rules](../../../AGENTS.md#mandatory-domain-values-and-constants)
to new files as well as edits, including hooks, API clients and tests. Reuse the
owning enum/typed enum contract; define the closed type before its consumers when
absent. A string constant, `status: string`, `as any` or a cast of a literal to
the state type does not satisfy this rule. Parse external values with the owning
schema and retain the type through state and decisions. Extract meaningful text
tokens and numeric policy into named constants/configuration; presentation uses
locale resources. Inspect the diff AND new/untracked files with `rg` before
completion; fix violations now rather than leaving a cleanup TODO. Independent
wire-format fixtures may retain literal expected values.

Native import selection and mapping contracts live in `nativeImportContract`.
Durable progress has its own five-state schema; reject review-only PREPARED or
EXPIRED there. Require response status/outcome to match supplied durable
progress. Keep visual/API fixtures consistent with this owner projection.
Validate actual capabilities/reviews and mapping discriminators with Zod;
`apiRequest<ImportReview>` alone supplies no runtime admission. Keep the owner's
advertised mode/format subset and limits, parse DOM values through schemas, and
validate pasted mappings before artifact upload. Render saved conversion/empty/
delimiter/status summaries through locale keys without changing technical JSON
or using translated labels in requests. Reuse `nativeImportStates` for job state;
mode, format, empty-value and conversion vocabularies remain separate.

When writing or changing code, replace the legacy stringly typed style in the
changed flow; do not copy it into new code. Closed states, roles, modes, kinds,
and outcomes use the owning domain enum or a const object with a derived type.
Reuse existing definitions. Never add a global enum combining unrelated domains,
compare `"RUNNING".equals(entity.getStatus())`, call `.name()` to compare an enum
to a literal, or bypass the type with casts. Carry the type through entities,
records/DTOs, repositories and application decisions; parse/validate once at
external boundaries. Keep existing serialized and database values explicit.

Extract numeric limits, thresholds, retry counts, weights, sizes, defaults and
timeouts into named constants even when used once or only for presentation.
Names state purpose and units (for example `JOB_LEASE_TTL`,
`ANALYTICS_POLL_INTERVAL_MS`, `MIN_LABEL_COVERAGE`); use Duration/time APIs where
available. Share a constant when it represents the same policy, not merely the
same number. Use typed runtime configuration for operator-controlled policy.
Do not introduce `NUMBER_100`, unrelated constants bags, or formatting-only
substitutions. Ordinary empty counts, loop increments and mathematical identities
may stay literal; domain meanings of zero/one still need names.

Use the existing Biome `style/noMagicNumbers` rule to audit touched files:
`npm exec -- biome lint src/path/to/file.ts --only=style/noMagicNumbers`.
Resolve policy literals with meaningful names; do not silence diagnostics with
generic numeric constants or unrelated enum values.

Before finishing, search changed flows for raw domain comparisons and unexplained
numbers, including tests. Verify enum serialization/persistence and boundary
rejection when changing types; keep behavioral tests tied to explicit expected
contract values rather than importing the expected value from implementation.

Conversation detail and journal reads admit closed selectors through
conversationProtocol Zod schemas. Keep request status, resource availability and
review execution status separate. Saved messages validate the role/kind pair,
including EXECUTION, before reaching conversation state. Maintain parity with
backend journal kinds and preserve nullable absence of a request. Do not reuse
another DTO's availability constants just because its wire values currently match.

Native sharing API reads and authored preparations use nativeSharingContract
Zod schemas. Keep access action5, row scope2, access review3 and grant2 distinct;
reuse workspace ResourceSubjectKind2. Canonical GUID-shaped IDs may have version
zero, as accepted by the Java owner; do not impose UUID version/variant limits.
Validate policy coherence and receipt/route identities without sorting or rewriting
canonical payloads. Raw action, subject and review wires are technical values;
render labels from localized maps, format lists with Intl.ListFormat and use i18next
plural forms for selected rows and readable fields. Schema errors use localized
messages. Keep shared field/reference and mutation-review vocabularies separate;
a sharing selector schema does not establish their full admission.

RowMutationOperation3 belongs to the language contract; never reuse an access
action type for editor operations. Collection/row reviews use NativeReviewStatus8,
independent of access review3 or import status8. Actual review reads validate
identities, hashes, selectors and value-pair structure before reaching UI state.
Keep scalar literal and full typed-diff validation with their owning grammar;
these structural schemas are not a substitute. Review titles/statuses and empty
or unavailable values use translated maps, not string concatenation or raw wires.
Pure authoring helpers should accept only the reservation fields they actually
use, retaining the independent canonical authoring fixture.

## Validation

Presentation text belongs in `src/i18n/locales/{en,ru}.json`. Use react-i18next
hooks, complete sentences with `Trans`, interpolation and plural resources. Keep
machine states independent from translated labels; validate closed API sets with
the owning Zod schemas. Multilingual test inputs belong in `src/test/fixtures`.
See `docs/current/architecture/localization-and-domain-values.md`. Typecheck also
runs `i18n:check` for catalog parity and source-language boundaries.

From `frontend/`:

```powershell
npm run typecheck
npm run test
npm run build
```

For visual or routing changes, run `npm run dev` and verify the affected
screen in the browser when feasible.
