# Device API

Device registration, inventory, and lifecycle endpoints.

Public endpoints are expected to be reached through the API Gateway with a user
access token. The gateway validates the token, strips spoofed user headers, and
forwards `X-User-Id`, `X-User-Email`, and `X-User-Role` to `device-service`.
For direct local service access, `device-service` requires and validates the bearer
token through the shared `common-security` JWT contract; supplied identity headers
cannot authorize a request. Internal endpoints
require `X-Internal-Service-Token`.

## Accounts

- `GET /accounts/current`: returns or lazily creates the current user's device
  account.
- `GET /accounts/current/scope`: returns the existing active owned account
  without provisioning; 409 `ACCOUNT_SETUP_REQUIRED` when no account exists.

`POST /devices` accepts an optional `Idempotency-Key` (1–160 characters).
The verified user, actual account and key identify a durable creation receipt.
Identical parallel/repeated requests return one device; changed payload returns
409. Receipt, device and configured outbox event commit together. Replay
renews ownership/account access and returns 409 for a decommissioned device or
404 for a removed resource, without recreating it. Receipts are retained 31 days.
Callers without the header preserve ordinary creation behavior.

The API Gateway routes `/accounts/**` to `device-service`.

Account/device status changes publish newer `source.runtime-config.v1` states in
the owner transaction. An enabled ACTIVE source is usable only while its account
and device are ACTIVE. Re-enabling an owner does not re-enable an independently
disabled or revoked source or a decommissioned device. Source mutations and
lifecycle transitions lock account, device and source rows in that order;
runtime revisions advance at persisted microsecond precision. Internal recovery
uses the same effective status, including when ingestion has an empty cache.
Ingestion applies lifecycle changes asynchronously through its local read model.
Device-service source runtime reconciliation starts after 30 seconds and checks
up to 100 inactive-owner accounts every five minutes using a seek cursor. It
repairs sources whose last stored runtime publication disagrees with effective
owner status; matching publications are not repeated. Same-state lifecycle
event replay also performs this repair. This covers disables predating runtime
publication without adding owner RPCs to normal telemetry ingestion. Each account
repair takes its owner/source locks and commits independently; failed accounts
are logged and revisited on the next cursor sweep. The job runs only when device
Kafka publication is enabled.

The gateway also routes `/maintenance-outcomes/**` to the existing device-service
maintenance outcome controllers, including authenticated GET and PATCH.

Accounts have lifecycle status values `ACTIVE`, `DISABLED`, and `DELETED`.
Account responses, internal lifecycle synchronization and lifecycle snapshots
retain this enum through their owning application code. Device lifecycle uses a
separate enum: `ACTIVE`, `DISABLED`, `OFFLINE`, `DECOMMISSIONED`; `ONLINE` is not
a device lifecycle value. Device type codes remain extensible catalog identifiers.
Internal device metadata retains the device lifecycle enum and omits an absent
location ID. Enum JSON values are textual names; unknown names and numeric
ordinals are rejected. The console validates account/device states at API reads.

Disabled or deleted accounts receive `403 account_inactive` when accessing
public device APIs. Identity-service can synchronize lifecycle state through the
internal endpoint:

- `POST /internal/accounts/users/{userId}/lifecycle`

Request:

```json
{
  "email": "user@example.com",
  "status": "DISABLED"
}
```

When an account is synchronized as `DELETED`, device-service applies a soft
cleanup policy. Account-owned devices are marked `DECOMMISSIONED`, owned data
sources are disabled and marked `REVOKED`, and any active source token gets
`token_revoked_at`. Locations, sensors, and analytics configs remain as
historical registry records behind the decommissioned devices.

## Devices And Ownership

- `GET /devices`: list devices for the current account. Optional query
  parameters: `locationId`, `type`, `status`, `search`, `limit`, and `offset`.
  Device create/update accepts optional `metadata` for vendor-specific fields.
  Metadata is stored as JSON and must not contain obvious credential keys such
  as `password`, `token`, `secret`, or `credential`.
- `POST /devices/imports/csv`: import devices from `text/plain` CSV. The header
  must be `name,type,locationId,manufacturer,model`. All rows are validated
  before any device is created.
- `GET /devices/export.csv`: export the current account inventory as CSV with
  `id,name,type,locationId,manufacturer,model,status`.

Device, location, and data-source APIs are scoped to the authenticated user's
account. Other services can verify ownership through:

