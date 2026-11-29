## ADDED Requirements

### Requirement: Owner Lifecycle Fences Source Runtime State

Source runtime events and authenticated recovery SHALL reflect account, device
and source authority. Every actual account/device lifecycle transition SHALL
publish a newer source revision atomically with owner state.

#### Scenario: Account or device is disabled with a warm ingestion cache

- **WHEN** an account or device is disabled
- **THEN** its newer source runtime events SHALL deny previously accepted tokens
- **AND** cold recovery SHALL also deny ingestion.

#### Scenario: Owner is enabled again

- **WHEN** an account or device is re-enabled
- **THEN** only independently enabled ACTIVE sources with active owners SHALL resume
- **AND** revoked, disabled and decommissioned resources SHALL remain blocked.

#### Scenario: Account is deleted

- **WHEN** account deletion revokes its sources
- **THEN** runtime events SHALL publish REVOKED at a newer revision
- **AND** repeated same-state reconciliation SHALL NOT continually republish.

#### Scenario: An inactive owner predates runtime lifecycle publication

- **WHEN** lifecycle reconciliation finds an inactive account or device whose latest stored source publication is ACTIVE
- **THEN** it SHALL publish a newer source revision with the effective owner status
- **AND** subsequent identical reconciliation SHALL NOT republish a matching status.

### Requirement: Cache Recovery Preserves Owner Configuration Revision

Authenticated internal source snapshots SHALL carry the same comparable
configuration revision used by runtime events. HTTP recovery SHALL require a
positive revision and atomically retain the newest cached revision.

#### Scenario: Delayed create arrives after credential recovery

- **WHEN** a current source snapshot is recovered before an older CREATE event arrives
- **THEN** the CREATE event SHALL NOT overwrite the recovered credentials or mapping
- **AND** subsequent valid telemetry SHALL remain accepted.

#### Scenario: New credential precedes its runtime event

- **WHEN** an existing source rotates its token and ingestion recovers the newer owner snapshot
- **THEN** recovery SHALL replace the older cached configuration
- **AND** a later newer runtime event SHALL still supersede the recovered snapshot.

### Requirement: Replacement Token Restores Token-Revoked Sources

An owner-issued replacement token SHALL restore a REVOKED source to ACTIVE,
without restoring independently disabled sources, devices or accounts.

#### Scenario: Owner replaces a revoked token

- **WHEN** a permitted owner issues a new token after token revocation
- **THEN** the new token SHALL ingest telemetry and the old token SHALL remain rejected.

#### Scenario: Disabled source receives a replacement credential

- **WHEN** a credential is issued for an independently disabled source
- **THEN** the source SHALL remain disabled and ingestion SHALL remain denied.
