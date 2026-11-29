## ADDED Requirements

### Requirement: Maintenance Outcomes Are Reachable Through Gateway

The gateway SHALL route /maintenance-outcomes/** to device-service under the
existing authenticated maintenance contract.

#### Scenario: Owner edits a completed maintenance outcome

- **WHEN** an authenticated owner patches an existing maintenance outcome
- **THEN** the request SHALL reach the owning controller rather than gateway 404
- **AND** existing ownership and validation checks SHALL remain enforced.

### Requirement: Maintenance Agenda Actions Remain Visible

The agenda SHALL fit its container without clipping operation actions and SHALL
stack records on narrow containers. Local search SHALL include operation titles
and descriptions as well as device identities without bypassing active filters.

#### Scenario: Search a named operation on desktop or mobile

- **WHEN** the user searches for the title of a loaded maintenance operation
- **THEN** the matching operation SHALL remain visible under applicable filters
- **AND** its Open action SHALL remain accessible within the agenda container.

### Requirement: Outcome Draft Guards Follow Acknowledged Saves

The outcome drawer SHALL guard unsaved edits and prevent closure while saving.
A successful save SHALL mark only the submitted draft as acknowledged. Failed
saves and edits made after submission SHALL retain unsaved-change protection.

#### Scenario: Close a successfully saved outcome

- **WHEN** an outcome is saved and no later edits exist
- **THEN** closing its drawer SHALL NOT request discarding the saved draft
- **AND** subsequent edits SHALL restore unsaved-change protection.
