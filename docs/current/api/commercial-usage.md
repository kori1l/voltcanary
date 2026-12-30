# Commercial usage limits

Device service owns the agreement, the set of entitled accounts and the decision ledger. Identity and organization permissions still govern every read and mutation. A payer ID or payment reference grants no resource access. Electricity tariffs and energy calculations are independent.

## Public contract

Use the authenticated Gateway with the normal personal scope or `X-Organization-Workspace`. The caller cannot supply an account, plan, price or payer override.

- `GET /accounts/current/usage` returns `plan`, the UTC `period` with start and exclusive end, `remaining` by meter and a `decision`. The decision identifies the first depleted meter. Each mutation checks its own meters. An inactive or unassigned account has no usable balance.
- A denial carries `reason`, `meter`, `remaining`, `resetAt` when known and `recovery`. Capacity returns HTTP 429. Retry an unavailable authority (503) later. Reload a conflicting operation (409). For expired, suspended, stopped or unassigned access, contact the operator. Never retry paid work with a fresh ID to resolve an uncertain receipt.
- `POST /devices` and `POST /devices/imports/csv` support `Idempotency-Key`. Keep it stable for a logical submission and send identical content. Changing content conflicts. A CSV request reserves the whole validated file in its transaction. An approved assistant batch holds all device slots before execution. Each created device consumes its own slot and has an owner receipt.
- The settings page and chat display an on-demand snapshot. Refresh after changing plans or completing work. No payer details or other accounts appear.

## Periods and ceilings

New personal accounts and companies receive one trial automatically. The local defaults in device-service `application.yml` and `CommercialPolicy` are examples. Set `app.commercial.trial-days`, `trial-price-micros`, `trial`, `global`, `reservation-lifetime` and `provider-warning-micros` before launch. Existing versions keep their agreed terms. Amounts are integer millionths of USD. No checkout, invoicing or credit card storage is involved.

A revision is valid on [startsAt, endsAt). The first period starts at startsAt. Fixed periods of periodDays × 24 hours renew automatically within that interval. The last one ends at endsAt. A replacement starts a new window. There is no automatic trial renewal. Suspension blocks new consumption while preserving prior receipts. Resumption requires another audited revision. Existing physical inventory counts across revisions. UTC midnight resets global daily consumables. Every decision uses the smaller available amount across the agreement and global safety ceiling.

| Meter | Unit and enforcement |
| --- | --- |
| DEVICE | Live inventory plus unconsumed holds. Disabling a device or requesting deletion does not free capacity. Final cleanup does. |
| TURN | One accepted assistant submission per stable request. Reading a saved result does not submit another turn. |
| PROVIDER, TOKENS, COST_MICROS | Attempts, total input plus output tokens and cost in the current period. Every retry needs new authorization before dispatch. Failed calls with usage are counted. Unknown amounts keep their reservation estimates. |
| CONCURRENCY | Simultaneous unexpired provider holds. Keep the reservation lifetime above the maximum model deadline. |
| SIMULATOR, SIMULATOR_SECONDS | Concurrent runs and maximum seconds per run. The earlier of the run deadline and agreement expiry applies. Workers check leases before sending and during reconciliation. |
| INGRESS, OUTBOUND | Readings and connector poll or subscription starts per UTC second. Existing protocol and abuse controls still apply. |
| NOTIFICATION | Delivery attempts admitted before calling the adapter. |
| RETENTION_DAYS | Maximum age for new readings. Hourly cleanup trims temporary trial measurements and positions. The independent Timescale retention policy still applies to stored real data. |

When the authority is unreachable, new paid work, imports, outbound starts and simulator activity fail closed. Live token-authenticated monitoring may continue only with a resolved active source, a recent reading and the shared Redis fallback budget in addition to source, device and account controls. Explicit denials never use the fallback. Monitor `voltcanary.ingestion.commercial.fallback`.

## Operator runbook

Use a private connection to device service. None of these routes is registered at the public Gateway. Configure a separate secret `COMMERCIAL_OPERATOR_TOKEN` at deployment. An unset or empty secret disables operator changes. Restrict access to a trusted operator service which authenticates the individual and supplies their UUID as `X-Operator-Id`. Send the secret as `X-Commercial-Operator`. Never log either service credential.

1. Inspect `GET /internal/commercial/accounts/{id}` for each entitled account. Verify payer, revision IDs and effective times.
2. Send `POST /internal/commercial/agreements` with an agreement and the exact set of overlapping revision UUIDs in `replaces`. Use a unique plan revision ID, an opaque payer reference and an explicit nonnegative ceiling for every meter. A pooled contract includes every covered account. Superseding part of a pool or racing another update conflicts. An example body follows.

```json
{
  "agreement": {
    "id": "380d843a-ac20-448f-8c21-a187e5bc7104",
    "payer": {"id":"2dbf6cf2-8539-44d3-b936-84255df2e284","paymentReference":null},
    "plan": {
      "id":"99817022-2537-47c3-a10a-4a685490414c",
      "kind":"CONTRACT","priceMicros":10000000,"periodDays":30,
      "ceilings":{"DEVICE":2,"TURN":1,"PROVIDER":4,"TOKENS":10000,"COST_MICROS":50000,"CONCURRENCY":1,"SIMULATOR":1,"SIMULATOR_SECONDS":600,"INGRESS":10,"NOTIFICATION":5,"OUTBOUND":2,"RETENTION_DAYS":14}
    },
    "startsAt":"2030-01-01T00:00:00Z","endsAt":"2030-04-01T00:00:00Z",
    "state":"ACTIVE","accounts":[{"id":"f3d1d480-65a8-458c-abc7-e58fd89fa148"}]
  },
  "replaces":[]
}
```

3. Verify `usage_audit` for actor, action, subject and previous end. Inspect `usage_revision`, `usage_allocation`, `usage_operation` and `usage_device` for historical terms and owner receipts. Suspension uses state SUSPENDED. Convert trials before the sweep. The sweep and provisioning serialize on the same database lock. Only explicitly temporary devices from the expired trial qualify. Binding a physical source clears that designation permanently. Cleanup uses the regular device deletion workflow and preserves unrelated devices and history.
4. Alert on the UTC spend threshold warning, unsettled attempts and growing counts of UNCERTAIN operations. For emergency stop use `PUT /internal/commercial/stop?enabled=true`. This prevents new admissions across replicas. Inspect in-flight work and reconcile before resuming with enabled=false.
5. Run `POST /internal/commercial/reconcile` or wait for scheduled reconciliation. Expired device reservations retain confirmed devices and release unused capacity. Expired provider holds become UNCERTAIN and retain estimated spend until a verified settlement arrives. Compare the local AI attempt receipt by call ID before replaying settlement. Never clear the usage tables to recover capacity.

## Service protocol

Use the internal service token on `/internal/commercial`. Send POST /reserve with account UUID, operation UUID, meter, units, tokens, micros and digest. The returned permit carries decision, phase, deadline and replay indicator. Rate meters count dispatches per second. Durable operations validate the original request. POST /settle takes account, operation, outcome, inputTokens, outputTokens and micros. Use CANCELLED only for a verified pre-dispatch cancellation. Replay identical results safely. GET /retention provides temporary device cutoffs to telemetry only. The global database lock prioritizes consistency. Qualify throughput separately before hosted rollout.

Run `python scripts/commercial-usage-smoke.py` against a disposable local Gateway, identity and device stack with room for fixture inventory. It uses synthetic accounts and no external provider.