- `GET /internal/devices/{deviceId}/access?userId={userId}`
- `GET /internal/devices/{deviceId}/owner`

Response:

```json
{ "allowed": true }
```

Owner lookup response:

```json
{
  "deviceId": "11a45242-7bf4-4f88-a71c-5969299f3bfc",
  "accountId": "2c07eb26-e038-4565-b637-d9787c861477"
}
```

Device status is controlled by enum values: `ACTIVE`, `DISABLED`, `OFFLINE`,
and `DECOMMISSIONED`.

- `POST /devices/{id}/enable`: set an owned device to `ACTIVE`.
- `POST /devices/{id}/disable`: set an owned device to `DISABLED`.
- `POST /devices/{id}/decommission`: archive an owned device as
  `DECOMMISSIONED`.
- `DELETE /devices/{id}`: archives the device as `DECOMMISSIONED`; it does not
  hard-delete historical telemetry dependencies.

Internal source existence checks return `false` for non-active devices, so
disabled or decommissioned devices cannot ingest new telemetry through the
normal source validation path.

Device and location list filters, ordering, offsets, and limits execute in SQL.
Device type metadata is fetched in the same query as the requested device page.
Omitting `limit` still supports a complete inventory export. Text search treats
`%`, `_`, and backslashes as literal text. First reads provision an account in a
write transaction; read-only repository transactions never perform provisioning.
Concurrent first requests converge on the unique user/account mapping.

CSV import supports quoted commas, doubled quotes, multiline fields, and a UTF-8
BOM. Malformed quoting rejects the import before any rows are created.

## Data Sources

- `POST /devices/data-source-matches` reads connector matches in the authenticated
  owner's account. Takes `protocol` and `adapterConfig` and returns matching
  `deviceId`, `deviceName`, `dataSourceId` and `kind`. It opens no connection and
  returns no raw configuration or credentials.
- `GET /devices/{deviceId}/data-sources`: list data sources for an owned
  device.
- `GET /devices/{deviceId}/data-sources/{dataSourceId}`: read one data source
  for an owned device.
- `POST /devices/{deviceId}/data-sources`: create a data source for an owned
  device. An optional `Idempotency-Key` returns the source already created by
  that user for this device under the key. Another protocol or external ID
  under the key returns 409. Responses include `status`. `DISABLED` means that
  required settings are missing, so no connection is attempted.
- `POST /devices/{deviceId}/data-sources/imports/csv`: import data sources
  from `text/plain` CSV. The header must be `externalId,sourceType,protocol`.
  All rows are validated before any source is created.
- `GET /devices/{deviceId}/data-sources/export.csv`: export data sources for an
  owned device as CSV with `id,deviceId,externalId,sourceType,protocol,status`.
- `PATCH /devices/{deviceId}/data-sources/{dataSourceId}`: update source
  metadata.
- `DELETE /devices/{deviceId}/data-sources/{dataSourceId}`: disable the source
  and revoke its ingestion token reference. Historical telemetry remains
  intact.
- `POST /devices/{deviceId}/data-sources/{dataSourceId}/token`: rotate and
  return a new source ingestion token. Requires an ACTIVE device (otherwise
  `409`). Replacing a token restores an enabled REVOKED source to ACTIVE;
  independently DISABLED sources remain disabled.
- `POST /devices/{deviceId}/data-sources/{dataSourceId}/token/revoke`: revoke
  the source ingestion token and mark the source revoked.

