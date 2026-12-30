# Ingestion API

Source runtime status includes account and device authority: only enabled ACTIVE
sources with ACTIVE accounts and devices accept telemetry. Account/device
lifecycle transitions publish a newer configuration revision in the owner
transaction; cold recovery applies the same effective status. Re-enabling an
owner preserves independent source disable/revocation. Warm caches receive these
changes asynchronously through `source.runtime-config.v1`.

Telemetry ingestion endpoints and contracts.

## Authentication

Collectors submit the source ingestion token as `Authorization: Bearer <token>`.
Ingestion resolves source identity from its local `source.runtime-config.v1`
read model, compares only the token hash, and verifies that the token belongs to
the submitted `sourceId` and `deviceId`. The populated request path does not call
`device-service` for normal source validation. A cache miss can recover a source
through authenticated internal owner lookup without forwarding the raw token.
The response must supply a positive `configVersion`; recovery and event updates
atomically retain the newest revision. Missing/invalid owner metadata fails
closed. Delayed CREATE events cannot overwrite newer recovered credentials,
and a newly rotated owner credential can supersede an older cached revision.

## POST /ingestion/readings

Accepts one realtime telemetry reading.

```json
{
  "deviceId": "0c0b7053-5b17-45cb-a631-fb56ca443a8a",
  "sourceId": "plug-001",
  "timestamp": "2026-05-12T12:30:00Z",
  "metrics": {
    "activePowerW": 840.2,
    "voltageV": 230.1,
    "currentA": 3.65,
    "energyWh": 12450.7,
    "rssi": -61,
    "relayState": "ON"
  }
}
```

Response `202`:

```json
{
  "status": "accepted",
  "acceptedCount": 1,
  "duplicateCount": 0,
  "rejectedCount": 0,
  "eventId": "6db569b2-f533-4973-bdff-2456a4f1f0a4",
  "items": []
}
```

Duplicates return `202` with `status=duplicate` and `duplicateCount=1`.
Temporary Redis or broker failures return `503` and can be retried.

## POST /ingestion/readings/batch

Accepts realtime telemetry readings with partial-success semantics.

```json
{
  "readings": [
    {
      "deviceId": "0c0b7053-5b17-45cb-a631-fb56ca443a8a",
      "sourceId": "plug-001",
      "timestamp": "2026-05-12T12:30:00Z",
      "metrics": { "activePowerW": 840.2 }
    }
  ]
}
```

The response includes `acceptedCount`, `duplicateCount`, `rejectedCount`, and
per-item `status`, `eventId`, and `reason`.

## Import Endpoints

`POST /ingestion/imports/readings` and
`POST /ingestion/imports/readings/batch` accept historical imports. They use the
same request and response contracts but bypass the realtime backfill-age limit.
Collectors should use explicit import/backfill source identities so downstream
telemetry can quality-flag historical data.

## Validation

Supported numeric metrics are `activePowerW`, `voltageV`, `currentA`,
`energyWh`, `rssi`, `temperatureC`, `vibrationMmS`, `runtimeHours`,
`powerFactor`, and `frequencyHz`. `relayState` is allowed as a non-numeric
companion field. Unknown metric names, non-finite values, out-of-range values,
invalid timestamps, excessive metric counts, excessive batch sizes, and
oversized source or metric names return `400`.

## MQTT Collectors

MQTT collectors publish JSON payloads with `timestamp` and `metrics` to
`voltcanary/sources/{sourceId}/telemetry`. Source resolution and validation use
the same local runtime-config read model as HTTP. Unsupported topics and
malformed payloads are rejected at the MQTT adapter boundary before the common
pipeline runs.

## HTTP Polling Sources

Device source reads return `configVersion`. Validate HTTP polling, Modbus TCP,
MQTT and OPC UA profiles on create and update. Invalid options or mismatched
credential references fail with HTTP 400. An endpoint-only draft stays disabled
until a complete update, subject to the owner's enable setting. Ingestion
rechecks the profile and deployment grants before use. A change of revision
during sampling prevents admission under a different configuration.

Polling accepts GET and POST with an optional static UTF-8 `requestBody`
on POST only (64 KiB maximum). Keep credentials out of the body. Responses
are limited to 1 MiB including chunked bodies. The timeout includes body reads.

HTTP polling sources use `adapterType=GENERIC_HTTP_POLLING`, `protocol=HTTP`,
and `transport=HTTP` in `source.runtime-config.v1`. They are active connectors:
the connector runtime owns lease acquisition, scheduling, retry/backoff, and
health state; the adapter only executes the HTTP request and maps the response
into canonical telemetry.

