# Verify the four launch protocols

[Queue and completion rules](../README.md#execution) · [Design and test data](design.md)

## 1. Inventory supported modes and reproducible fixtures per protocol. Define expected values, timeout and recovery assertions.

- [x] 1.1 Publish a mode matrix with credential mechanism, mapping, direction, supported timestamp policy and connection limits. Identify the owner test fixture per row.
- [x] 1.2 Create reproducible isolated endpoints and expected observations. Define rejection, duplicate, timeout and reconnect assertions before running.

## 2. Run HTTP and MQTT authenticated ingestion, invalid credentials, duplicate delivery and reconnect checks.

- [x] 2.1 Verify authenticated HTTP single and batch ingestion plus supported polling. Check mixed validity, retries and error attribution.
- [x] 2.2 Verify MQTT subscription and topic mapping with authorized credentials. Exercise reconnect, redelivery, wrong scope and malformed payload.

## 3. Run Modbus TCP and OPC UA controlled reads, invalid mapping, access failures, disconnect and recovery checks.

- [x] 3.1 Read known Modbus TCP registers with explicit type, byte and word order. Test invalid register, dropped connection and polling recovery without device writes.
- [x] 3.2 Read known OPC UA nodes using supported trust settings. Verify timestamp and quality handling, failed trust, invalid node and subscription recovery.

## 4. Fix observed failures and verify all four paths through storage, dashboard, rule and delivery. Publish sanitized evidence and private-network guidance.

- [x] 4.1 Run the storage to chart to notification fixture for each mode. Fix regressions in the owning service and rerun affected rows with the same inputs.
- [x] 4.2 Document customer gateway, private network and future collector options. Publish per-mode evidence, unsupported cases and pilot network ownership.


## 5. Complete executable profiles and qualification

- [x] 5.1 Validate source profiles before activation and in ingestion, including credential scope and unsupported options.
- [x] 5.2 Resolve OPC UA endpoint references and browse paths. Enforce mode, policy, trust, application and user identity, rotation and expiry. Verify anonymous, password and X.509 profiles including negative cases.
- [x] 5.3 Isolate MQTT brokers and source ownership. Support TLS and client certificates, retained policy, denied subscriptions, transient failure redelivery and broker state loss.
- [x] 5.4 Bound HTTP responses, support POST bodies and verify credential grants, denial and frozen responses with and without time. Preserve push and batch semantics.
- [x] 5.5 Validate Modbus numeric ranges and uniqueness, reject fictitious authentication, bound the complete read cycle and verify multiword decoding, delayed reads and healthy siblings.
- [x] 5.6 Distinguish transport state, receipt and confirmed observation freshness including missing clocks, replay and late readings.
- [x] 5.7 Update contracts and operator guidance. Run the integrated protocol, storage, chart, rule and delivery matrix and publish measured results and limitations.

### Focused checks during expansion

Source activation tests covered endpoint-only drafts, completion, manual
disable, invalid options, credential mismatches and rejected writes. Both
ingestion and device service enforce the shared profile. The HTTP tests
exercised a frozen payload with and without a timestamp. An ungranted HTTP
header or OPC UA application key failed before opening a connection.

The isolated stack passed 47 checks including fresh timestamps at unchanged
power after reconnection for all five modes. The repeated untimed HTTP
response advanced stored receipt only. A late REST sample was stored and
left the last device observation unchanged. Replayed REST and MQTT samples
left the series unchanged. The Modbus series exposed poll time only.
The SQL contract checks separate server, source, receipt and poll clocks
and isolate accounts, source UUIDs and revisions.

The MQTT run used `scripts/connectivity/secure_mqtt.py` with two independent
Mosquitto 2.0.22 brokers on loopback, separate certificate authorities and
mutual TLS. A third controlled listener returned a negative SUBACK. Two
integration tests passed, including rejection of missing client identity,
foreign trust and a topic outside the assigned source set. A publisher sent
one live QoS 1 message. A temporary pipeline exception forced redelivery
without republication. Retained snapshots did not enter the pipeline.
Restarting one broker with persistence disabled removed its retained data.
The subscriber rejoined and accepted new input. The other broker's session
stayed up. Shutdown completed within the eight-second fixture bound.
The separate 35-test run covered Spring binding, duplicate ownership,
cross-account rejection, topic and payload validation and pipeline outcomes.

The Modbus suite passed eight tests including independent binary samples
for all five numeric types. A loopback server delayed the first response
and stalled the second. The two-second group deadline closed the socket
while a sibling poll succeeded. The integrated fixture now uses two
little-endian words with a nonzero offset. The first expanded matrix verified all three levels.

The HTTP polling and adapter contract suites passed thirteen tests including
a chunked response over 1 MiB and a POST requiring both the exact body
and a granted header. A wrong credential produced ACCESS_DENIED.
These focused checks do not establish end-to-end acceptance of section 5.

The secure OPC UA run used `scripts/connectivity/secure_opc.py`, Milo 1.2.0
and asyncua 1.1.5 on loopback. Four integration tests passed. A real
monitored item returned 301 W via a scoped endpoint reference and a
namespace-qualified browse path. The client used Basic256Sha256 with
SignAndEncrypt for password and user certificate access and Sign for
certificate access. A second user key pair was loaded on reconnect.
An expired identity, mismatched private key, unknown server, wrong
password, unregistered user and cross-account endpoint were rejected.
The previous anonymous qualification is recorded below. Another 27 focused
adapter, credential and supervisor tests passed. The secure fixture tests
session setup and acquisition, not a customer installation. Rotation
requires reopening the session. The server also rejected an unregistered
application even with an authorized user certificate.

### Final qualification for 5.1–5.7

2026-12-30, 15:49–15:52 UTC. Working tree based on `2f372ed5`. Isolated
Compose project with separate Redis, Redpanda, PostgreSQL and TimescaleDB,
Java 21 applications and authenticated gateway. The final candidate included
the Modbus profile cleanup, OPC UA integer range and scaling fix and decimal
source revision serialization. SHA-256 manifest prefixes for classes and
common JARs were `EB61631611D5` (ingestion), `2F2428EEC3F3` (device) and
`7510A1B5D274` (telemetry).

`python scripts/connectivity/run.py --browser` passed 47 checks twice.
The final readback below matched TimescaleDB. Each mode displayed 301,
413 and 1405 W in Chrome. The 1000 W threshold produced one stored alert
and matching webhook per fixture rule, created at or after the spike.

| Mode | Source revision | Clock | Points at delivery | Matched deliveries |
| --- | --- | --- | ---: | ---: |
| HTTP push and batch | 1798645756702666000 | SOURCE | 6 | 1 |
| HTTP polling | 1798645756889838000 | SOURCE | 4 | 1 |
| MQTT | 1798645757030142000 | SOURCE | 4 | 1 |
| Modbus TCP | 1798645772326011000 | POLL | 20 | 1 |
| OPC UA | 1798645787684103000 | SOURCE | 4 | 1 |

The control account retained two 511 W points. Two frozen 301 W readings
without timestamps used RECEIPT and had no device freshness. Stale checks
used eight seconds, polling used two-second timeouts, and each recovery
probe allowed 90 seconds. Redis deduplication was enabled for 24 hours.
Remaining TTLs were 85913–86369 seconds across the two runs. Replay checks
were inside this horizon. MQTT offline delivery preceded republication.

Maven `-am test` passed 404 device tests. A cold Netty start in the
Modbus suite initially consumed part of the two-read time budget.
A separate warmup read now initializes the client before timing the entire
slow group. The full ingestion and telemetry rerun passed 136 and 231 tests
respectively, including H2 and PostgreSQL freshness queries. After the
public revision format change 45 focused device tests passed again.
`python scripts/connectivity/secure_opc.py` and
`python scripts/connectivity/secure_mqtt.py` passed four and two tests
respectively. These secure fixtures cover the adapter and broker boundaries.
The chart and webhook run used anonymous isolated OPC UA and credentialed
MQTT. No customer equipment, production deployment, sustained load or
availability target was evaluated. No unchecked task remains in this change.

## Initial local candidate evidence

2026-12-30 · Working tree based on `8f201478`, local Compose, Java 21 runtime,
Milo 1.2.0, Modbus 2.1.6, Mosquitto 2.0.22, asyncua 1.1.5 and pymodbus 3.8.6.
See the [mode matrix and private network guide](../../../docs/current/operations/ingestion-connectors.md#local-connectivity-qualification)
and [runner](../../../scripts/connectivity/run.py).

- 1.1–1.2 · Independent 301 W, 413 W and 1405 W series. An 8-second stale window, an independent 511 W control account, 2-second poll timeouts and bounded recovery checks. The broker has no published port. Only the designated writer can publish to its exact topic.
- 2.1 · HTTP single retry returned duplicate. A mixed batch produced one duplicate, one forbidden item and one accepted item. Invalid credentials and another account's source token failed. Polling a frozen timestamp produced one stored point and resumed after a stalled endpoint.
- 2.2 · Credentialed subscriber, malformed payload, denied topic, duplicate publication and broker restart exercised. After reconnect the old reading left the series unchanged. A fresh reading arrived. The subscriber counted both duplicates. Broker persistence across data loss remains outside this result.
- 3.1 · The server observed the invalid register request. No partial group reached the chart. After the correction, disconnect and restart the expected UINT16 holding register series returned. No write function was observed.
- 3.2 · The server observed the invalid monitored item. No partial group or insecure fallback was accepted. The anonymous endpoint resumed after server replacement. Unit coverage includes uncertain quality rejection, transfer loss, overflow and retired callbacks. That initial build lacked certificate auth and custom trust lists. See section 5 for the subsequent secure profiles. No customer equipment was contacted.
- The initial backend run passed 393 tests including 115 in ingestion.


### Integrated results for 4.1 and 4.2

`python scripts/connectivity/run.py --browser` against the local Gateway and
existing console. The trial fixtures use the same metric name in different
accounts. Prior to the fix the combined runtime failed OPC UA setup with a
channel FSM linkage error. One cold HTTP request also exceeded the Gateway
timeout after successful publication. Preserve the original payload on retry.

| Mode | Persisted chart observations in the 13:09 UTC run | Recovery and UI | Rule and local delivery |
| --- | --- | --- | --- |
| HTTP push and batch | 4, including two distinct equal-valued observations | 301 → 413 → 1405 W in Chrome | One matching alert and webhook |
| HTTP polling | 3, frozen response deduplicated | Same levels after timeout | One matching alert and webhook |
| MQTT | 3, old delivery did not extend freshness | Same levels after new subscription | One matching alert and webhook |
| Modbus TCP | 10 at delivery check, varies by poll timing | Same levels after read failure | One matching alert and webhook |
| OPC UA | 3 good observations | Same levels after session replacement | One matching alert and webhook |

The receiver checked gateway alert IDs against actual webhook bodies. Chrome
used a separate authenticated context per mode and a bounded chart interval.
The chart API supplied exact values. The SVG check verified distinct plotted
levels, including min/max envelopes. The controlled outage proves a gap in
persisted observations. No completeness guarantee for historical source
transitions is implied.

This completes the controlled fixture scope. Pilot network ownership and
unsupported profiles are listed in the [operator guide](../../../docs/current/operations/ingestion-connectors.md#local-connectivity-qualification).
Repeat on the release candidate after console and onboarding integration.
Production routes and customer-specific trust material require separate pilot
evidence. No hosted deployment or public broker was used.

## Earlier connectivity recheck

2026-12-30 · Ingestion working tree based on `68a06a5b`, existing local
Compose dependencies. The backend reactor passed 402 tests, including 124
in ingestion, with zero skips. Architecture checks passed for 2101 Java
sources. Connector health now exposes a typed failure code and clears it
on recovery. A regression test injects a fake token in an exception and
verifies its absence from the health snapshot.

The MQTT adapter rejects extra topic levels, ambiguous external IDs,
duplicate JSON keys, missing metrics and trailing JSON. The isolated broker
test checks malformed input accounting, subscription recovery and queued
QoS 1 delivery while the subscriber is down. The recovered sample must
retain its original time and survive a duplicate without a second point.

The initial recheck found additional built-in analytics deliveries alongside
the five expected threshold alerts. Each webhook is now checked against
the account, channel and device. Delivery uniqueness is scoped to the
fixture rule and matched against the stored alert ID.

The 14:29 UTC run of `python scripts/connectivity/run.py --browser` passed
37 checks on the rebuilt ingestion service and temporary MQTT replica.
At delivery verification HTTP push had 4 points, HTTP polling 3, MQTT 3,
Modbus TCP 7 and OPC UA 3. All five recovered after the outage, displayed
three distinct levels in Chrome and delivered one matching test alert.
The queued MQTT point arrived before republication with the original
timestamp. The control account retained only its two 511 W observations.

This supports a controlled pilot of the listed profiles. A production
decision still requires testing the actual network, equipment and trust
settings on a single release build. No capacity or availability targets
were evaluated. Broker storage loss and certificate-based OPC UA are
outside this evidence.
