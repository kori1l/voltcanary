# Hosted pilot and public trial

[Queue and completion rules](../README.md#execution) · [Design and test data](design.md)

[Local evidence, decision records and rollback procedure](../../../docs/current/operations/commercial-launch.md)
cover the 2026-12-30 review. Both decisions remain on hold. Tasks 3.1–3.2,
4.1 and 6.1 have partial local evidence only. Load testing is deferred.

## 1. Freeze candidate scope and approved measurable targets. Record dependency evidence and disabled features.

- [ ] 1.1 Collect owner-approved traffic envelope, spend cap, latency, availability, retention, recovery time and data loss targets. Mark missing values as blockers.
- [ ] 1.2 Freeze deployment digest, dependencies, feature allowlist and prior release. Link each shared requirement to test evidence and a responsible operator.

## 2. Verify immutable deployment, TLS, secret rotation, network isolation, access revocation, monitoring, escalation and rollback in a representative environment.

- [ ] 2.1 Deploy to an isolated representative environment. Verify TLS, network exposure, secret rotation, revocation, backend feature gates and redacted logs.
- [ ] 2.2 Trigger controlled service degradation and verify detection, escalation and operator action. Rehearse rollback including database compatibility.

## 3. Restore a backup into a clean environment and compare ownership, telemetry, rules, incidents and delivery settings. Record measured loss and recovery time.

- [ ] 3.1 Back up representative data and restore to a clean environment with outbound delivery disabled. Measure elapsed time and last durable observation.
- [ ] 3.2 Compare account isolation, membership, credentials references, devices, readings, dashboards, rules, incidents and applicable model artifacts. Test controlled delivery after recovery.

## 4. Run authenticated manual and live-model paths with cost, latency, repeated outcomes, provider outage and four protocol evidence.

- [ ] 4.1 Collect four-protocol and responsive manual evidence from the same candidate. Repeat affected checks after fixes.
- [ ] 4.2 Run the approved bounded model corpus, record first-pass and recovered outcomes, total spend and latency. Check provider outage and manual fallback.

## 5. For pilot, verify agreed real equipment, customer recipient, false alarm handling, recovery, support, export and termination procedures.

- [ ] 5.1 Record customer scope, real device, approved route, recipient and support window. Verify a real reading, deviation, false alarm handling and reconnection.
- [ ] 5.2 Verify export, handover and contract termination in an isolated copy. Document retention and deletion obligations without deleting client data.

## 6. For public trial, verify registration, isolation, simulator cleanup, outbound restrictions, concurrency, paid-call caps and emergency disablement under load.

- [ ] 6.1 Exercise registration, verification, password reset, abuse throttling, cross-tenant denial and quota bypass tests through UI and API.
- [ ] 6.2 Run controlled trial load with simulator expiry, cost ceilings, destination restrictions and emergency stop. Confirm existing contract traffic remains within targets.

## 7. Publish independent go or hold decisions with evidence links, residual risks and rollback owner. Update operations documentation.

- [x] 7.1 Publish two decisions with shared and separate checks, evidence locations and blockers. Require fresh evidence for failures. Do not treat missing tests as passed.
- [x] 7.2 Update operations runbooks with rollback triggers, owners, customer support and retest procedure. Validate documentation and OpenSpec.
