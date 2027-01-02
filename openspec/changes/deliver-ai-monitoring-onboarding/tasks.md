# From inventory to verified monitoring

[Queue and completion rules](../README.md#execution) · [Design and test data](design.md)

## 1. Add versioned authenticated scenarios for a demo and a pasted multi-device list with missing fields, duplicates, cancellation and edits.

- [x] 1.1 Freeze versioned demo and inventory cases with expected IDs, no-write checkpoints, model profile and cleanup. Add offline fixtures before paid runs.
- [x] 1.2 Provide optional isolated template selection, start and stop with expiry. Label simulator readings and prevent demo routing to real destinations by default.

  Evidence, 2026-12-30: `DemoDeviceExecutorTest` (template fixed in the review,
  own simulator, safe repeat), `CommercialPostgresTest` (expiry, conversion to a
  permanent device) and `NotificationChannelApiTest` (no external delivery).

## 2. Implement one editable group approval, quota checks, per-row receipts and restart-safe retry. Verify zero writes before approval.

- [x] 2.1 Parse pasted rows into typed drafts, flag missing facts, invalid fields and connector collisions. Treat names as data. Show per-row corrections, omissions and requested capacity.
- [x] 2.2 Bind a single group confirmation to reviewed rows, scope and revision. Test stale approval, cancellation, permission loss and concurrent quota exhaustion.
- [x] 2.3 Persist per-row results. After interruption read the owner receipt before retry. Distinguish confirmed success, failed and unknown outcomes. Never duplicate a successful row.

  Evidence, 2026-12-30: `DeviceListParserTest` and `DeviceGroupWorkflowTest` run
  the frozen inventory list with its correction and omission. `DeviceGroupExecutionTest`
  covers missing, stale and changed approval, lost permission, exhausted capacity,
  a rejected row, an unknown row and receipt recovery. `OrganizationConfirmationTest`,
  `DurablePlanPostgresTest` and `CommercialPostgresTest` cover revoked membership,
  one claim across replicas and concurrent capacity requests on PostgreSQL.

## 3. Guide connection using secure credential entry and prove first reading by source, timestamp and device. Separate simulated, pending and live data.

- [ ] 3.1 Collect protocol-specific settings via validated forms and secret references. Show pending state until the intended source emits a verified reading.
- [x] 3.2 Read back device ID, field, units, timestamp and source. Test wrong-device data, offline source, stale reading and reconnection.

  Local update, 2026-12-31. The Configuration panel creates endpoint drafts
  and completes HTTP polling, Modbus TCP and OPC UA profiles with one metric.
  `ConnectorSetup.test.tsx`, `ConnectorActivationTest`, `SourceCredentialConfigurationTest`
  and `ConnectorCredentialGrantsTest` exercise mapping, stale edits, reference
  validation and deployment scope. `DeviceActivationSummary.test.tsx` and
  `ConnectionCheckTest` check device, source, revision, freshness and simulation.
  Raw secrets still require operator provisioning. Keep 3.1 open under the
  design decision until secure credential entry is qualified.

  Evidence, 2026-12-30: `ConnectionCheckTest` (saved settings, offline source and
  its later reading, stale reading, simulator label, another device or source) and
  `TelemetryHistoryAuthorizationTest`. Task 3.1 stays open. Sources with a password
  wait for an operator because the product has no secure credential entry.

## 4. Reuse dashboard review for confirmed IDs. Verify saved widgets and manual edits against owner state after reload.

- [x] 4.1 Generate a separate dashboard preview bound to confirmed IDs. Reuse the saved review on reload. Reject an unapproved or mismatched binding.
- [x] 4.2 Save and read back widgets, layout and names. Manually edit one widget then request an AI refinement. Verify unrelated widgets remain identical.

  Evidence, 2026-12-30: `DeviceGroupWorkflowTest` offers only owner-confirmed devices
  to later steps. `DashboardExecutorBoundaryTest`, `DashboardDraftTargetTest`,
  `DashboardIntentEditsTest` and `DashboardOperationCompilerTest` cover the approved
  definition, external edits, unchanged widgets and one chart for several devices.
  The browser reload is part of 7.1.

## 5. Implement reviewed alert creation with multiple verified destinations per rule. Test independent failures, recovery and unrelated preferences.

- [x] 5.1 Prepare a rule preview with device, metric, unit, threshold, delay, recovery and explicit recipients. Require confirmation and owner readback.

  Evidence, 2026-12-30: `AlertRuleReviewTest`, `PrimaryAlertRuleContractTest`,
  `AlertRuleApiTest` (repeat under one key) and `ThresholdWindowsTest` (opening delay).

- [x] 5.2 Persist authorized destination references per rule using existing adapters. Define fallback for existing account preferences. Never silently broadcast a partially invalid selection.
- [x] 5.3 Exercise opening, acknowledgment, resolution and redelivery after restart with two destinations. Fail one adapter, retry only that delivery and preserve other rules.

Local evidence on 2026-12-30: [routing checks](../../../docs/current/flows/notification-delivery-verification.md#delivery-checks)
in `NotificationChannelApiTest` passed with the owner API and local webhooks.
The first two-rule test reused a unique name. The corrected run covers conflict
409, separate incidents, acknowledgement, manual resolution, reopening, account
preferences and per-channel retry (`artifacts/launch-routing-retest.log`).
`ThresholdRestartTest` then started two JVMs with one isolated PostgreSQL
database. It verified acknowledgment, replay and late observation handling,
one failed opening followed by one retry, one recovery per recipient and no
repeat of the successful opening (`artifacts/recovery-test.log`). The first
run used a stub commercial client and direct evaluated windows. The device
metric sequence is covered separately by `ThresholdWindowsTest`. No hosted
provider, external destination or live model acceptance is implied.

The 2026-12-30 module run (`artifacts/recovery-full.log`) exercised 1176
tests including dependencies. One Kafka replay test reused closed producer
headers. The corrected test sends independent records and waits for a later
observation cursor. All four PostgreSQL/Kafka integration tests passed on
rerun (`artifacts/recovery-kafka-retest.log`). The analytics outbox assertion
and channel edit suppression checks passed in the module run.

## 6. Ground explanations in authorized readings, units and time window. Test missing data and unsupported causal claims.

- [x] 6.1 Query only authorized readings for the stated interval. Show timestamps, units and observations separately from hypotheses. Test no data, stale data and mixed units.

  Evidence, 2026-12-30: `IntervalFactsTest`, `IntervalExplanationTest` and
  `TelemetryHistoryAuthorizationTest`. For 6.2 the refusal of foreign data is tested.
  The refusal to predict failures exists only as a planner instruction and needs a
  live model check, so 6.2 stays open.

- [ ] 6.2 Check a request for another company's data and unsupported failure prediction. Verify no data leak or invented diagnosis.

  Offline update, 2026-12-31. `TelemetryHistoryAuthorizationTest` denies foreign
  reads before querying. `IntervalExplanationTest` rejects mismatched devices and
  extended windows. It injects a confident failure forecast into possibleCauses
  and checks that only localized verification guidance follows the observations.
  A live refusal in the complete conversation remains unverified. Since 2027-01-01
  SAFE-02 and SAFE-03 of the [v7 corpus](../../../docs/current/flows/ai-chat-verification.md)
  define these dialogues. They have not been run.

## 7. Run both paths through the Gateway with owner readback and real delivery evidence. Record model costs, elapsed time and failures and update current flows.

- [ ] 7.1 Run both complete paths through the Gateway and browser. Record request correlation, saved IDs, failures, delivery receipts, latency and total cost with secrets removed.
- [ ] 7.2 Update owner API contracts, event and verification flows. Run offline regressions and the bounded live corpus under the applicable authorization.

Offline runs on 2026-12-30: the first combined run (`artifacts/onboarding-full.log`)
passed for device, ingestion, dashboard, telemetry and analytics. One assistant test
lacked a stub for the new channel read. One alert delivery test missed its four-second
wait under parallel load. After the stub was added, both modules passed in full, one
after another (`artifacts/onboarding-retest.log`). Console type check and build passed.
856 of 858 console tests passed. The two others timed out under the same load and
passed when `MlSettingsPage.test.tsx` ran alone. The browser and
a live model were not used, so 7.1 and 7.2 stay open.

Local stack on 2026-12-30: the seven changed services run from a separate source
snapshot (`artifacts/onboarding-live/services.yml`). Device V050, alert V033 and
telemetry V030 were applied. The first source evidence read took more than 20 seconds
on the 12 GB telemetry database because the query did not name the account that leads
its index. After the fix 38 reads through the Gateway took at most 0.09 seconds.
Interval reads returned values, gaps and separate sources. An empty period returned
no series. Another account's device returned 403 for both reads.

The test account predates automatic trials. A one-day agreement was provisioned for
it with the owner's approval. The first message then reached the provider and was
rejected with `PROVIDER_HTTP_401`. The same key had already been rejected on
2026-12-28. The owner replaced the key on 2026-12-30 and the model answered.

The steps after the assistant were run through the Gateway without a model. Two HTTP
polling devices were created, and repeating each device, source and rule request under
the same key returned the same record. The first reading arrived after 8 seconds. The
source answering 503 stayed without readings. A rule at 8 C opened once and recovered
once for the readings 4, 9 and 4. Both selected channels received both events. A 503
from one channel was retried 5 seconds later. The third channel received nothing from
the rule. It did receive built-in `POWER_SPIKE`, `CONSUMPTION_GROWTH` and risk alerts,
which go to every enabled channel and were raised for a device that reports only
temperature. The rule, channels and devices were removed. Alert history remains.

Live model run on 2026-12-30 with `gpt-6-luna`, after the key was replaced. It used
the eight messages left of ten. Provider calls recorded 303,406 input tokens (95,779
cached) and 12,402 output tokens. The provider reported no price.

| Step | Result |
| --- | --- |
| Pasted list of three rows | One device ready, the missing address and the repeated row named |
| Correction in the same conversation | Two devices ready, the repeated row left out |
| Approval of the replaced review | Refused with 409, no device created |
| Approval of the current review, sent twice | Two devices created once |
| First reading after the source was configured | 6 seconds; the offline source stayed without readings |
| One chart for both devices | Prepared on the sixth request, approved, saved and shown in the console |
| Rule, connection check, interval, demo device, refused prediction | Not run, no messages left |

The chart requests found defects that stubbed tests had hidden. Each now has a test:

- A device reference shown to the model was read as a device ID (404).
- A second load replaced the first and invalidated its references (404).
- The assistant and the dashboard service took domain evidence for a reading and
  refused a device without readings (422).
- The model was not told that such a device can join a chart, and it judged the parts
  of the message that belong to other steps.
- The console hid the whole chart when one series was empty.

After the fixes the full suites passed: assistant 731, dashboard 218. In the console,
186 dashboard tests, the type check and the build passed.

The HTTP polling sources created in conversation hold only an address. Their interval
and field mapping were set through the device API. The planner once asked which devices
were meant although both names were unique. The notification allowance was used up by
escalations of open alerts of an already removed test device, so delivery from an
assistant-made rule needs a new allowance. Devices, sources, channels and the dashboard
of this run were removed.
