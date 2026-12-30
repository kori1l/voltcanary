# Keep company monitoring independent of staff

Extend workspace membership, device accounts, dashboards, alerts and audit using existing identity and resource grants. Reuse personal accounts and location descendant checks.

Bind a corporate workspace to a durable organization account. Keep the acting member separate from the owner. Create corporate assets directly in that account. The owner excluded personal asset migration from this pre-production release. Never infer corporate ownership from membership. Use separate organizational units with acyclic parent links, optional physical location and independent teams. Moving equipment recalculates location access while preserving history and explicit grants.

Start with the existing roles and scoped capabilities. Delegate support via expiring customer-approved grants with reason and audit. Default support diagnostics exclude customer payloads. No impersonation. Preserve reviewed workspace owner transfer before departure. Replace personal delivery credentials before handover.

Defer legal holding hierarchies, custom policy builders, cross-client reporting, AI grant management and general version restore. Future AI administration must use the same preview, approval and authorization path.

## Starting points

Read [workspace contracts](../../../../docs/current/api/workspace-dashboard-business-api.md) and [verification](../../../../docs/current/flows/workspace-dashboard-business-verification.md). Locate WorkspaceAdministration, WorkspaceRepository, WorkspaceResourceAccess, ResourceGrantRepository, DashboardWorkspaceAuthority and the identity lifecycle consumer. Trace one real device read before designing a new endpoint.

## Decisions and dependencies

Identity owns membership and team validity. Device owns resource scope and storage. Preserve the versioned access fingerprint and explicit association. Company administration alone grants no access to telemetry. Joining never converts personal data. Retain the existing published dashboard revision and private draft distinction. Explicit grants control equipment, source, dashboard, rule and delivery administration independently.

## Implemented authorization decisions

The workspace owner reviews provisioning and assigns configuration rights
per user, including themselves. Equipment, source credentials, dashboards,
rules and delivery have separate rights. A manager can edit the unit tree.
Reading measurements requires its own grant. The selected workspace header
names the requested context. Services resolve the account and active membership
on the server. The actor UUID remains the author and audit subject. Personal
consent and existing resource grants stay independent.

Only the current workspace owner can inspect the company change journals and
approve support reads. Support approval lasts at most 24 hours and covers one
device and one action. It cannot authorize configuration changes. A verified
agent request can add an internal trace ID. Journal snapshots accept typed
fields only. The [API contract](../../../../docs/current/api/workspace-dashboard-business-api.md)
lists the allowed fields and retrieval paths.

PostgreSQL enforces the deferred account association and uses a partial
support index. Embedded H2 fixtures use database-specific migrations for
these two versions. A clean PostgreSQL install and an upgrade from V043
exercise production constraints. No asset migration job runs.

## Repeatable acceptance example

Create companies North and South, a contractor in both, a North manager and one private device. Use identical device names in each company. Move a North device between rooms, remove the contractor during an open chat and replay the old request. Verify by immutable IDs and fresh owner reads.

