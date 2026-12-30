# Ingestion Connectors

## Local connectivity qualification

Run `python scripts/connectivity/run.py` from the repository root with the
default local Compose app running from the build under test. The runner starts
a temporary MQTT-only ingestion replica and a private test broker. Polling and
OPC UA remain on the existing ingestion service. It creates trial accounts,
devices, source records, alert rules and local webhook history. Use a
disposable stack. No equipment or customer notification addresses are needed.
The runner does not publish fixture ports to the host.

For UI evidence install Playwright 1.56.0 into a local Python environment
with Chrome available and run `python scripts/connectivity/run.py --browser`.
The driver opens a separate headless context per trial, signs in through the
console at `http://localhost:3000` and checks the rendered telemetry series.
The default run needs only Python 3.10+, Docker Compose, the default
`voltcanary_default` network and access to the Gateway and ingestion health
ports. The MQTT replica builds from the working tree. Rebuild the ordinary
Compose services first when their sources have changed.

For a separate local stack, set `CONNECTIVITY_PROJECT` to the Compose project,
`CONNECTIVITY_GATEWAY` to the loopback gateway URL using `127.0.0.1` and
`CONNECTIVITY_HEALTH_URL` to the ingestion health endpoint. An optional
`CONNECTIVITY_COMPOSE_OVERRIDE` must define the prebuilt ingestion command
used for both replicas. The browser still loads the local console and maps
its gateway port to the isolated API in that Chrome process only.

The fixture supplies 301 W, interrupts the endpoints and holds observation
time fixed through an 8-second test window. After reconnect it supplies
413 W and then 1405 W. The last value exceeds the 1000 W test rule.
The runner checks the three levels on the chart API and matches the
account, device, rule, channel and alert IDs to the local webhook.
It requires one delivery per fixture rule. Built-in analytics may send
additional alerts. Every received webhook must match its channel owner
and device.
The invalid-register and missing-node cases intentionally produce protocol
errors. Expect a PASS for each mode and a successful process exit. Counts
may vary for periodic Modbus reads. Sources, rules and channels are disabled
after the scenario. History remains available to the isolated browser check.
The fixture window is independent of real equipment cadence and alert policy.

The MQTT test restarts the temporary broker and verifies resubscription.
It then stops only the temporary subscriber, publishes 413 W with QoS 1
and restarts that subscriber with its original client ID. The queued point
must appear before the publisher retries. The retry must increment the
duplicate counter and leave exactly one 413 W point at the original time.
This tests session retention while the broker stays up. Broker disk recovery
requires separate evidence.

| Mode and direction | Authentication and mapping | Time and limits | Fixture |
| --- | --- | --- | --- |
| HTTP single and batch, inbound | Source bearer token, device and external source ID, metrics object | Payload timestamp, default 500 readings per batch and 100 metrics per reading | `scenarios.py` REST single, retry and mixed batch |
| HTTP polling, outbound | GET or POST, optional exact-URL credential grants, JSON metric paths | ISO timestamp path, receipt fallback on missing/null, one poll per source, default timeout 5 s | `endpoints.py` HTTP handler |
| MQTT, outbound subscriber | Broker credentials, TLS or mutual TLS, topic ACLs and disjoint source assignments | Payload timestamp, stable subscriber per broker, QoS 1 request | `run.py` Mosquitto and `secure_mqtt.py` isolated brokers |
| Modbus TCP, outbound reads | Private route, host, port and unit ID, holding/input registers with explicit type and byte/word order | Poll start, one client per poll, one timeout for connection and all reads, default 5 s | `endpoints.py` two holding registers, UINT32 with little-endian bytes and words |
| OPC UA, outbound subscription | Exact policy and mode, anonymous, username or X.509 with separate application identity, node ID or browse path | Source or server time with receipt fallback, or explicit receive time. One session per active source, queue size 1–10000 per item | `endpoints.py` anonymous server and `secure_opc.py` certificate fixture |

The connector pools below apply to outbound polls and OPC UA. HTTP push and
each configured MQTT session have separate execution paths. Check the
[MQTT session contract](../integrations/mqtt-ingestion.md) before enabling it.
HTTP fallback and register poll time prove when the platform sampled the
endpoint. They cannot establish device age. A quiet OPC UA subscription
requires independent liveness evidence. Neither a lease nor a duplicate
advances an observation timestamp.

