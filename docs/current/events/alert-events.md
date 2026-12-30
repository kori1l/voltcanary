# Alert Events

Alert-service owns alert lifecycle records, event audit rows, notification
attempts, and maintenance suppression audit. It currently consumes analytics
and maintenance events; alert lifecycle changes are persisted in service-local
tables rather than published to Kafka.

## Consumed Topics

| Topic | Producer | Purpose |
| --- | --- | --- |
| `anomaly.detected.v1` | `analytics-service` | Create or deduplicate anomaly alerts. |
| `threshold.window.v1` | `analytics-service` | Apply time-ordered threshold observations to an opted-in device rule. |
| `risk-score.changed.v1` | `analytics-service` | Create or deduplicate risk alerts. |
| `maintenance-window.changed.v1` | `device-service` | Suppress new alerts and auto-resolve overlapping unresolved alerts. |

Consumers use `processed_events`, analytics inbox rows, and maintenance
projection checkpoints for idempotency and reconciliation.

## Threshold recovery

When a device threshold opts into automatic recovery, the analytics result
transaction enqueues a window instead of a separate anomaly notification for
that rule. The event carries `eventId`, `deviceId`, `ruleId`, `ruleVersion` and
ordered `observations` with UTC `at` and boolean `exceeded`. The first state,
each change and the final observation survive compaction. Equal timestamps
favor a violation. Missing or non-finite samples cannot prove recovery.
Only samples after the rule update and through the calculation cutoff count.

The consumer resolves current ownership before the write transaction, locks
the matching rule and rejects wrong devices, disabled rules and stale versions.
The per-rule cursor in `threshold_observations`, incident, audit and delivery
attempts commit together. Replayed or late samples at or before the cursor
are ignored. A normal observation resolves only the open or acknowledged
incident tracked for that rule revision. Manual resolution stays final.
An edited rule starts a new observation history. Check any unresolved
incidents from the previous revision separately. Kafka failures use
`threshold.window.v1.dlq`.

## Current Lifecycle Audit

The current implementation records lifecycle history in the `alert_events`
table for alert creation, acknowledgement, resolution, escalation, and
maintenance auto-resolution. Notification delivery is driven by durable
`notification_attempts` rows and provider idempotency keys.

Alert creation and escalation request delivery through the internal
`AlertNotificationPort` using immutable notification request snapshots that
include the alert id, alert event id, account id, device/source context,
lifecycle event type, severity/status, message text, occurred timestamp, and an
idempotency key. The notification module evaluates preferences and channels
before creating attempts. Provider adapters receive normalized delivery
commands and return normalized results; retry and attempt state transitions
remain in the notification application layer.

Provider delivery is not modeled as a Kafka command in the current
implementation. Failed delivery remains in the alert database for
retry/inspection.

Target Kafka lifecycle topics are documented in
[../../target/alert-lifecycle-events.md](../../target/alert-lifecycle-events.md).

## Listener DLQs

Alert-service does not publish alert lifecycle topics today, but its Kafka
listeners are configured with retry and dead-letter publication for failed
analytics or maintenance input records.

| Source topic | DLQ topic |
| --- | --- |
| `anomaly.detected.v1` | `anomaly.detected.dlq.v1` |
| `risk-score.changed.v1` | `risk-score.changed.dlq.v1` |
| `maintenance-window.changed.v1` | `maintenance-window.changed.dlq.v1` |

The retry policy is configured under `app.alert.kafka.retry`; the DLQ topic
names are configured under `app.alert.kafka.dlq`.
