# Workspace and dashboard business contracts

Implementation reference: accepted OpenSpec changes for workspace membership,
team publication, tariffs, operational periods and visualization types.
Acceptance evidence is tracked in [the verification flow](../flows/workspace-dashboard-business-verification.md).

## Membership and resource capabilities

All public requests require a signed bearer token. `GET/POST /workspaces` lists
or creates workspaces. `/workspaces/{id}/members` supports list and reviewed
membership updates; `/members/{userId}` supports removal. Teams use GET/POST
`/workspaces/{id}/teams`; transfer uses POST `/workspaces/{id}/transfer`.
Only active existing users can join. Membership management requires owner or
manager; owner departure requires transfer. Audit is GET `/workspaces/{id}/audit`.

Membership roles are `OWNER`, `MANAGER`, `MEMBER`; membership status is `ACTIVE`
or `REMOVED`. Reviewed membership updates assign only `MANAGER` or `MEMBER`;
ownership changes use the transfer route. Workspace roles are independent of
platform token roles. Unknown, numeric and boolean role JSON is rejected before
membership administration. Device and dashboard authority clients validate the
same textual role contract before making access decisions.

### Organization accounts and units

Use `/workspaces/{id}/resource-accounts/organization` as the base path.
PUT with `{"name":"North","reviewed":true}` requires the active workspace
owner. It creates an independent organization account and association in a
single transaction. A retry with the same name returns the same binding.
A different name returns 409. GET returns accountId, ownership, name and
current membership for an active member. Missing provisioning returns 404.
Joining, provisioning and workspace transfer leave personal accounts untouched.

Managers and owners can GET or POST `/units` relative to this base.
POST accepts name and optional parentId and locationId. PUT `/units/{id}`
replaces these fields with expectedRevision. DELETE
`/units/{id}?expectedRevision=...` requires a leaf. Foreign parents and
locations return 422. Stale revisions, cycles and unresolved children return
409. Detach a unit from its location before deleting that location. Teams and
access grants remain independent of the unit tree.

### Selecting a company and granting configuration access

Send one `X-Organization-Workspace` header with the workspace UUID on company
resource requests. Omit it for personal operations. The account comes from the
current membership and the durable workspace binding. A caller-supplied account
or role cannot substitute for this lookup. `GET /accounts/current` and
`/accounts/current/scope` return the company account with a null personal user
ID in this context. No personal device migration or billing change occurs.

Relative to the organization base above, the owner uses
`PUT /permissions/{userId}` with e.g.
`{"reviewed":true,"capabilities":["EQUIPMENT","SOURCES"]}` to replace the
full set. An empty array revokes all configuration rights. GET returns the
caller's own set or, for the owner, another member's set. Owners must grant
themselves configuration rights explicitly. `GET /access/{capability}`
validates one right for the authenticated actor and returns workspaceId,
accountId, userId and capability.

| Capability | Company resources |
| --- | --- |
| EQUIPMENT | Device inventory, lifecycle, CSV and physical locations |
| SOURCES | Data sources and credential operations |
| DASHBOARDS | Company dashboards, private author drafts and publication |
| RULES | Alert rule definitions within this account |
| DELIVERY | Notification destinations and delivery preferences |

Readings and exports require a separate `telemetry.read` grant.
Dashboard publication and queries resolve the current authorized resource set
for each binding. A room move changes inherited location access on the next
read and leaves device IDs, history and independent device grants intact.
Assistant conversations, reviews and tools use the actor and selected account.
Confirmation rechecks membership. After removal, reload in an authorized
context and prepare a new review. Do not retry a private operation from a
company view by silently dropping the header.

A malformed or repeated header returns 400. Missing authority, a mismatched
workspace or a personal-only operation in company context can return 403.
Foreign resources and inaccessible assistant contexts can return 404.
After 403 or 404, refresh membership and check explicit grants. For 409
reload current state before reviewing again. For 422 correct the submitted
fields. If the authority is unavailable, retry after recovery.

### Delegation and audit

