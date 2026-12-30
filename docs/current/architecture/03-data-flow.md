# Data Flow

VoltCanary separates the telemetry data plane from the device/source control
plane. Device ownership, source metadata, source tokens, connector mappings, and
maintenance policy are owned by `device-service`; high-volume telemetry enters
through `ingestion-service` and then moves asynchronously through Kafka.

## Telemetry Flow

```text
HTTP / MQTT / Import / HTTP polling / Modbus TCP / OPC UA / Simulator
        |
        v
ingestion-service adapter boundary
        |
        v
IncomingTelemetryMessage
        |
        v
common ingestion pipeline
        |
        v
telemetry.raw.v1
        |
        v
telemetry-service
        |
        v
TimescaleDB + telemetry.validated.v1
        |
        v
analytics-service <-> private ml-service runtime
        |
        v
anomaly.detected.v1 / threshold.window.v1 / risk-score.changed.v1 plus API-facing recommendations
        |
        v
alert-service
        |
        v
frontend
```

Ingestion success means the reading has passed the ingestion boundary and has
been accepted for Kafka publication. It does not mean telemetry persistence,
analytics, or alert generation has already completed.

## Source Runtime Config Flow

`device-service` is the control-plane owner for data sources. It stores the
source record, protocol/transport/adapter metadata, token hash, versioned
adapter configuration, mapping, credential references, status, and home region.

When source configuration changes, `device-service` publishes:

```text
source.runtime-config.v1
key = dataSourceId
```

Every `ingestion-service` replica consumes this compacted topic with a
replica-specific group and rebuilds a local source read model. The normal
telemetry path resolves source status, device/account identity, adapter type,
mapping, config version, and token hash locally. New or changed sources may fail
closed until the compacted event reaches the local ingestion replica.

Device-service also publishes registry audit/projection events on
`device-registry.changed.v1` for device, location, sensor, data-source, and
analytics-config mutations. No current service in this repository consumes that
topic, so it must not be treated as a runtime dependency for current flows.

## Identity Lifecycle Flow

`identity-service` owns user lifecycle state and publishes:

```text
identity.account-lifecycle.v1
key = userId
```

`device-service` consumes the topic idempotently and updates its local account
lifecycle state. Disabled and deleted accounts are rejected by public device
APIs; deleted accounts additionally trigger device decommissioning and
data-source disable/revoke cleanup while keeping historical registry records.

## Adapter Boundary

All protocol-specific paths normalize into the same canonical model:

- HTTP push and imports route through `HttpTelemetryAdapter`.
- MQTT route ownership stays in `MqttIngress`, while topic and payload mapping
  stay in `MqttTelemetryAdapter`.
- HTTP polling runs as a polling adapter owned by connector runtime leases.
- Modbus TCP runs as a polling adapter; register details stay inside the
  Modbus adapter package.
- OPC UA runs as a subscription adapter; node/session/security details stay
  inside the OPC UA adapter package.

The common ingestion pipeline does not parse MQTT topics, Modbus registers, OPC
UA NodeIds, vendor payloads, or connector-specific session objects.

## Ingestion Pipeline

For each canonical message, the common pipeline:

1. Resolves the source from the local runtime-config read model.
2. Verifies source token hash, source status, device/account association,
   adapter/protocol/transport compatibility, and import mode.
3. Validates timestamps, metric names, values, source lengths, and batch size.
4. Applies rate limits by source, device, account, and client identity.
5. Applies idempotency.
6. Builds `TelemetryReceivedEvent`.
7. Publishes `telemetry.raw.v1` with `deviceId` as the Kafka key.

In multi-replica mode, rate limiting, idempotency, and connector leases use
Redis. Local in-memory implementations are single-instance development
behavior only.

## Telemetry Persistence

`telemetry-service` consumes `telemetry.raw.v1`, defensively validates the event,
stores measurements and quality flags in TimescaleDB, and publishes
`telemetry.validated.v1` through a durable outbox.

Quality state distinguishes duplicate, out-of-order, missing-field,
invalid-value, late-arrival, and unsupported-metric cases. Telemetry reads,
latest readings, metrics, quality summaries, and exports are served from
TimescaleDB through `telemetry-service`; ingestion never owns long-term
time-series storage.

## Analytics And ML

`analytics-service` consumes validated telemetry and calculates baselines,
feature snapshots, anomalies, risk scores, recommendations, predictions, and
recalculation jobs. It owns the API-facing ML lifecycle: dataset versions,
labels, feature snapshots, training run metadata, model registry records, and
deployment policies.

`ml-service` is the private runtime used by analytics-service for fitting,
artifact bundle creation, artifact health, and inference execution. Analytics
must remain resilient when ML is unavailable and use documented fallback
behavior instead of blocking telemetry ingestion.

## Alerts And Maintenance Windows

`device-service` publishes `maintenance-window.changed.v1`. Analytics and alert
services maintain local maintenance read models:

- analytics excludes matching samples from derived calculations when policy
  requires it;
- alert-service suppresses or auto-resolves matching alerts when policy
  requires it.

`alert-service` owns alert lifecycle transitions, channels, preferences and
attempts. Stored rules have independent incident identities. For opted-in
device thresholds, analytics publishes ordered condition changes. The alert
owner checks the rule revision and persists the last observed time together
with each [lifecycle change](../events/alert-events.md#threshold-recovery).

## Failure Handling

VoltCanary assumes at-least-once delivery:

- events carry stable ids, producer metadata, correlation ids, and occurred
  times;
- consumers are idempotent through processed-event or inbox tables;
- outbox workers use row leases and replay stuck rows;
- invalid events go to topic-specific DLQs where implemented;
- Kafka publish failures in ingestion return `503` and release idempotency so
  collectors can retry;
- Redis failures in multi-replica ingestion fail closed instead of silently
  switching to local correctness state.
