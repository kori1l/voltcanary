# Trial and contract limits

[Queue and completion rules](../../README.md#execution) · [Design and test data](design.md)

## 1. Define plan periods, trial expiry, effective agreement selection, owner overrides and audited manual provisioning. Keep energy tariffs separate.

- [x] 1.1 Define typed plan, agreement, billing period, payer and entitled account references. Document renewal boundary, trial expiry and suspension behavior. Keep prices and production ceilings configurable.
- [x] 1.2 Implement audited provisioning and plan revisions with effective dates. Reject overlapping allocations and unauthorized plan changes. Test independent personal and pooled company limits.

## 2. Enforce shared device reservations for manual, API, import and reviewed AI batches. Test conflicting final-slot requests and deletion reconciliation.

- [x] 2.1 Implement transactional reserve, commit and release with unique operation IDs. Run concurrent PostgreSQL tests including a period boundary and lost response.
- [x] 2.2 Apply one admission policy to manual, import, simulator and AI creation. Reject a batch over the remaining capacity before the first write.
- [x] 2.3 Reconcile partially successful batches, expired reservations and final device deletion against owner records. Verify no double release or orphan usage after restart.

## 3. Meter assistant turns and cap provider cost, retries and concurrency independently. Test restart, repeated receipt and unavailable metering.

- [x] 3.1 Meter one accepted turn per stable request. Exclude reads of stored results. Capture each provider attempt, tokens and cost separately, including failed calls when usage is available.
- [x] 3.2 Bound provider calls, token estimates, concurrent work and spend before dispatch. Test cancellation, unavailable usage, retry exhaustion and disabled provider with fixtures.

## 4. Enforce trial simulator duration, ingress, storage, outbound and global safety caps. Surface remaining allowance and recovery in UI and agent.

- [x] 4.1 Apply configured limits to simulator count and lifetime, telemetry rate and retention, notifications and outbound connections. Test per-account and service-wide exhaustion.
- [x] 4.2 Expose allowance, period, blocked reason and safe next action in chat and settings. Verify a denied call does not reach the provider.

## 5. Test trial conversion without duplication, contract suspension, expiry cleanup and tenant isolation. Publish operational controls and usage contracts.

- [x] 5.1 Run upgrade during scheduled cleanup, contract suspension and expired trial cleanup. Assert unrelated company assets survive and previously committed usage remains auditable.
- [x] 5.2 Document metering API, operator reconciliation, cost alerts and emergency stop. Run PostgreSQL concurrency, affected service and UI tests.

## Verification · 2026-12-29

Local working tree based on e55c6646. Windows, Maven 3.9.6, JDK 25 targeting 21, Docker PostgreSQL 16, TimescaleDB and Kafka fixtures, Node 22. Compose smoke ran Java 21. No external provider, live delivery, payment integration or hosted load qualification.

- 1.1–1.2 · CommercialPostgresTest verified independent automatic trials, a shared pool, explicit replacements, unauthorized operator denial, suspension and auditable prior usage. The [operator contract](../../../../docs/current/api/commercial-usage.md) describes periods, recovery and controls.
- 2.1–2.3 · Concurrent employees produced exactly one final device. Independent members of a pooled agreement also competed for one hold. Reopening the HTTP client after a lost receipt did not charge again. Changed content conflicted. Renewal, pending and final deletion, partial owner receipts and repeated expiry reconciliation passed. CommercialBatchTest checked aggregate AI admission, trusted forwarding and clearing. The authenticated local `python scripts/commercial-usage-smoke.py` verified personal and company isolation, unchanged-key retries, a changed-key-payload conflict and zero devices after a rejected CSV. The smoke ran before the balance helper extraction. PostgreSQL checks ran again after extraction.
- 3.1–3.2 · AssistantRoutingBudgetScenarioTest, FailedModelUsageTraceTest and CommercialPostgresTest covered durable attempt replay, cancellation, unavailable authority, disabled global provider capacity, unknown usage, retry ceiling, failed response usage and no exchange after denial.
- 4.1–4.2 · Verified global ingress and pool exhaustion, temporary retention eligibility, outbound and delivery quotas, stop and expiry, no Kafka publication on denial, simulator shutdown and refusal of restart. The UI showed translated recovery and removed stale balances after failed refresh. Node typecheck, 851 tests and production build passed. Vite warned about bundle size. A focused rerun passed 28 tests.
- 5.1 · A competing cleanup waited on a conversion transaction. Converted inventory survived. Expired trial cleanup retired only temporary assets and preserved ordinary devices and devices with a physical source. Ledger receipts survived cleanup.
- 5.2 · From backend, `mvn -fae -pl services/device-service,services/ai-agent-service,services/ingestion-service,services/alert-service,services/simulator-service,services/telemetry-service,services/api-gateway -am test` passed the shared modules, identity, Gateway, ingestion (110), AI (690) and telemetry (231). Initial failures involved H2 rounding trial starts and isolated simulator and delivery tests calling an absent commercial owner. Truncated trial start to database precision and added controlled service fixtures. Full reruns with `mvn -pl services/device-service,services/simulator-service -am test` and `mvn -pl services/alert-service -am test` passed 401, 34 and 183 service tests respectively. NotificationChannelApiTest observed zero local webhook requests when blocked. Targeted runs after refactoring covered commercial HTTP, ingestion, simulator expiry, device and provider regressions including CommercialBatchTest. No failures outstanding.
- Repository · `docker compose --profile app config --quiet`, `git diff --check`, domain scans of changed and untracked files, `npm run docs:check`, `npm run structure:check` and `npm run openspec:validate` passed. Existing structure warnings remain. Frontend commands were `npm run typecheck`, `npm run test` and `npm run build`.

Next unchecked ID in this change is none. Continue with the queue after archive.