For a pilot the customer network administrator owns the route and permitted
destination list. Prefer a customer gateway forwarding authenticated HTTP or
MQTT when the platform cannot reach equipment. For direct polling the
platform operator verifies private routing, endpoint grants, trust and
read-only permissions with the equipment owner. Do not expose industrial
listeners publicly. An outbound site collector remains a future option.
Record the actual route, owner, build, policy and recovery observations
separately for every pilot. The local anonymous OPC UA profile proves no
certificate-based deployment.

Active connector sources run inside `ingestion-service` after local lease
ownership is acquired. HTTP polling, Modbus TCP, and OPC UA connector failures
are isolated per source; one failing source must not stop ingestion for other
sources.

In connector health details, use `state`, `consecutiveFailures`,
`lastFailureAt` and `nextAttemptAt` to track recovery. The former free-text
`message` field has been replaced by `failureCode`. Codes include
`ACCESS_DENIED`, `TIMEOUT`, `INVALID_CONFIGURATION_OR_DATA`,
`ENDPOINT_REJECTED`, `RESPONSE_TOO_LARGE`, `SUBSCRIPTION_LOST` and `OPERATION_FAILED`.
The code clears when the connector returns to RUNNING. Exception messages
can contain credentials or endpoint details and are excluded from this view.

Connector ownership is fenced. Redis-backed leases store owner identity plus a
generation, and in-memory local leases use the same contract. Renew, release,
polling publication, and subscription forwarding must use the current
generation. Command-capable adapters remain disabled until their command
boundary can require current fenced ownership.

Work runs on bounded independent pools. `app.ingestion.connector-runtime`
defaults to `work-concurrency: 8`, `heartbeat-concurrency: 4` and
`work-queue-capacity: 128` (capacity per pool). Thread counts must be 1–128;
queue capacity must be 1–4096. A saturated work queue defers that source to
another tick; it does not execute network I/O on the scheduler or heartbeat
thread. A blocked poll occupies one work slot while other slots serve other
sources and the heartbeat pool renews leases. Choose concurrency and tick/TTL
budgets for the deployed source count and Redis latency.

Only one work item per data source may run or wait in the queue. Replacement
configuration waits for the previous work item to finish setup/cleanup before
starting its own adapter session. Stopped generations drop late results and
subscription callbacks. Heartbeats continue between polling deadlines and
during polling I/O; failure to renew drops local publication authority.

## Credential Grants

For a new managed endpoint, create an incomplete disabled source first and
use its UUID for the deployment grant. Complete the profile after provisioning.
An explicit owner disable survives a configuration edit. A malformed update
leaves an existing valid source unchanged.