The workspace owner can POST to `/support` relative to the organization base.
Supply the active support user's UUID in `support`, one `deviceId`, one
`action` (`device.read` or `telemetry.read`), a nonblank reason of up to
300 characters, an ISO instant `expiresAt` within the next 24 hours and
`reviewed: true`. GET lists grants and DELETE `/support/{grantId}` revokes
one early. A support bearer with device approval can GET
`/support/devices/{deviceId}` for the ID and status. Telemetry approval is
checked separately on selected device readings. Expiry and revocation take
effect even with an unexpired session. A fresh approval is required to resume.

Only the current owner can read the most recent 100 entries per service via
GET on the following paths.

* `/workspaces/{id}/resource-accounts/organization/audit` covers equipment,
  locations, sources, configuration rights, direct telemetry decisions and
  support activity.
* `/alert-rules/organization-audit` covers rules and channels. Send the
  organization header.
* `/dashboards/organization-audit` covers publication. Send the same header.

Records include workspace, account, actor, target, action and time. Typed
snapshots can include related identifiers, capabilities, enabled state,
revision, threshold and expiry. Request bodies, channel configuration, reason
text and credentials are excluded. The Gateway strips caller-supplied agent
correlation and proof headers. An authenticated internal agent request can
supply an AI correlation ID. Membership and resource grant administration
retain their own audit endpoints.

### Resource grants

Device routes `/workspaces/{id}/resource-accounts`, `/resource-grants` and
`/resource-audit` govern reviewed owner consent and explicit action/scope grants.
Dashboard sharing never creates these grants. `/workspaces/{id}/devices/query`
and `/telemetry|analytics|alerts/workspaces/{id}/query` accept typed scope reads
with explicit workspace/account IDs. Device maintenance writes use
`/workspaces/{workspace}/maintenance/{account}/{device}` and `/{window}/cancel`,
`/{window}/finish`, requiring `maintenance.write`. Incident action routes are
`/alerts/workspaces/{workspace}/{alert}/acknowledge` and `/resolve`, requiring
the corresponding incident action. Private owner endpoints remain separate.

Scope resolution requires active actor, membership, consented active account and
matching device/location grants. Internal authority endpoints require service
authentication. Failures deny access; no implicit ADMIN/SUPPORT resource bypass
exists for these reads. Response scope counts cover authorized equipment only.

Resource grants use separate textual vocabularies: recipient `USER` or `TEAM`,
resource scope `DEVICE` or `LOCATION`, and action `device.read`, `telemetry.read`,
`analytics.read`, `incident.read`, `incident.ack`, `incident.resolve`,
`maintenance.read`, `maintenance.write`, `ml.read`, `ml.write`, `tariff.read`,
`tariff.write`, `operational.read`, or `operational.write`. These actions are
independent of workspace roles and dashboard-sharing capabilities. HTTP and
stored action values retain their dotted lowercase form. Unknown names,
numeric/boolean values and Java enum identifiers such as `TELEMETRY_READ` are
rejected at the JSON/query boundary with HTTP 400.

The owner admits fewer than1000 existing grants before a new save and reads up
to1000 grants per account. A resource decision admits at most500 authorized
devices; location expansion probes501 rows to detect overflow. Resource audit
reads return at most100 rows. These limits and association revision increments
are named owner policies; ownership checks, membership refresh, association
locking and resource-subset filtering remain required. Fingerprints retain
the original dotted action representation and sorted device IDs.

The console validates grant vocabularies on API reads and DOM selection. Role,
recipient, scope and capability option values are independent of localized labels;
changing the language does not change submitted authorization values.

## Team dashboard publication

`GET /dashboards/team` returns authorized shared dashboards. POST
`/dashboards/{id}/workspace` associates a reviewed workspace. GET/PUT `/grants`
uses explicit USER/TEAM recipients, capabilities, `expectedVersion` and
`reviewed`. POST `/sharing-preview` accepts `userIds` and reports per-widget
usability without hidden resource names/counts or grants. POST `/transfer`
requires workspace management and a reviewed active new owner; GET
`/sharing-audit` exposes the sharing audit to managers of dashboard sharing.