Source responses include the current `configVersion` as a decimal string.
Keep it as text when passing it to the [freshness query](telemetry-api.md#get-telemetrydevicesdeviceidfreshness).
Nanosecond revisions can exceed the exact integer range of JavaScript numbers.
Endpoint-only HTTP polling, Modbus TCP and OPC UA drafts remain disabled
until the profile is complete. Invalid profiles return HTTP 400. A complete
edit respects an explicit owner disable.

The connector form sends the optional PATCH query parameter
`expectedConfigVersion` as the unchanged decimal revision of the draft.
The owner checks it under the source lock before applying changes. A stale
revision returns 409 `STALE_CONNECTOR_PROFILE`. Reload the source and review
the new settings before resubmitting.

Values in `credentialReferences` must start with `credential:` or `vault://`.
The identifier starts with an ASCII letter or digit and may include letters,
digits, dots, underscores, slashes and hyphens (255 characters maximum).
References are visible in source configuration. Enter only identifiers supplied
by the deployment operator. [Ingestion grants](../operations/ingestion-connectors.md)
bind each to an account, source UUID and endpoint. Saving a reference grants
no access by itself.

The database stores explicit `source_id`, `source_type`, `protocol`,
`connection_ref`, `enabled`, `status`, `last_seen_at`, and `credentials_ref`
fields. `source_id` is unique per device.

`SAME_TARGET` compares Modbus TCP host, port and unit ID (defaults 502 and 1),
or HSL HFP transport mode and external vehicle ID. The owner lock serializes
source creation and target changes. A second exact binding inside the account
returns 409. Disabled sources still reserve their configured identity while
their devices remain in the inventory. A source can retain its current identity
when other fields change.

`SHARED_ENDPOINT` compares the HTTP polling URL and method, or the OPC UA
endpoint URL. Matches are advisory because one endpoint can serve multiple
resources. Unsupported protocols and incomplete parameters return no match
until a typed identity is available. Device names and source labels do not enter
these comparisons.

`externalId` is normalized by trimming whitespace and must be at most 128
characters using only letters, numbers, `.`, `_`, `:`, and `-`.

Only token hashes are persisted. The raw token is returned once during rotation.

### Temporary demonstration devices

A demonstration device is temporary. It expires after
`DEMO_DEVICE_LIFETIME` (default `1d`) on every plan, and a scheduled sweep
retires it. Adding a source that is not a simulator makes the device permanent.
`GET /internal/commercial/accounts/{accountId}/devices/{deviceId}/demo` returns
`temporary` and `expiresAt` for internal callers. Alert delivery uses it to
keep demonstration alerts inside the product.

Internal source lookup endpoints:

- `GET /internal/devices/{deviceId}/data-sources/{sourceId}/exists`
- `GET /internal/data-sources/by-token-prefix/{tokenPrefix}`
- `GET /internal/data-sources/by-external-id/{externalId}`
- `GET /internal/data-sources/{dataSourceId}`
- `POST /internal/data-sources/{dataSourceId}/token-used`

Internal source lookup responses include a positive `configVersion`, using the
same comparable updated-at revision as `source.runtime-config.v1`. Ingestion
retains this revision during authenticated cache-miss recovery, so an older
queued event cannot restore stale credentials. These internal responses contain
token hashes, never raw source tokens.

## Analytics Config

- `GET /devices/{deviceId}/analytics-config`: returns stored config or a default
  enabled config.
- `PATCH /devices/{deviceId}/analytics-config`: updates config for an owned
  device.

Example:

```json
{
  "enabled": true,
  "config": {
    "baselineWindowDays": 14
  }
}
```

## Maintenance Windows

Device-service is the source of truth for planned maintenance windows. Windows
belong to one account and one device and are rejected for decommissioned
devices. Telemetry remains immutable; maintenance policy is interpreted by
downstream services through events and reconciliation APIs.

Maintenance operations are the user-facing aggregate for calendar planning.
One operation can target multiple devices; device-service creates one
per-device maintenance window for each affected device so alert, analytics, and
ML services can continue to reason on device-local intervals.

Public endpoints:

- `GET /maintenance-operations`: list account-level operations for the calendar.
  Optional filters: `from`, `to`, repeated `deviceIds`, `locationId`, `status`,
  `includeCancelled`, `limit`, and `offset`.
- `POST /maintenance-operations`: create an operation for one or more devices.
- `GET /maintenance-operations/{operationId}`: read one operation.
- `PATCH /maintenance-operations/{operationId}`: replace operation details and
  target device set. Removed devices have their unfinished child windows
  cancelled; newly added devices get child windows.
- `POST /maintenance-operations/{operationId}/cancel`: cancel an operation and
  all unfinished child windows.
- `POST /maintenance-operations/{operationId}/finish-now`: end an active
  operation and all active child windows at the current time.
- `GET /maintenance-operations/{operationId}/outcomes`: list structured
  outcomes recorded against an operation.
- `POST /maintenance-operations/{operationId}/outcomes`: record an outcome for
  an operation device/window.
- `GET /maintenance-outcomes/{outcomeId}`: read one outcome.
- `PATCH /maintenance-outcomes/{outcomeId}`: update structured outcome fields.
- `GET /devices/{deviceId}/maintenance-windows`: list maintenance windows for
  an owned device. Optional filters: `status`, `from`, `to`, `page`, and
  `size`.
- `POST /devices/{deviceId}/maintenance-windows`: create a window.
- `GET /devices/{deviceId}/maintenance-windows/{windowId}`: read one window.
- `PATCH /devices/{deviceId}/maintenance-windows/{windowId}`: update title,
  description, time range, and policy flags.
- `POST /devices/{deviceId}/maintenance-windows/{windowId}/cancel`: cancel a
  scheduled or active window.
- `POST /devices/{deviceId}/maintenance-windows/{windowId}/finish-now`: end an
  active window at the current time.

Create/update request:

Operation request:

```json
{
  "title": "Firmware upgrade",
  "description": "Batch maintenance for kitchen devices.",
  "deviceIds": [
    "0b3ac2da-ea4e-4c65-a7ae-433cbec33420",
    "68ec0d68-c9c9-4993-b527-efe2a67f965d"
  ],
  "startAt": "2026-06-30T08:00:00Z",
  "endAt": "2026-06-30T09:00:00Z",
  "suppressAlerts": true,
  "excludeFromAnalytics": true,
  "excludeFromMl": true
}
```

Operation responses include `id`, account, title, time range, status, policy
flags, audit fields, `version`, and a `devices` array with device id/name/type,
location id/name, child `windowId`, and per-device status.

Outcome request:

```json
{
  "deviceId": "0b3ac2da-ea4e-4c65-a7ae-433cbec33420",
  "maintenanceWindowId": "c46b14cf-6399-4fa6-a8bc-ae95f7d7e7ed",
  "observedAt": "2026-06-30T08:30:00Z",
  "resolvedAt": "2026-06-30T09:15:00Z",
  "outcomeType": "CONFIRMED_FAILURE",
  "failureMode": "COMPRESSOR_OVERHEAT",
  "component": "compressor",
  "severity": "HIGH",
  "downtimeMinutes": 45,
  "technicianNotes": "Compressor replaced.",
  "source": "TECHNICIAN",
  "confidence": 0.95
}
```

Outcome types are `CONFIRMED_FAILURE`, `CORRECTIVE_MAINTENANCE`,
`PREVENTIVE_MAINTENANCE`, `INSPECTION_NORMAL`, `FALSE_POSITIVE`,
`SENSOR_FAULT`, `UNRESOLVED_ANOMALY`, and `UNKNOWN`. Responses include account,
device, operation/window ids, structured outcome fields, audit actor fields,
timestamps, and monotonic `version`.

Outcome severity is optional and accepts `LOW`, `MEDIUM`, `HIGH`, or `CRITICAL`.
Source accepts `OPERATOR`, `TECHNICIAN`, `IMPORTED`, or `SYSTEM`; omitted/null
source defaults to `OPERATOR`. Omitted/null confidence defaults to `1.0`, and
supplied confidence must be finite and within `[0.0, 1.0]`. Outcome type is
required. Unknown enum names and numeric/boolean enum values are rejected with
HTTP 400 on both create and update. Analytics change-feed projections retain
these same typed vocabularies; outcome severity is independent of alert severity.

Device-scoped window request:

```json
{
  "title": "Firmware upgrade",
  "description": "Expected telemetry gap while replacing the power module.",
  "startAt": "2026-06-30T08:00:00Z",
  "endAt": "2026-06-30T09:00:00Z",
  "suppressAlerts": true,
  "excludeFromAnalytics": true,
  "excludeFromMl": true
}
```

Response fields include `id`, `accountId`, `deviceId`, `status`, policy flags,
`cancelledAt`, `cancellationReason`, audit actor fields, timestamps, and
monotonic `version`.

Internal reconciliation endpoints:

- `GET /internal/devices/{deviceId}/maintenance-windows`
- `GET /internal/maintenance-windows/changes?updatedAfter={instant}&limit=100`
- `GET /internal/maintenance-outcomes/changes?updatedAfter={instant}&limit=100`

Every create/update/cancel/finish operation writes an outbox event to
`maintenance-window.changed.v1` with the full window snapshot and version.

## Sensors

- `GET /devices/{deviceId}/sensors`: list sensors for an owned device.
- `GET /devices/{deviceId}/sensors/{sensorId}`: read one sensor.
- `POST /devices/{deviceId}/sensors`: create a sensor with `name`, `type`,
  optional `unit`, optional `metricMapping`, and optional `metadata`.
- `PATCH /devices/{deviceId}/sensors/{sensorId}`: update sensor metadata.
- `DELETE /devices/{deviceId}/sensors/{sensorId}`: delete a sensor owned by the
  current account.

## Locations

- `GET /locations`: list locations for the current account. Optional query
  parameters: `search`, `limit`, and `offset`.
- Location create/update supports optional `parentId`, `building`, `floor`,
  `room`, `zone`, and `tags`.

Parent locations must belong to the current account, and a location cannot be
set as its own parent. Location search also matches building, floor, room, and
zone fields.

Example:

```json
{
  "parentId": "11111111-1111-1111-1111-111111111111",
  "name": "Rack A",
  "description": "Server room rack",
  "building": "HQ",
  "floor": "2",
  "room": "204",
  "zone": "north",
  "tags": ["critical", "it"]
}
```

## Validation

Device and location names are trimmed before storage. Device `manufacturer` and
`model` are limited to 255 characters. Invalid request bodies return `400` with
the existing `validation_failed` or `bad_request` error response shape.

## Metrics

Device-service exposes operational metrics through actuator/prometheus:

- `voltcanary.device.devices.count`, tagged by `status`.
- `voltcanary.device.devices.by_type.count`, tagged by seeded device `type`.
- `voltcanary.device.data_sources.by_protocol.count`, tagged by `protocol`.
- `voltcanary.device.data_sources.count`, tagged by source `status`.
- `voltcanary.device.internal_validation.latency`, tagged by `outcome`.
- `voltcanary.device.ownership.rejected`.
- `voltcanary.device.operation.rejected`, tagged by `reason`.

## Audit And OpenAPI

Device-service writes structured audit logs for device, location, data-source,
sensor, and analytics-config mutations. Audit entries include user id, account
id, action, target type, target id, and `X-Correlation-Id` when present. Source
tokens and other secrets are not logged.

OpenAPI is exposed by springdoc at `/v3/api-docs` and Swagger UI at
`/swagger-ui.html`. Public APIs use bearer authentication through the gateway;
internal endpoints require `X-Internal-Service-Token`.

## Fleet continuation (2026-10-08)

`GET /devices` and `GET /locations` retain array responses and owner/account
lifecycle checks. Search/filter is applied before offset/limit; ties use
`createdAt ASC, id ASC`. Limits remain 1–200. These arrays supply no authoritative
total. The console reads 101 records for 100 visible rows, and entity choices
read 51 for 50 additions. Overfetch supplies continuation, never a fleet count.

Maintenance windows, operations and operation-device summaries expose the same
derived status vocabulary: `SCHEDULED`, `ACTIVE`, `FINISHED`, `CANCELLED`.
Cancellation takes precedence; otherwise the interval is scheduled before its
start, active on `[startAt, endAt)`, and finished at/after its end. Status is
computed from dates and cancellation metadata, not stored as another lifecycle
column. The owner and internal alert/analytics snapshots retain its typed enum.

Window and operation status filters accept these values or `ALL`, with trimming
and case-independent normalization at the HTTP binder. Missing/blank/`ALL`
filters do not narrow status. `includeCancelled` on the operation list still
controls cancellation inclusion independently. Unknown and numeric filter names
return 400. The console validates operation/window states and child summary
states, and uses localized labels separately from their stable wire names.

`GET /maintenance-operations` retains its array contract, filters by account,
range, cancellation/status and device/location membership before pagination,
and orders by `startAt ASC, id ASC`. The console exposes 100 visible records
with overfetch. Search/type apply to the loaded operation page and device roster;
they are not advertised as backend full-scope queries. Existing
`GET /maintenance-operations/{id}` resolves authorized off-page selection.
Offset pagination is stable for ties; concurrent insert/delete can still shift
positions. The frontend does not claim snapshot consistency or cache a total.

## Additive dashboard owner reads

Internal POST `/internal/dashboard/scope` resolves the signed viewer's existing
active account without account creation. It requires the internal service token
and bearer, ignores supplied owner/role headers, returns full requested/evaluated/
denied counts and authorized device/location/cadence metadata, and rejects scopes
over500. Fixed/dynamic device IDs, location subtree, type and location.tags are
supported; device tags are explicitly unavailable. Source configuration secrets
are never included. An UNBOUND request supplies a read-only active actor check.

The scope `mode` accepts only `ALL`, `DYNAMIC`, `FIXED` or `UNBOUND`, with
missing/null defaulting to `ALL`. Unknown names, numeric ordinals and boolean
values fail JSON binding with HTTP 400. `FIXED` without device/location IDs
fails admission with HTTP 422; `UNBOUND` remains empty even with supplied IDs.
The owner shares the scope enum and filter-count/key bounds with dashboard
composition, preserving ownership and authorization before metadata projection.

Cadence metadata reads the supported seconds/milliseconds configuration fields
in their existing priority order. Intervals must be positive and at most one day;
positive milliseconds round up to whole seconds. Malformed/out-of-range values
remain unknown. These bounds and key sets use a named cadence policy.

Internal POST `/internal/dashboard/maintenance` uses the common-web typed owner
read request and renewed scope, half-open window overlap, full distinct operation
count and stable pages≤50. Suppression and analytics/ML exclusions remain separate
flags; these reads perform no maintenance mutation. See the complete shared
request/result/error and query contract in [dashboard-api.md](dashboard-api.md).

## Energy meter metadata

GET `/devices/{deviceId}/energy-meter` reads ordered registry epochs. PUT on the
same route explicitly appends a version with `expectedRevision`, `physicalMeterId`,
optional `parentPhysicalMeterId`, canonical registered `sourceId`, saved
`authoritativeMethod` (COUNTER_DELTA or POWER_INTEGRAL), `maxGapSeconds` (1–86400),
`effectiveFrom` UTC and up to32 counter events (`at`, RESET/ROLLOVER/REPLACEMENT,
`rolloverWh` for a known rollover). A source must belong to the owned device;
metadata is not a source credential. At most32 ordered epochs per device are
supported. A newer epoch closes the previous one; physical/source identity changes
never merge their readings into one counter segment.

Both routes require the existing active owning account; reads do not create it.
Foreign devices return404, inactive accounts403, stale expected versions409 and
invalid source/time/topology422. Writes lock and recheck the active account,
preserve raw measurements, record an audit action and update device metadata time.
V016 stores these records with cascading owner/device lifecycle constraints.
Current epochs have an explicit unique active marker, compatible with PostgreSQL
and the H2 validation baseline. Counter declarations are typed serialized metadata.

The registry validates current parent relationships as an acyclic graph and rejects
conflicting parents for aliases of one physical meter. Returned ancestor IDs use a
conservative closure of recorded topology edges: ambiguous/missing/cyclic historical
ancestry is marked incomplete. Aggregation cannot silently use this uncertainty as
independence. Scope responses include owned energy epochs and declarations, without
source configuration/credentials. Supplemental reset declarations can qualify older
readings from the same physical/source identity; historical queries use the freshly
renewed registry snapshot, not reconstructed past metadata visibility.

## Automobile and virtual GPS source

The device catalog includes `VEHICLE` (Automobile). Register using the existing
`POST /devices`, with optional locationId/manufacturer/model. A location is its
organizational base, not the moving GPS position. The virtual GPS sensor is one
`SIMULATOR`/`REST` data source with a `VEHICLE_GPS` simulation profile; no extra
Sensor records or Vehicle aggregate are required. Source token handling is unchanged.

Internal authenticated `GET /internal/devices/{deviceId}/position-source?sourceId=...`
returns deviceId/dataSourceId/sourceId/deviceType/sourceType/protocol, never a
credential. Owners must authorize the device before source resolution; a source
from another device is not resolved. This route is not public through the gateway.

## Internal batch reads

These requests replace one request for every item. Each needs the internal service
token, has a fixed limit and gives every item the answer that the single request gives.

| Request | Limit | Answer |
| --- | --- | --- |
| `POST /internal/devices/position-sources` with `{targets:[{deviceId,sourceId}]}` | 100 targets | `[{deviceId,source}]`, where `source` is the answer of the single read. A target that is not found is left out. |
| `POST /internal/dashboard/readable-resources` with `{deviceIds,locationIds}` and the signed viewer | 500 of each kind | The ids that the viewer may read, in the same form. |
| `POST /internal/accounts/users/lifecycle-statuses` with `{userIds}` | 100 users | The account state of each user. |
| `POST /internal/commercial/simulator-runs/reserve` | 100 runs | A permit or a refusal for each run. A conflict of one run does not affect the others. |

An empty list of targets or a list over the limit gives 422 for the first two requests.

## Vehicle fleet authorization

POST /internal/vehicles/position-sources requires the internal service token and {userId,targets:[{deviceId,sourceId}]}. It validates 1–100 current owner VEHICLE/source bindings before returning {allowed:true}; no credentials or GPS coordinates are returned.


## Telemetry field templates

Owner-authenticated GET/POST `/devices/telemetry-templates`, PUT
`/devices/telemetry-templates/{id}` (expected version), and POST
`/devices/telemetry-templates/assign` manage reusable templates. Another owner's
template is 404; stale edits are 409; invalid policy is 400. Up to 50 templates
per owner and 32 fields per template. Assignment accepts `templateId` (null
restores legacy behavior), `targets: [{deviceId,sourceId}]` or `deviceType` for
all current owned sources of that type (up to 500). Type assignment is an
explicit bulk operation, not an automatic default for future sources. Edits
update assigned sources through the existing transactional source outbox.

Each field contains `path`, `key`, `label`, `type` (number/string/boolean),
`unit`, `store`, `display`. Paths are relative to canonical incoming metrics
(e.g. `transport.destination`), bounded dotted property paths without arrays,
wildcards or executable expressions. Canonical metric keys retain canonical
types/bounds; latitude and longitude must be stored together. Missing values
are omitted, false and zero preserved. Existing history is not deleted. Source
responses include mapping and runtime settings for owner configuration.

## Irreversible device deletion

`POST /devices/{id}/deletion` requires the verified device owner and an explicit
JSON body `{ "deleteHistory": false }` (retain) or `{ "deleteHistory": true }`
(purge). It returns 202 with a deletion receipt: `deviceId`, `name`, `deviceType`,
`deleteHistory`, `status`, `completedSteps`, `lastError`, `createdAt`.
The registry immediately excludes the device from ordinary reads, inventories,
fleet discovery and mutation targets, revokes ingestion credentials, enqueues the standard source runtime-config revocation
for ingestion replicas, and records
a durable cleanup operation. There is no restore or enable operation for a
deleted device. Existing decommission routes keep their retirement semantics.

`GET /devices/deletions` lists the current owner's receipts;
`GET /devices/{id}/deletion` reads one. Foreign resources return 404. Identical
repeated requests return the existing receipt; changing the confirmed history
policy returns 409. A receipt with `PENDING` means accepted cleanup, not completed
erasure. The coordinator records participant progress and retries outages.
An attempt that fails, including the final registry step, moves behind the other
pending deletions, so failing receipts cannot block the queue.
`COMPLETED` is returned only after all required cleanup participants finish.

The console exposes **Удалить устройство** in the upper-right device actions.
Its confirmation defaults to retaining history and navigates to
`/devices/deletions`, also linked from the inventory. Retained measurement history
is owner-readable there, with a UTC time range and metric selector; normal device
controls and new dashboard bindings remain unavailable. Retained access also
requires an active owner account.

Telemetry, analytics, alerts and simulator each close a permanent transactional
write fence. Purge removes their device-owned history, pending payloads and
simulation configuration; the registry row and dependent source records, including
source binding snapshots and mapping receipts, are then physically removed. Retain preserves historical rows behind an irreversible
registry deletion marker. The HSL connector removes only the selected binding
and its private token, preserving other vehicles. Late/replayed event processing
cannot reopen a closed fence. Pending analytics jobs are cancelled and retained
alert inbox entries are made terminal so deletion cannot starve live work queues. Minimal receipts and technical event deduplication
IDs remain for authorization and replay protection. Broker logs, backups and
technical audit follow their existing retention policies.

Shared ML datasets, imported rows or feature snapshots referencing the device
block the analytics purge. The receipt reports the dependency and remains
incomplete until those ML resources are handled through their existing lifecycle;
device deletion never silently changes shared training data.

Internal participants accept `POST /internal/device-deletions/{id}` only with
`X-Internal-Service-Token`. They renew authorization and the immutable history
policy from `GET /internal/device-deletions/{id}` on device-service rather than
trusting a policy or source identifiers supplied by the caller. Cleanup endpoints
are idempotent and have no public gateway route.

Maintenance change-feed requests accept `updatedAfter`, optional `afterId`, and
`limit`. Resume with both the `updatedAt` and `id` of the last returned record.
The order is `(updatedAt ASC, id ASC)`, including timestamp ties. This applies
to both `/internal/maintenance-windows/changes` and
`/internal/maintenance-outcomes/changes`. A timestamp-only request starts after
that entire timestamp; it is not a complete continuation cursor.
