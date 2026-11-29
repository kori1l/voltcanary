## Context

First-pass evidence is retained under ignored `artifacts/regression-20261123`.
A source read-through snapshot was inserted at revision zero. Delayed CREATE
events could replace that snapshot, producing Invalid source token halfway
through an accepted import. Conversely, recovery of a just-rotated credential
could lose to an older nonzero cached revision and fail UI simulator startup.
Token renewal also cleared revocation time without restoring REVOKED status.

The populated inventory exhausted the telemetry connection pool. PostgreSQL
chose a time-only scan for device-wide `max(recorded_at)` (1,929 ms in the
captured plan). Empty SMTP environment configuration enabled Boot's default
localhost mail probe. Webhook adapters supplied no configuration validation.

## Decisions

Use the owner's existing nanosecond-comparable updated-at revision in both
runtime events and internal source snapshots. Require a positive revision for
HTTP recovery, preserve it in the cache, and serialize revision check and
replacement. A later event must still supersede an older recovered snapshot;
read-through is not an infinite-version override. Keep current secret hashing,
source/device/account checks and no synchronous lookup on a populated hot path.

Issuing a new token restores only REVOKED source status. DISABLED sources remain
disabled. Device/account lifecycle authority remains unchanged.

Add a portable `(device_id, recorded_at DESC)` measurements index and select
the first timestamp in descending order. PostgreSQL's MIN/MAX optimization can
still choose time-only chunk scans with the aggregate form even after indexing.
The ordered one-row query preserves empty and latest timestamp semantics. Verify the
same existing populated database and query before/after, plus current migrations
on H2 and PostgreSQL. This is a functional-read regression check, not capacity
qualification.

Replace the default mail health contributor with a focused contributor that
skips blank-host senders and delegates configured senders to Boot's mail probe.
Unconfigured recovery requests continue returning an explicit 503; configured
SMTP failures must not be hidden.

Webhook adapters validate absolute HTTP(S) URLs with a host before persistence,
through the existing provider validation boundary. Keep local fixture URLs valid.

## Validation

## Resume findings — 2026-11-24

Account lifecycle writes did not publish source.runtime-config events, and
internal source reads ignored account/device status. Project effective source
status from all three owners, publish every actual account/device status
transition in its transaction, and lock source rows in a consistent order.
Advance a persisted microsecond-precision revision so lifecycle snapshots cannot
lose to earlier credential events. Re-enable only sources that remain enabled
and ACTIVE in their own configuration. Deleted sources remain REVOKED. Schema
publication must not claim sourceActive while the account/device is inactive.
Repair already inactive owners with a device-owned 100-account seek sweep,
starting after 30 seconds and repeating every five minutes. Identity's existing
account-status reconciler cannot detect this source-only drift. Compare the last
stored source publication before creating a new source revision; index its
topic/message/time lookup. Replayed same-state account events use the same repair.

Gateway lacks /maintenance-outcomes/**; add it to the device maintenance route.
Replace obsolete webhook urlRef fixtures with valid local url destinations.

A same-body transport probe received 400 Invalid HTTP request received with JDK
HTTP_2 and 200 with HTTP_1_1 from the real ML server. Pin both training/inference
clients to HTTP_1_1. Diagnostics retain bounded structural validation locations,
error types, operation correlation and transport cause class names only; never
log request/response bodies, token headers or exception messages containing them.

## Combined verification

The resumed in-app browser pass found synchronous nested React glyph unmounts
when leaving the fleet, fixed-minimum agenda columns hiding actions, operation
search omitting titles/descriptions, and a capture-only dirty flag still warning
after an outcome was saved. Defer independent glyph-root disposal until after
the parent commit; make agenda columns shrink and stack in narrow containers;
match operation text while retaining existing device/location/type fences; and
let the outcome form report dirty state against its last acknowledged draft.
Keep failed or newer unsaved edits guarded and block drawer closure while saving.
The live provider returned PROVIDER_HTTP_401 in this pass; no provider credentials
are changed and no uncertain or authentication failure is automatically retried.

The resumed Windows run exposed a date-dependent DST boundary: 30 days before
2026-11-24 crosses the repeated Europe/Belgrade hour on 2026-10-25. JDBC binds
to SQL timestamp columns in the JVM timezone, so regional local time loses
ordering/range membership (2398 rather than 2400 fixture points). Keep the
current UTC storage convention; explicitly pin Docker Java and Surefire forks
to UTC and require the same option for other JVM launchers. Do not weaken the
point-count assertion or reinterpret existing Docker UTC data.

Complete all fixes before the combined affected-service checks. Add focused
regressions for source recovery/event ordering, renewal and disabled-source
fences, webhook create/update and optional/configured mail health. Repeat import,
simulator UI navigation, ML failure lifecycle, scoped access and enabled AI
workflows. Retain first-pass failures and distinguish unconfigured mail/external
AI credentials and default-off features from qualified behavior.