Grantable capabilities are the named uppercase values `VIEW`, `EDIT`, `PUBLISH`,
`MANAGE_SHARING`, `ARCHIVE`, `COPY`, `HISTORY`, and `EXPORT`. Every recipient
requires `VIEW`; duplicate capabilities and duplicate recipient identities are
invalid. Recipient kind accepts only `USER` or `TEAM`. Unknown values,
numeric/boolean enum values, resource actions and owner-only `DELETE`/`RESTORE`
capabilities fail JSON decoding with HTTP 400, before replacing the audience or
advancing its reviewed version. Existing membership/team/manager checks and
expected-version locking still apply.

The dashboard-view `permissions` field uses lowercase values. It projects the
eight sharing capabilities and additionally exposes `delete` only to the personal
owner, plus `restore` when an archived dashboard permits archive management.
These owner/lifecycle view permissions cannot be granted through sharing. Output
capability ordering remains lexical; the console validates both vocabularies
separately and uses localized labels without changing request values.

Sharing admits at most100 recipients, previews at most50 users, discovers at
most100 team-dashboard candidates and reads at most100 audit entries. These
independent budgets and collaboration revision increments have named policies.
Candidate SQL binds dashboard status and recipient kinds from their owning enums.

Drafts are author-specific. EDIT does not imply PUBLISH; publication uses draft
ETag and current published revision with conflicts on concurrent changes. Query
scope uses the viewer's current resource grants. Workspace queries bypass
response caching. HISTORY, COPY, EXPORT and ARCHIVE are independent permissions.
GET `/export` produces a layout template with unbound widgets and cleared
resource queries, payload and navigation. POST `/dashboards/import` requires a
reviewed definition and idempotency key and creates a private unbound draft.

## Tariffs and operations

GET `/energy-tariffs` lists scoped immutable revisions. POST `/energy-tariffs`
or `/revisions` accepts `{tariff, reviewed}`; `version` is the expected previous
version. A tariff contains currency, timezone, decimal `ratePerKWh`, half-open
effective interval, `taxesIncluded` and correction `reason`. POST
`/{id}/archive` prevents future use while preserving past effective evidence.
Time bands, billing, invoices, fixed fees and currency conversion are unsupported.

Cost reads split at tariff revision boundaries and multiply qualified energy
by decimal rates. Rounding occurs after summation, at currency precision with
HALF_EVEN. Missing tariff/energy yields partial or unknown evidence; mixed
currency yields no combined amount. Comparisons require equal duration, complete
coverage and matching currency. The UI always displays Estimate.

GET/POST `/operational-events` reads or appends confirmed facts. POST `/import`
imports up to100 reviewed facts atomically. Source identity is scoped to a
registered source of the device and is idempotent; conflicting retries require
an explicit revision. Kinds: CYCLE, DOWNTIME, PLANNED_DOWNTIME, OBSERVATION;
completeness: COMPLETED, ABORTED, INCOMPLETE. Completed facts require an end.
Corrections require current version and reason. GET/POST `/operating-schedules`
handles timezone, weekday slots, holidays and effective revision intervals.

Schedule DST gaps shift forward and overlaps use the earlier offset. Uptime
uses the union of confirmed observation intersected with scheduled intervals;
overlapping downtime is counted once. Planned downtime remains separate. Energy
per cycle uses only completed, contained cycles with qualified complete energy.
Reads are bounded to31 days,50 devices,500 facts and32 energy subreads.

## Visualizations

Widget manifests advertise `visualizations`; definition validation rejects
incompatible explicit selections. Number, line, area, vertical/horizontal bar,
stacked bar, pie and donut render typed evidence. Fleet slices are disjoint
categories rather than overlapping totals. Pie/donut require finite nonnegative
values; missing or zero total is disclosed. Time charts preserve timestamps,
units, declared reducer and gaps. Multi-series evidence retains its default
presentation when the selected simple diagram cannot represent it. Presentation
choices are saved in drafts and revisions. Legends and calculation annotations
are optional; exceptional states remain visible.

The editor hides publication, copy and export without their independent grants.
Operational schedule corrections preserve the saved timezone, and switching
equipment invalidates pending history responses. Compact operational summaries
retain partial/unknown observation and cycle-energy indicators.