Adapter config schema `v1`:

```json
{
  "method": "GET",
  "url": "https://collector.example.com/devices/plug-001/latest",
  "pollingInterval": "30s",
  "timeout": "5s",
  "headers": {
    "Accept": "application/json"
  },
  "credentialHeaders": {
    "Authorization": "apiToken"
  }
}
```

`credentialHeaders` maps outbound header names to keys in
`credentialReferences`; the referenced value is resolved by the ingestion
credential provider. Opaque names require a unique environment variable
grant scoped to the account, source and target URL. A reference alone
cannot select environment variables or system properties. Raw credentials must not be
embedded in `adapterConfig`, `mapping`, or source metadata.

Mapping schema `v1`:

```json
{
  "timestampPath": "sampledAt",
  "metrics": {
    "activePowerW": "payload.power",
    "voltageV": "payload.voltage"
  }
}
```

Paths are dot-separated JSON object paths. If `metrics` is omitted, the
response must contain a top-level `metrics` object. If `timestampPath` is
missing in the response, ingestion uses the poll receive time as `occurredAt`.
The adapter emits only mapped metrics plus bounded metadata such as endpoint
host and HTTP status; it does not publish raw response bodies to
`telemetry.raw.v1`.

HTTP non-2xx responses, invalid config, unresolved credential references,
malformed JSON, missing mapped fields, and timeout or connection failures are
reported as per-source connector failures. The connector runtime applies
backoff and keeps other sources running independently.

## Internal Adapter Boundary

External HTTP and MQTT contracts remain stable, but both ingress paths must
produce canonical `IncomingTelemetryMessage` before validation, idempotency,
rate limiting, and Kafka publication run. The canonical model distinguishes
`occurredAt` from `receivedAt` and stores adapter/protocol/transport details in
`TelemetryOrigin` plus bounded request metadata in `IngestionContext`.

HTTP endpoints route through `IngressOrchestrator` and the registry-backed
inbound dispatcher. The dispatcher resolves `GENERIC_HTTP_PUSH` by
`adapterType`, `protocol=REST`, `transport=HTTP`, and inbound capability, then
the HTTP adapter maps request DTOs, `Authorization: Bearer <token>`,
`X-Correlation-Id`, `X-Forwarded-For`, and import mode into the canonical
message. Batch endpoints map every reading through the same dispatcher path
before the common pipeline applies validation, duplicate detection, rate
limiting, and event publication.

MQTT transport routes through `MqttIngress`, which owns broker connection
lifecycle and subscription callbacks, and resolves `GENERIC_MQTT` through the
same inbound dispatcher. `MqttTelemetryAdapter` owns MQTT topic resolution and
payload mapping, then emits canonical `IncomingTelemetryMessage` with
`TelemetryOrigin` set to `adapterType=GENERIC_MQTT`, `protocol=MQTT`,
`transport=MQTT`, and metadata containing the MQTT topic when available. MQTT
ingress records adapter-scoped metrics for accepted messages, unsupported
topics, invalid payloads, broker reconnects, and pipeline rejections.

HTTP polling routes through the connector runtime after the source lease is
owned locally. `HttpPollingTelemetryAdapter` registers manifest
`generic-http-polling` with polling capability and maps successful JSON
responses into `IncomingTelemetryMessage` using the source runtime mapping.
Instances that do not own the lease do not poll the endpoint for that source.

## Modbus TCP Sources

Modbus TCP sources use `adapterType=GENERIC_MODBUS_TCP`,
`protocol=MODBUS_TCP`, and `transport=TCP` in `source.runtime-config.v1`. They
are polling connectors. `device-service` stores source mapping, adapter config,
credential references, home region, and monotonic config version on the data
source record and publishes those values without raw credentials.

Register mappings live in `mapping.registers`; endpoint and polling settings
live in `adapterConfig`. Modbus TCP has no application credentials in this
profile. Leave `credentialReferences` empty and secure the network route.
Register addresses,
function codes, byte order, and protocol errors stay inside the Modbus adapter;
the common pipeline receives only canonical telemetry.

OPC UA sources use `adapterType=GENERIC_OPC_UA`, `protocol=OPC_UA`, and
`transport=TCP` in `source.runtime-config.v1`. They are subscription connectors:
the connector runtime owns lease acquisition, reconnect/backoff, config
replacement, disable handling, and health state; the adapter owns session
mechanics and node-to-metric mapping.

