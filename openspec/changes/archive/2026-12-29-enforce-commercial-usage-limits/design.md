# Trial and contract limits

Connect account ownership, device admission, assistant execution and simulator controls to a common entitlement decision.

Resolve payer → effective agreement → entitled personal or corporate accounts. Start with manually assigned plans, one shared pool per agreement, separate safety ceilings and provider-neutral payment references. Payment confers no data rights. Defer checkout, invoices, Stripe adapters and departmental budgets.

Proposed units are active device records and accepted user turns per configured period. Reserve atomically by operation ID before work, reconcile abandoned reservations and record actual provider usage separately even on failure. Bound paid calls with separate cost and concurrency ceilings. Deny new consumption on unavailable policy while preserving existing monitoring within safety limits.

## Implemented decisions

Automatically grant one limited trial at personal and company provisioning. Operator revisions specify effective dates, payer, allocation and explicit superseded versions. Closed UTC windows end exclusively. Only temporary simulator demo assets from the original expired trial are reclaimed. A real source permanently removes the temporary designation. Conversion and cleanup serialize on the owner database guard. Keep real inventory and history subject to normal storage policies.

See the [usage API and runbook](../../../../docs/current/api/commercial-usage.md) for reset rules, owner receipts, emergency stop and unavailable-policy behavior.

## Starting points

Trace DeviceCreationTransaction, BudgetedModelCalls, PrimaryModelBudgetPolicy, ingestion SourceUsageRecorder and [simulator lifecycle](../../../../docs/current/simulation/simulator-service.md). Inventory bulk, direct and agent entry points. Preserve existing local safety caps.

## Decisions and dependencies

Use the company context from organization ownership. Separate a reversible reservation from committed usage. Bind idempotency to agreement, period, operation and payload. A stale reservation must be reconciled against owner receipts before release. Deny new paid work on uncertain state. Keep the old agreement version for reconciliation. Public requests never set their own payer or limits.

## Repeatable acceptance example

In a disposable test plan set a two-device limit and one accepted turn. Two employees compete for the last slot. Retry the winning request after restart and change the payload under the same ID. Expect one committed slot, stable receipt and conflict on altered input. These are fixture values only.

Use the [execution rules](../../README.md#execution) and map each result to the scenario and task ID.
