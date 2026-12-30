# Keep company monitoring independent of staff

[Queue and completion rules](../../README.md#execution) · [Design and test data](design.md)

## 1. Map resource owners and actor IDs across personal and company workflows. Preserve existing private data.

- [x] 1.1 Trace personal and workspace create, read and delete paths. Record actor, account, workspace, owner, grant and lifecycle dependency per resource in the design.
- [x] 1.2 Add characterization tests for joining with private devices, owner transfer and a denied foreign account association. Preserve current grants and dashboard publication behavior.

## 2. Implement company context selection, durable ownership and unit hierarchy with cycle and foreign-parent rejection. Verify room moves preserve history.

- [x] 2.1 Add typed company ownership and membership bindings with Flyway constraints. Test clean install, populated upgrade and repeated provisioning.
- [x] 2.2 Add nested organizational units independent of locations and teams. Reject cycles, foreign parents and deletion with unresolved children. Exercise concurrent reparenting.
- [x] 2.3 Bind device, source, dashboard, alert and delivery writes to the selected owner. Recheck effective permissions after a room move and verify old telemetry still resolves.
- [x] 2.4 Expose an explicit workspace switcher. Clear stale selections, cached lists, pending confirmations and account-specific URLs on switch.

Task 2.5 was withdrawn by the product owner during implementation. This
pre-production release creates company resources directly. Existing personal
resources stay personal. The workspace owner handover remains required.

## 3. Enforce scoped grants and immediate revocation across API, UI, AI memory, exports and cached reads. Test a contractor in two companies.

- [x] 3.1 Require fresh membership and action scope for API reads, writes, exports and dashboard queries. Verify denial through direct requests using another client's IDs.
- [x] 3.2 Bind assistant retrieval, history, tool calls and confirmation to the active scope. Revoke between review and execute and verify zero mutations.
- [x] 3.3 Test warm caches and still-valid tokens after membership removal. Ensure no names, counts or prior results leak into the new context.

## 4. Add customer-approved support expiry and protected audit records for access, configuration and AI changes. Test denied support and redaction.

- [x] 4.1 Issue limited support grants with approver, reason, resource scope, expiry and early revocation. Deny data access by platform role alone.
- [x] 4.2 Record redacted before and after values, time, actor, affected ID and AI correlation. Restrict audit reads and test credentials, tokens and cross-company lookup.

## 5. Run an authenticated handover with two staff accounts, revoke the installer and verify fresh telemetry, dashboards and notification delivery. Update workspace contracts and flows.

- [x] 5.1 Run the handover fixture through the authenticated Gateway. Verify continued ingestion, saved widget bindings and a new notification after installer removal.
- [x] 5.2 Update API and flow documents with ownership, failure responses and recovery. Run affected reactors, UI checks and the shared launch checks.

## Evidence

- 1.1 on e55c6646 with local changes, Windows, Java 25 targeting 21,
  Maven 3.9.6 and PostgreSQL 16 via Testcontainers. The [ownership map](design.md#11-current-ownership-before-company-provisioning)
  traces service reads and lifecycle writes. The reviewed transfer test and
  `WorkspaceResourceAccessTest` confirmed the expected separation of membership
  and personal resource authority. Account deletion still revokes personal
  sources. This baseline does not qualify company handover.
- 1.2 on the same build and environment. From backend,
  `mvn -pl services/identity-service,services/device-service -am test` passed
  727 tests with zero skips. Identity PostgreSQL tests rejected unreviewed
  transfer and confirmed former owner removal on success. Device PostgreSQL
  tests used a stubbed identity membership client and signed HTTP inventory
  reads. Foreign association returned a forbidden decision. Inventory went
  from HTTP 403 to empty after consent, then one granted ID, then empty on
  revocation with a changed fingerprint. Personal read stayed unchanged.
  The focused `DashboardPostgresIntegrationTest#sharedAuthorDraftsKeepPublishSeparateAndRevocationIsImmediate`
  also passed with stubbed workspace authority. No live Gateway or billing
  qualification was attempted. Next task is 2.1.
- 2.1 and 2.2 on the same local baseline. From backend,
  `mvn -pl services/device-service -am test -Dtest=OrganizationPostgresTest -Dsurefire.failIfNoSpecifiedTests=false`
  passed four tests against PostgreSQL 16 with stubbed current membership.
  Clean install and V043 upgrade preserved private consent. Concurrent creates
  returned one account and one audit record. Personal deletion left the company
  active for its successor. A foreign parent, a cycle and parent deletion failed
  without changing the trees. Opposite concurrent moves produced one success
  and one conflict. Next task is 2.3.
- 2.3 on the local Compose candidate, Java 21, PostgreSQL and TimescaleDB.
  `OrganizationPostgresTest` passed five cases including removal of inherited
  room access while keeping a team device grant. `python scripts/organization-handover.py`
  used signed Gateway sessions. It read the original temperature after moving
  the device, reopened the same published widget as the successor, denied the
  installer and received a new webhook with matching device, account and channel
  IDs. Repeat on the final candidate for 5.1. Only synthetic data was used.
- 2.4 on Windows, Node 22. `npm run typecheck` and
  `npm run test -- src/features/workspaces src/app/AppLayout.test.tsx`
  passed. The session-keyed shell remounted, dropped the pending review,
  replaced the private deep link, rejected the previous in-flight response and
  cleared the selection for a new login. Full UI qualification remains in 5.2.
  Next task is 3.1 following the scope decision above.
- 3.1 to 3.3 on the final local Compose candidate with signed Gateway
  sessions. `python scripts/organization-handover.py` isolated two identically
  named devices, refused foreign IDs, export and dashboard requests and
  isolated North conversations from South and personal history. The same
  installer token lost North access after transfer, including the warmed
  dashboard and export. The private device and South still resolved.
  `OrganizationConfirmationTest` exercised the planning authority with a
  simulated membership revocation between review and execute. No plan,
  review execution or tool mutation ran. No external AI provider was used.
  `OrganizationSwitcher.test.tsx` removed cached content on denial. Next 4.1.
- 4.1 and 4.2 on the same build. `OrganizationPostgresTest` verified scoped
  access, denial without approval, wrong device and action, early revocation
  and expiry using database time. Support status was stubbed in the grant
  lifecycle test. The Gateway rejected a regular user as support, recorded
  the attempt and denied the manager's audit read. A threshold edit from 9
  to 10 preserved both values and the actor. The journal excluded the source
  credential and webhook destination, rejected forged AI attribution and
  returned no foreign entries. `OrganizationSelectionFilterTest` verified the
  internal proof path. Next 5.1.
- 5.1 on Java 21 Compose with PostgreSQL, TimescaleDB and the local message
  broker. `python scripts/organization-handover.py` preserved the original
  sample across a room move and the same published widget after transfer.
  The successor's query evaluated one device. A new reading using the existing
  source triggered the customer's local webhook with matching account, device
  and channel. Synthetic users and a temporary receiver only. Next 5.2.
- 5.2 on e55c6646 plus the working tree, Windows, Maven 3.9.6, Java 25
  targeting 21 and Node 22. Updated the API and verification flow. Ran
  `mvn -fae -pl services/device-service,services/alert-service,services/dashboard-service,services/api-gateway,services/ai-agent-service,services/telemetry-service,services/analytics-service,services/simulator-service -am test`
  in an isolated copy with docs/target. The first combined run with all
  schemas present exposed H2 migration incompatibilities, concurrent shadow
  DDL and a telemetry JVM memory failure. After splitting database-specific
  SQL and fixing the import race, `mvn -pl services/device-service -am test`
  passed 394 service tests. `mvn -pl services/telemetry-service -am test`
  passed 231 service tests with a 1 GiB heap. All other modules passed in
  the combined run. Total 2,824 tests across successful module results,
  counting shared modules once.
- Additional user-approved VCL correction during 5.2. Serialize concurrent
  shadow creation using the import job row in PostgreSQL and the embedded
  data source when DDL implicitly commits. Both NativeImports suites passed.
  Repeated `concurrentSameStageAppliesOneGenerationAndPreservesSealedSnapshot`
  three more times on both engines. Each retained one active generation
  and the sealed snapshot.
- 5.2 UI and repository checks. `npm run test` passed 849 tests and the
  final workspace and shell run passed 14 including the additional owner
  review test. `npm run typecheck` and `npm run build` passed. Vite reported
  large chunks. `git diff --check`, `npm run docs:check`,
  `npm run structure:check` and `npm run openspec:validate` passed.
  Structure risk warnings remain. No unchecked implementation items remain.