For outbound connectors the runtime health snapshot reports session or poll
state and `lastSuccessAt`. The separate `lastReceiptAt` and `lastReceiptClock`
describe the latest sample seen before pipeline admission. Even a duplicate
can reach this stage. Use the [freshness query](../api/telemetry-api.md#get-telemetrydevicesdeviceidfreshness)
to confirm persisted data for the current source revision. Treat missing
device time as unknown and monitor poll cadence separately.

Credential resolution is denied by default. A source's `credentialReferences`
select opaque names; they do not authorize reading process environment variables
or system properties. Operators grant each reference to one account, source and
exact destination URI in ingestion-service's external application configuration:

```yaml
app:
  ingestion:
    credentials:
      grants:
        - account-id: 11111111-1111-1111-1111-111111111111
          data-source-id: 22222222-2222-2222-2222-222222222222
          endpoint: opc.tcp://plc-1.internal:4840
          reference: credential:opcua-user
          environment-variable: OPCUA_USER
```

Only the deployment names the environment variable. Repeat the grant for the
password reference. Account, source, reference or destination mismatches deny
resolution. Existing `env:` names require an explicit matching grant too; `sys:`
is never implicitly resolved. Grant changes require a service configuration
reload/restart. Never put secret values in source configuration or grant metadata.

For HTTP polling, `method=POST` accepts a static UTF-8 `requestBody` up to
64 KiB. Set the matching Content-Type in `headers`. Keep credentials out of
the body. GET rejects nonempty bodies. The 1 MiB response limit includes
chunked transfers. The timeout covers both headers and response completion.

HTTP polling uses `adapterConfig.credentialHeaders`, for example
`{"Authorization":"sensor"}`, with
`credentialReferences.sensor=credential:sensor`. Inline sensitive HTTP headers
are rejected. The grant must match the complete polling URL, including its path.
Credential-bearing endpoints must not contain URI user information.

## Modbus TCP Source Configuration

Use `adapterType=GENERIC_MODBUS_TCP`, `protocol=MODBUS_TCP`, `transport=TCP`,
`adapterConfigSchemaVersion=v1`, and `mappingSchemaVersion=v1`.

Adapter config:

```json
{
  "host": "plc-1.internal",
  "port": 502,
  "unitId": 1,
  "pollingInterval": "5s",
  "timeout": "2s",
  "timestampPolicy": "POLL_TIME"
}
```

Register mapping:

```json
{
  "registers": [
    {
      "metric": "activePowerW",
      "function": "HOLDING_REGISTER",
      "address": 0,
      "dataType": "FLOAT32",
      "scale": 1,
      "offset": 0,
      "unit": "W"
    }
  ]
}
```

Classic Modbus TCP has no Basic Auth. Use a private route or a site gateway
with read-only access. The adapter rejects `basicAuth`, duplicate metric
names and register spans outside 0–65535. A timed-out read discards the
whole group. Poll start and receipt are separate timestamps. Neither
establishes when the device changed the register.

## OPC UA Source Configuration

Use `adapterType=GENERIC_OPC_UA`, `protocol=OPC_UA`, `transport=TCP`,
`adapterConfigSchemaVersion=v1`, and `mappingSchemaVersion=v1`.

Adapter config:

```json
{
  "endpointUrl": "opc.tcp://plc-1.internal:4840",
  "securityPolicy": "Basic256Sha256",
  "securityMode": "SignAndEncrypt",
  "authenticationMode": "USERNAME",
  "sessionTimeout": "30s",
  "publishingInterval": "1s",
  "samplingInterval": "250ms",
  "queueSize": 10,
  "timestampPolicy": "SOURCE_TIME"
}
```

Node mapping:

```json
{
  "nodes": [
    {
      "metric": "activePowerW",
      "nodeId": "ns=2;s=Line1.Power",
      "dataType": "DOUBLE",
      "scale": 1,
      "offset": 0,
      "unit": "W"
    }
  ]
}
```

For `Basic256Sha256`, use `SignAndEncrypt` (default) or explicitly select
`Sign` for a signed channel without message confidentiality. The endpoint
URL, mode and policy must all match discovery. Use `None` only for the
isolated anonymous fixture. The source's `credentialReferences` contains
the following deployment-granted references.

| Scope | Required references |
| --- | --- |
| Secure application channel | `applicationCertificate`, `applicationPrivateKey`, `trustList` |
| USERNAME user | `username`, `password` |
| CERTIFICATE user | `clientCertificate`, `privateKey` |

Supply PEM certificate chains leaf first and a PKCS#8 RSA private key
of at least 2048 bits via the granted environment variables. Include the
application URI in the application certificate SAN. Supply the trusted
server certificates or roots as a PEM bundle. Check validity periods,
server name and application URI before rollout. Rotate by granting new
references and replacing the source configuration to reopen the session.
Changing an environment variable requires restarting the service.

For a managed endpoint, replace `endpointUrl` with `endpointReference`.
Configure the matching entry under `app.ingestion.credentials.endpoints`
with `account-id`, `data-source-id`, `reference` and `endpoint`. Secret
grants still require the resolved endpoint URI. A node can use a
`browsePath` relative to Objects, for example `2:Line1/2:Power`, instead of
`nodeId`. With `namespaceUri`, unqualified path elements use the session's
current namespace index. A partial, ambiguous or remote result fails setup.

Run `python scripts/connectivity/secure_opc.py` with asyncua 1.1.5,
cryptography and Maven available. The loopback server creates ephemeral
credentials. Expect a certificate trust error during its rejection case.
Check the final Maven result before reporting success.
Store only granted references such as `credential:opcua-user` and
`credential:opcua-password`. Do not store raw usernames, passwords, private keys,
or certificates in source config.

## Failure Modes

Malformed mappings fail during configuration. Node resolution requires a
session. Failed node setup prevents partial publication and is reported in
per-source connector health. Endpoint failures, session loss, authentication
failure, and certificate/trust failures move the source through connector
backoff and reconnect without affecting other sources.

An explicitly requested OPC UA security policy must match the advertised policy
URI exactly. If no matching endpoint exists, connection fails; another policy
is not selected. Partially established sessions are disconnected after setup
failure. Runtime ticks renew ownership even between polling deadlines, including
quiet subscriptions.

Lease loss, source disable, and config replacement close the local OPC UA
session immediately. After lease loss, the replica that lost ownership must
stop emitting telemetry for that source; a future owner starts a new session
from the latest runtime config.

## Connector Addresses

The connectors check the host of HTTP polling, Modbus TCP and OPC UA sources
before each connection. Loopback, private, link-local, multicast and other
non-public addresses are refused with `ADDRESS_NOT_ALLOWED`. Every address that
the name resolves to must be allowed.

`INGESTION_CONNECTOR_ALLOWED_NETWORKS` lists permitted private networks as
comma-separated CIDR blocks. It is empty by default and in the Kubernetes base.
Local Compose permits `172.16.0.0/12` for its fixtures. Do not copy that value
to a shared deployment.

The client resolves the name again when it connects. A hostile DNS server can
change its answer in between. For a public deployment also restrict outbound
traffic at the network level.

## Verification

Run the ingestion-service module tests after connector changes:

```powershell
cd backend
mvn -pl services/ingestion-service -am test
```

Run OpenSpec validation before closing the active change:

```powershell
npm run openspec:validate
```

## Horizontal Ingestion Smoke

Use the horizontal scale smoke before enabling or changing multi-replica
ingestion deployments:

```powershell
powershell -ExecutionPolicy Bypass -File scripts/ingestion-horizontal-scale-smoke.ps1 -StartStack -CiMode -TimeoutSeconds 600
```

The smoke starts two local `ingestion-service` replicas on host ports `18083`
and `18084`, shares Redis and Redpanda, publishes source runtime config, and
writes a concise JSON summary to
`artifacts/ingestion-horizontal-scale-summary.json`. Generated `artifacts/`
files are local evidence and are not committed by default.

Required shared dependencies:

- Redpanda/Kafka with `telemetry.raw.v1` and compacted
  `source.runtime-config.v1`.
- Redis for idempotency keys, rate-limit counters, and connector leases.
- `INGESTION_MULTI_REPLICA_MODE=true`,
  `INGESTION_IDEMPOTENCY_REDIS_ENABLED=true`,
  `INGESTION_RATE_LIMIT_REDIS_ENABLED=true`, and
  `INGESTION_LOCAL_CORRECTNESS_STATE_ENABLED=false`.

Expected results:

- HTTP push telemetry is accepted through either replica.
- Duplicate telemetry sent to another replica is counted once.
- Rate-limit counters are shared across replicas.
- Exactly one replica owns each active connector source lease.
- A stale owner generation cannot continue polling or forwarding subscription
  telemetry after failover.
- A surviving replica acquires ownership after the owner process stops.
- `telemetry.raw.v1` records are keyed by `deviceId`.

Troubleshooting:

- If both replicas reject startup in multi-replica mode, verify Redis is
  reachable and the Redis-backed idempotency/rate-limit flags are enabled.
- If a restarted replica does not know a source, verify
  `source.runtime-config.v1` exists, is compacted, and consumers use
  replica-specific groups so each replica replays the source read model.
- If two replicas report `ownsConnectorLease=true` for the same
  `dataSourceId`, treat it as an architecture failure; do not increase the
  lease TTL to hide overlapping ownership.
- If failover is slow, compare the configured connector tick interval and lease
  TTL with the observed Redis lease key expiry.
