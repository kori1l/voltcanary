# Commercial launch decisions

Review date 2026-12-30 UTC. Local development checkout at `3d588532` with
uncommitted changes, Compose and a local review volume. The commit alone
cannot reproduce this run. No hosted candidate, previous deployment digest,
approved feature list, named operator or customer installation was available.
No exception was granted. See the [qualification tasks](../../../openspec/changes/qualify-hosted-commercial-launch/tasks.md)
and [deployment gaps](../../target/production-readiness.md).

| Decision | Shared blockers | Additional evidence required |
| --- | --- | --- |
| Contracted pilot — HOLD | 1–4 below | 5.1–5.2. Agree on customer equipment, route, recipient and support window. Demonstrate reading, deviation, reconnection, false alarm handling, export, handover and termination with documented retention and deletion terms on a copy. |
| Public trial — HOLD | 1–4 below | 6.1–6.2. Demonstrate the full signup, verification and reset journey, throttling, cross-account denial and quota enforcement. Verify simulator expiry, outbound restrictions, spending caps, emergency stop and existing contract traffic under agreed load. |

## Shared evidence

1. Product and operations owners have not approved device count, message rate,
   simultaneous users, latency, availability, retention, recovery time, data
   loss or model spend. All remain blocking. Load testing is explicitly deferred.
2. Operations must pin images, configuration and prior release, enforce the
   feature list on the server, and verify TLS, isolation, secret rotation,
   access revocation, log redaction, detection, escalation and rollback on the
   hosted candidate. Local access checks cover only part of this requirement.
3. Recovery must include the full retained history, credentials and applicable
   models and objects. Verify membership and authorization through restored
   services, then send one controlled notification to an approved test sink
   before allowing delivery. Compare measured recovery time and loss to the
   approved targets. The local drill below covers only database contents.
4. Repeat [connectivity checks](ingestion-connectors.md#local-connectivity-qualification)
   with authenticated desktop and mobile journeys on that build. AI onboarding,
   approved live-provider corpus, first-pass and recovered outcomes, latency,
   cost, provider outage and manual fallback remain unqualified.

## Local evidence and reproduction

Use disposable local data only. Logs under `artifacts/` are local and excluded
from version control. Keep raw logs private. Record sanitized results with
candidate digest, configuration revision, enabled scope, time, operator,
expected and observed values and retest owner before changing either decision.

- Task 6.1. `python scripts/commercial-usage-smoke.py` passed personal and
  organization quota isolation, replay, conflicting requests and atomic CSV
  rejection (`launch-usage.log`). The local Gateway used the existing device
  service. The revised agreement endpoint was tested separately with Spring
  and PostgreSQL. From `backend`, `mvn -pl services/device-service -am test`
  passed 680 tests including dependencies (`launch-device.log`).
- Task 6.1. `scripts/user-identity-docker-smoke.ps1` passed 68 checks with
  two accounts, refresh, Gateway and direct service access (`launch-identity.json`).
  Use loopback HTTP ports 8080, 8082, 8089, 8084, 8085 and 8086 for Gateway,
  Device, Dashboard, Telemetry, Analytics and Alerts respectively.
- Task 6.1. From `backend`, `mvn -pl services/identity-service,services/api-gateway -am test`
  passed 181 tests including dependencies (`launch-auth.log`). These include
  concurrent registration, temporary login lockout, revoked roles, one-time
  reset and verification tokens. The Maven runs share dependencies, so
  their totals overlap.
- Tasks 3.1–3.2. The initial comparison failed on all 22 raw readings from
  five devices. Their source rows and metric rows lacked account IDs
  (`launch-restore.log`). Retain this failure. The writer now propagates the
  event account. Historical rows were left untouched.
- Tasks 3.1–3.2. With the updated local telemetry service, all 17 table
  comparisons passed. The 24 raw readings and corresponding metric data
  matched the source copies, with five distinct device, account and user
  bindings, trial allocations, workspace membership references and linked
  delivery history. Last restored observation 13:39:11.519897 UTC. Container
  startup, restore and comparison took 28.4 seconds excluding capture and
  application recovery (`launch-restore-retest.log`). From `backend`,
  `mvn -pl services/telemetry-service -am test` passed 509 tests including
  dependencies (`launch-telemetry.log`).
- Task 4.1. All 33 local checks passed for HTTP push and polling, MQTT,
  Modbus TCP and OPC UA, including broker restart, rendered Chrome charts
  and local webhook delivery (`launch-connectivity.log`). Devices and
  destinations were simulated. These checks ran before the restore.
- Task 4.1, incident recovery. Run `mvn -pl services/analytics-service,services/alert-service -am test`
  from `backend` with Docker available. The [delivery checks](../flows/notification-delivery-verification.md#delivery-checks)
  cover two JVMs sharing an isolated database, recipient-specific retries,
  duplicate windows and acknowledgments. These fixtures are separate from
  the earlier Compose run. Rebuild both services, provision
  `threshold.window.v1` and its DLQ and run Flyway V033 in alert-service
  before enabling automatic recovery. Repeat the integrated scenario on
  the selected candidate. Include the threshold cursor in the recovery
  comparison alongside the incident, rule revision and delivery receipts.

With the [local connectivity prerequisites](ingestion-connectors.md#local-connectivity-qualification),
run from the repository root in PowerShell 7. Use a fresh UTF-8 log for
each run. The second command needs exactly one fixture per protocol mode.

```powershell
python -u scripts/connectivity/run.py --browser *> artifacts/launch-connectivity.log
if ($LASTEXITCODE -eq 0) {
    python -u scripts/connectivity/restore.py artifacts/launch-connectivity.log
}
```

The drill reads separate consistent snapshots of the local identity, device,
alert and dashboard databases. It restores them into a temporary TimescaleDB
container with networking disabled and no delivery workers. It compares
counts and aggregate row fingerprints for 17 tables, binary copies of readings
and measurements for the five stopped fixtures, device ownership and linked
rules, incidents, channels and prior delivery attempts. Archives stay in memory.
The temporary database and its anonymous volume are removed on exit.
There is no global snapshot or full TimescaleDB restore. The last observed
timestamp of an idle device is not a measure of data loss.

## Rollback and support

Before admission, assign a named release operator, database owner, support
contact, escalation channel and coverage window. Leave admission closed while
any required assignment or test is missing.

1. On ownership mismatch, unexpected delivery, spending breach, missing data
   or a service objective violation, the release operator pauses new admission,
   isolates affected writes and outbound jobs, and preserves redacted evidence.
   Support records affected accounts, timestamps and last confirmed readings.
2. Operations verifies that the previous image and configuration can read the
   current schema. If compatible, restore that revision and verify health.
   Otherwise the database owner restores into an isolated copy, reconciles
   intervening writes and delivery receipts, and approves cutover only after
   checking ownership and loss. Never overwrite the sole live copy.
3. Support reports impact and next update through the agreed customer channel.
   Operations verifies authenticated reads, ingestion, alerts and one test
   delivery before resuming traffic. Record timings, gaps and operator actions.
4. Reopen affected checks after any failure, build, configuration, provider
   or feature change. Preserve the failed result and link fresh evidence.
   Reassess the pilot and public trial independently with their owners.
