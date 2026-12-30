## ADDED Requirements

### Requirement: Organization continuity

Company resources SHALL survive creator departure and remain isolated from private resources.

#### Scenario: Installer leaves

- **WHEN** a reviewed handover completes and the installer loses membership
- **THEN** monitoring continues under company ownership and the installer loses access immediately

#### Scenario: Private assets remain personal

- **WHEN** the installer joins a company with a private device
- **THEN** membership alone SHALL leave ownership, visibility and payer unchanged

### Requirement: Independent scopes

The system SHALL separate organizational units, location trees and teams and authorize each action in the selected context.

#### Scenario: Different client

- **WHEN** a member switches clients and asks the assistant to compare against the previous client
- **THEN** neither previous context nor unauthorized aggregates are returned

#### Scenario: Equipment moves

- **WHEN** a device changes buildings
- **THEN** old location-only access ends and independent team grants remain effective

#### Scenario: Invalid unit hierarchy

- **WHEN** an administrator attempts to attach a unit to its descendant or a foreign parent
- **THEN** the server SHALL reject the change without altering either tree

#### Scenario: Stale confirmation

- **WHEN** the contractor loses access between preview and confirmation
- **THEN** the write SHALL be denied even with a valid token and matching review ID

### Requirement: Delegation and traceability

Support access SHALL require explicit scoped time-limited approval for customer data. Sensitive changes SHALL record actor, organization, time, affected object, redacted difference and AI involvement.

#### Scenario: Expired delegation

- **WHEN** support reuses a cached session after expiry
- **THEN** the read is denied and the attempt audited

#### Scenario: Threshold edited

- **WHEN** an authorized manager investigates a changed rule
- **THEN** the audit identifies who changed the threshold and the previous and new values