Use the [execution rules](../../README.md#execution) and map each result to the scenario and task ID.

## 1.1 Current ownership before company provisioning

The actor is the authenticated user UUID. The device account UUID is a separate key.
An identity workspace UUID selects collaboration. No workspace operation below
provisions a payer or moves an existing account. The following paths describe the
baseline at e55c6646, before the proposed handover.

| Resource and authority | Create and owner | Read and grants | Removal and lifecycle |
| --- | --- | --- | --- |
| Workspace, membership and team (`WorkspaceAdministration`, `WorkspaceRepository`) | Creator becomes `owner_user_id` and active OWNER. Managers add reviewed members and teams. There is no resource account key here. | Snapshot checks active membership and user, returning role, team IDs and workspace version. | Removal marks membership REMOVED. The owner cannot be removed directly. Reviewed transfer to an active member replaces the owner and removes the former owner in one transaction. It does not transfer assets. |
| Personal account (`AccountService`) | Current user lookup by `accounts.user_id` creates the personal account if missing. Lifecycle sync can also provision it. | Current account must be ACTIVE. A manager role supplies no account ownership. | `IdentityAccountLifecycleConsumer` → `IdentityAccountLifecycleEventHandler` deduplicates events and calls `syncUser`. Disable changes runtime eligibility. Deletion invokes `AccountDeletionCleanupService`, revoking sources and decommissioning devices. Membership removal alone does neither. |
| Association and grant (`WorkspaceResourceAccess`, `ResourceGrantRepository`) | Active personal owner reviews association with a workspace they belong to. Grant management requires both manager authority and active account ownership. | An active association is required. Match USER or current TEAM and exact action, then expand DEVICE or descendant LOCATION within the account. | Revocation removes the grant. The owner may detach an existing association even after leaving. Inactive association or account blocks reads. |
| Location and device (`LocationService`, `DeviceService`) | Actor creates rows under the current account. Device location determines inherited scope. | Personal lookup uses ID and account. Shared inventory uses DEVICE_READ as traced below. | Personal location deletion calls the repository. Device DELETE transitions to DECOMMISSIONED. A move changes the location join used on the next grant resolution. |
| Source and credential (`DataSourceService`) | Actor creates a source under an owned device. The device account controls access. | Owner lists and reads by device. Internal token lookup is separate from shared inventory. | Disable and token revocation are separate operations. Account deletion invalidates runtime access. A workspace transfer cannot replace credentials. |
| Telemetry (`DashboardReadAuthorization`) | Ingestion follows the source and device binding. The viewing member does not own the samples. | Shared dashboard reads require TELEMETRY_READ on the requested devices. Device visibility alone is insufficient. | Membership and grant removal restrict reads. Neither operation rewrites or deletes sample history. |
| Dashboard, draft and revision (`DashboardCatalog`, `DashboardSharing`, `DashboardPublication`) | Creation records actor and account. Reviewed attachment adds workspace collaboration. Drafts are per author. | Private access matches owner and account. Shared access checks current membership via `DashboardWorkspaceAuthority` and owner or audience capabilities. EDIT and PUBLISH are independent. Published revisions use separate resource checks for the viewer. | `DashboardLifecycle.delete` locks and checks ownership and draft ETag before marking deleted. `DashboardAudienceRepository.transfer` updates owner user ID while retaining account ID. Workspace transfer alone changes neither. |
| Rule and incident (`AlertRuleService`, `AlertService`) | Rule create derives the actor's own account and records creator and updater. Evaluation produces incidents. | Rule lookup uses ID and own account. Workspace incident operations check the requested action against the device via `AlertAccessService.workspaceAction`. | Rule deletion goes through `AlertRuleWrites` after owned lookup. Incident resolution is a separate action. Neither migrates rules to a successor. |
| Channel and delivery (`NotificationChannelService`, `NotificationDeliveryService`) | Channel writes derive the actor's own account. Delivery uses the notification request account. | Channel reads are account scoped. Delivery selects enabled channels for that account. Workspace roles confer no channel grant. | Owner disables or deletes the channel. Replace personal destinations and credentials before departure and verify a fresh delivery. |

### Device read to reproduce

1. POST `/devices` as the installer. GET `/devices/{id}` enters
   `DeviceService.get` → `findOwned` → `currentAccount` → `findByIdAndAccountId`.
   Joining a workspace leaves both lookup keys unchanged.
2. POST `/workspaces/{workspaceId}/devices/query` as a manager.
   `WorkspaceResourceController.devices` supplies the authenticated actor,
   path workspace and DEVICE_READ. `DashboardScopeReadService.read` requires
   an active actor account and explicit target account.
3. `resolvePinned` refreshes membership, checks association and active actor,
   then intersects grants. Missing association denies access. An association
   without a matching grant yields an empty subset. The scope repository
   receives the permitted IDs. The fingerprint includes workspace, membership
   and association versions, action and sorted device IDs.

The handover hazard is the personal account lifecycle. Transferring workspace
control and dashboard authorship still leaves the source, rule and delivery
chain dependent on the original account. Provision new company assets under
the independent account and verify their bindings before disabling the installer.
