# device-connector-identity Specification

## Purpose
Prevent duplicate connector targets within an account and preserve isolated subscriptions to shared public sources.
## Requirements
### Requirement: Account-scoped connector identity

The device registry SHALL match connector targets using supported connection parameters and the current authenticated account. Source creation and connection changes SHALL reject a strong match already bound to another source in the account. Shared endpoints with insufficient device identity SHALL remain advisory.

#### Scenario: Same Modbus device under another name
- **WHEN** the same account proposes a Modbus source for the same host, port and unit
- **THEN** the registry returns the existing source reference and prevents a second binding

#### Scenario: Shared Modbus gateway
- **WHEN** the same account proposes another Modbus unit at the same endpoint
- **THEN** the source may be created independently

#### Scenario: Same public HSL vehicle in independent accounts
- **WHEN** two authorized accounts subscribe to the same public HSL vehicle
- **THEN** each account maintains its own binding and receives telemetry for that binding
- **AND** the presence of the other binding does not determine the result of account-scoped duplicate lookup

### Requirement: Assistant device confirmation checks

Before preparing a device creation review, the assistant SHALL check available connection parameters against the authenticated owner's registry. A name-only request SHALL check the proposed display name and type in the owner scope. The assistant SHALL save authorized matching device references and ask the user how to proceed without issuing a create review. Missing HSL identity or unavailable lookup SHALL keep the review unavailable. A verified nonmatch SHALL continue to normal confirmation.

#### Scenario: Same public board under a different display name
- **WHEN** a plan proposes to create and connect a device for a board already in the owner's registry
- **THEN** the assistant offers the owned card before creating any review and preserves the proposed dependent steps without dispatching them