Adapter config schema `v1`:

```json
{
  "endpointUrl": "opc.tcp://plc-1.internal:4840",
  "securityPolicy": "Basic256Sha256",
  "authenticationMode": "USERNAME",
  "sessionTimeout": "30s",
  "publishingInterval": "1s",
  "samplingInterval": "250ms",
  "queueSize": 10,
  "timestampPolicy": "SOURCE_TIME"
}
```

`authenticationMode` is `ANONYMOUS`, `USERNAME`, or `CERTIFICATE`. Username auth
requires `credentialReferences.username` and `credentialReferences.password`.
Certificate auth requires `credentialReferences.clientCertificate` and
`credentialReferences.privateKey`. With `Basic256Sha256`, grant
`applicationCertificate`, `applicationPrivateKey` and `trustList` separately.
`securityMode` defaults to `SignAndEncrypt` on this profile. Explicit `Sign`
is supported. The `None` policy accepts anonymous access only. A managed
`endpointReference` may replace the URL under a unique account and source
[deployment grant](../operations/ingestion-connectors.md#opc-ua-source-configuration).
Raw secrets and certificates must not be
embedded in `adapterConfig`, `mapping`, or source metadata.

Mapping schema `v1`:

```json
{
  "nodes": [
    {
      "metric": "voltageV",
      "nodeId": "ns=2;s=Line1.Voltage",
      "dataType": "DOUBLE",
      "scale": 0.1,
      "offset": 0,
      "unit": "V"
    }
  ]
}
```

Each node mapping must include `metric` and either `nodeId` or `browsePath`.
The adapter emits canonical metric names and bounded origin/context metadata;
NodeIds, browse paths, sessions, subscriptions, and security classes do not
enter the common pipeline. Session loss, endpoint failure, auth or certificate
failure, invalid mapping, lease loss, and config replacement are reported as
per-source connector health. Lease loss, source disable, and config replacement
close the local session and stop telemetry emission from that replica.

## Configuration

Important properties:

- `app.ingestion.kafka-publish-enabled` / `APP_KAFKA_PUBLISH_ENABLED`
- `app.ingestion.kafka-ack-timeout`
- `app.idempotency.redis-enabled`
- `app.ingestion.idempotency-ttl` / `INGESTION_IDEMPOTENCY_TTL` (default `24h`)
- `app.ingestion.idempotency-lease` / `INGESTION_IDEMPOTENCY_LEASE` (default `30s`)
- `app.ingestion.multi-replica-mode`
- `app.ingestion.local-correctness-state-enabled`
- `app.ingestion.max-metrics-per-reading`
- `app.ingestion.max-readings-per-batch`
- `app.ingestion.max-source-id-length`
- `app.ingestion.max-metric-name-length`
- `app.ingestion.rate-limit-enabled`
- `app.ingestion.redis-rate-limit-enabled`
- `app.ingestion.rate-limit-window`
- `app.ingestion.source-requests-per-window`
- `app.ingestion.device-requests-per-window`
- `app.ingestion.account-requests-per-window`
- `app.ingestion.ip-requests-per-window`
- `app.ingestion.backpressure-enabled`
- `app.ingestion.backpressure-cooldown`
- `app.ingestion.audit-capacity`

## Scaling And Failure Policy

`app.ingestion.multi-replica-mode=true` is the production-like mode. In this
mode, ingestion requires Redis-backed idempotency and Redis-backed rate limiting
at startup. If Redis becomes unavailable during request processing, ingestion
fails closed with `503` instead of silently switching to local counters or local
duplicate detection. The `ingestionCorrectnessState` health contributor and
`voltcanary.ingestion.correctness.state` metric label the active mode as
`shared-redis` or `local-only`.

In-memory idempotency and rate-limit counters are only allowed for explicit
single-instance/local development by setting
`app.ingestion.multi-replica-mode=false`,
`app.ingestion.local-correctness-state-enabled=true`,
`app.idempotency.redis-enabled=false`, and
`app.ingestion.redis-rate-limit-enabled=false`.

Kafka publication to `telemetry.raw.v1` waits for broker acknowledgement within
`app.ingestion.kafka-ack-timeout`. Before publication, ingestion retains the original
`TelemetryReceivedEvent` envelope under a SHA-256 identity of its stable content,
including account, processing generation and source-schema pins. Object key order
and equivalent numeric representations do not change the identity. Event ID,
receive time and correlation ID are excluded from identity, but retained in the
original envelope for exact replay.

The delivery record distinguishes `PENDING` from `PUBLISHED`. A concurrent request
for a pending reading returns `503`; it is not acknowledged as a duplicate. Only a
broker acknowledgement followed by completion of the owning delivery lease marks
the record published. Completion drops the retained payload and keeps only a compact
identity marker until its retention expires. A failed or uncertain attempt releases ownership while
retaining the original envelope. After a process crash, another attempt can acquire
the expired lease and publish that same event, including its original ID and payload.
Old owners cannot complete or release a newer owner's lease.

Retention must exceed the delivery lease, which must exceed the Kafka acknowledgement
timeout. Recovery requires a sender retry within the retained identity window;
there is no autonomous delivery worker. An uncertain broker result can cause exact
event replay, so downstream event-ID deduplication remains mandatory. Redis
persistence/availability determines survival of delivery records across Redis
failures. Local single-instance storage expires records but does not survive a
process restart.

Publish failures return `503` and open the configured backpressure cooldown so
subsequent ingress is rejected instead of buffering telemetry without bounds.

Source runtime configuration is served from the local
`source.runtime-config.v1` read model. If the stream is lagging, previously
known active sources can continue ingesting, while newly created or changed
sources may fail closed until their compacted config event reaches the
ingestion instance.

Connector leases include an owner and fencing generation. Renew, release,
polling publication, and subscription forwarding require the current generation;
a stale owner after failover cannot continue publishing through an old lease.

## GPS metrics

The existing HTTP telemetry envelope supports paired `latitude` and `longitude`
(finite degrees, [-90,90] and [-180,180]), optional `speedKmh` ([0,300]) and
`headingDeg` ([0,360)). Each pair belongs to one source/timestamp message.
Missing counterparts, nonnumeric/nonfinite values and invalid ranges return400;
telemetry independently validates broker input. Existing source-token resolution,
idempotency and v1 event envelope remain in effect. Simulator GPS uses this same
HTTP ingress, never direct database/Kafka publishing.

## Optional vehicle readings

Accepted GPS messages may include ignition (integer0/1), fuelPercent (finite0–100), odometerKm (finite0–10000000). Invalid optional vehicle fields reject the GPS envelope atomically. Appliance envelopes remain compatible.


## Observed transport context

GPS telemetry may include metrics.transport: a bounded object with routeId (128 chars), routeShortName (64), direction (1/2), destination (200), nextStopId (128), scheduleDeviationSeconds (integer -86400..86400), doorsOpen (boolean), accelerationMs2 (-30..30 finite), scheduledStart (HH:mm), locationSource (GPS/ODO/MAN/DR/N/A). Unknown keys/types, control characters or unbounded values reject the context. A GPS coordinate pair is required. Context is retained in valid raw readings and accepted position snapshots, exposed as point.transport in latest/history/recordings/fleet reads, and excluded from numeric normalized measurements and telemetry.validated.v1 metrics. Older positions return null. Missing fields are not carried forward. Existing tenant/source authorization and observation timestamps are unchanged.


## Configured source field selection

Assigned field templates are snapshotted into `mapping.telemetryPolicy` and
`mapping.telemetryTemplateId`. Source authentication resolves current mapping
from runtime events or the reconciled internal registry, including after
restart. Structural envelope validation precedes authentication; selection
and strict value/GPS validation precede idempotency and accepted publication.
Only stored selected values are copied into the accepted event. Empty selected
observations return a filtered accepted result without publishing a reading.
Sources without a policy retain legacy validation and normalization.

Selected values carry bounded descriptors under `metrics.configuredFields`:
`key: {value,type,label,unit,display}`. Up to 32 fields; keys up to 64 characters,
labels 80, units 24, strings 512 without control characters; numeric values
must be finite within +/-1e12, and booleans are strictly typed. Numbers already
using canonical keys also retain canonical bounds. Filtering removes disabled
fields from raw, numeric and position storage, after configuration propagation.
The incoming adapter still determines which canonical fields are available.

On a cold cache miss the source resolver reads the protected internal registry
by token prefix or external ID, then performs the normal hash/device/source/
protocol checks. Only the prefix and internal service credential are sent; raw
source keys are not forwarded. Registry failures return 503 without falling
back to permissive storage. Existing newer runtime events win over cache-miss
responses. HTTP filtered results use status filtered and eventId null; batch
items also expose filtered status, with acceptedCount counting acknowledged
requests rather than published events.
