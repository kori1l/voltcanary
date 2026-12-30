# From inventory to verified monitoring

Extend the existing durable assistant plan, device preparation, dashboard preview, alert owner and notification adapters. Reuse verified owner receipts and current model budgets.

Start with optional isolated simulator template or user inventory. Parse pasted rows, flag duplicates and missing connection details. Bind edits and approvals to the active account and exact plan revision. On partial failure show per-row outcomes and retry only failed rows. Never put credentials into model context.

Sequence devices, source setup, first reading, dashboard, rule and routing. Allow drafts while offline. Use owner readback for each step. Store authorized destination references per rule and deduplicate each transition per destination. Preserve acknowledgment and resolution. Defer escalation and external work orders.

## Starting points

Start in [assistant architecture](../../../docs/current/architecture/spring-ai-assistant.md), [device API](../../../docs/current/api/device-api.md), [dashboard API](../../../docs/current/api/dashboard-api.md) and [delivery flow](../../../docs/current/flows/notification-delivery-verification.md). Locate DeviceCreationCompiler, IntentOrchestration, AlertRuleWrites, AlertNotificationPort, NotificationProviderRegistry and NotificationDeliveryWorker.

## Decisions and dependencies

Use existing Spring AI skills, durable steps, typed confirmations and owner services. Never parse free-form model success as a resource ID. Keep one authority for retry policy. Use the [existing work map](../README.md#launch-dependencies). Revalidate current grants and limits at commit. Do not auto-replay ambiguous writes. Keep any unconfirmed action pending after reload.

## Architecture decisions, 2026-12-30

Recorded after comparing this change with the current code.

- **Group review.** A group is one immutable review with one CREATE_DEVICE action
  per included row. Server code parses the rows. The model never copies, corrects
  or invents row values. The single-device path stays unchanged.
- **Row outcomes.** A rejected row does not hide the
  rows after it. An uncertain
  row stops further writes until its outcome is known. Each row keeps its own idempotency key across retries. An unknown
  row reads its owner receipt before any new write. Successful rows are not sent again.
- **Capacity.** The whole group is reserved before the first write. A later retry
  requests capacity only for the rows it creates.
- **Demo.** A demo device is recorded by its owner as temporary with an expiry.
  Alerts from it stay visible in the product. External delivery is off by default,
  including for account default channels.
- **Connection.** Sources without secrets connect in the product. A profile that
  needs a secret is saved as pending operator action. Secrets come from the existing
  deployment grants. A self-service secret store is outside this change, so 3.1
  stays open until secure entry exists.
- **Connector addresses.** Customer-supplied endpoints need a server-side address
  policy before a public trial. Private ranges are allowed only by deployment settings.
- **Rules.** The review names device, metric, unit, threshold, delay, recovery and
  each recipient. Creation needs an owner receipt before it can be retried.
- **Explanations.** Interval reads come from the telemetry owner with units, times
  and gaps. Hypotheses are shown separately from measurements.
- **Console.** Use small changes in the existing console. Do not edit the
  prototypes or layouts owned by [console redesign](../redesign-monitoring-console/tasks.md).

## Repeatable acceptance example

Use the [offline Russian monitoring fixture](../../../backend/services/ai-agent-service/src/test/resources/evaluation/monitoring-onboarding-ru-v1.json)
as a supplement to the frozen v6 AI corpus. The fixture provider has zero
external calls. Its UUIDs belong to stub owners only. In a real run bind
separate authenticated accounts and use actual owner receipts for all IDs.
Never submit the reserved test endpoints to live connectors.

For each case first cancel at the specified review and compare owner inventory,
quota, jobs and deliveries with the starting snapshot. Use a fresh scope for
the positive run. Reject the first revision after edits. Compare owner state
at each approval boundary, restricting the comparison to that step's writes.
For an interrupted batch, look up both receipts. Retry the second row only
after a confirmed failure. Unknown receipt status must remain pending.
Only the first device reports. Confirm the second stays offline throughout.
All real delivery stays off. Local sinks simulate the opening failure, then
record the retry and recovery independently. Repeat cleanup checks after
expiry and never remove unrelated resources.

Paste two temperature devices with distinct external IDs, repeat one ID and omit one endpoint. Correct the review and approve once. Send 4, 9 and 4 °C at ordered times against a test threshold above 8 °C with no delay. Expect one opening, one recovery and separate recipient outcomes. Exercise a second run with live credentials entered only in the secure setup surface.

Use the [execution rules](../README.md#execution) and map each result to the scenario and task ID.
