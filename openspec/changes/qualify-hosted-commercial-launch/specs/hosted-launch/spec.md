## ADDED Requirements

### Requirement: Shared readiness

Both launches SHALL require reproducible deployment, recovery, isolation, core protocol and end-to-end monitoring evidence.

#### Scenario: Missing restore

- **WHEN** only a container restart was demonstrated
- **THEN** both decisions remain on hold

#### Scenario: Unspecified service objective

- **WHEN** a required recovery or spend target lacks operator approval
- **THEN** the decision SHALL identify that missing objective and stay on hold

### Requirement: Independent admission

Pilot and public trial SHALL have separate recorded decisions tied to the tested build and scope.

#### Scenario: Pilot only

- **WHEN** shared checks and customer acceptance pass but public spending controls lack evidence
- **THEN** only the contracted pilot may proceed

#### Scenario: No pilot hardware

- **WHEN** public checks and shared checks pass without a customer device
- **THEN** public trial may proceed and customer acceptance remains pending

#### Scenario: Scope changes

- **WHEN** an untested feature is enabled after the release decision
- **THEN** affected acceptance evidence SHALL be refreshed before releasing the new scope
