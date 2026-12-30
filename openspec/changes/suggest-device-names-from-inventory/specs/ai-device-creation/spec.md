## ADDED Requirements

### Requirement: Contextual device name suggestion

When a device creation request has enough information for review and leaves the
name open, the assistant SHALL suggest a name using a bounded sample of relevant
names from the current user's authorized device inventory. The assistant SHALL
prefer comparable device types and known locations, separate the naming style
from device-specific values, and show the suggestion in the creation review.

#### Scenario: Similar devices use a consistent naming convention

- **WHEN** the user supplies the new device's type and location without a name, and comparable authorized devices share a clear naming convention
- **THEN** the assistant SHALL propose a name following that convention and use the new device's own supplied or verified location and distinguishing details
- **AND** the exact proposed name SHALL appear in the review before any device creation

#### Scenario: The inventory provides no usable naming convention

- **WHEN** the naming sample is empty, mixed or unavailable
- **THEN** the assistant SHALL prepare a straightforward name from the available device details and show it in the ordinary review

#### Scenario: The user supplies or changes the name

- **WHEN** the user gives an explicit name initially or replaces a suggestion before confirmation
- **THEN** the assistant SHALL use that exact name and preserve the other resolved device parameters
- **AND** the assistant SHALL skip the naming-example lookup for that explicit name

#### Scenario: A candidate example is outside the authorized inventory

- **WHEN** comparable device names exist outside the current user's authorized inventory
- **THEN** the assistant SHALL exclude those names from the evidence used to form a suggestion

#### Scenario: Technician changes company

- **WHEN** a technician with access to two companies changes the active company
- **THEN** the assistant SHALL discard previous samples and use only currently authorized names in the selected company

#### Scenario: Suggested names collide inside a batch

- **WHEN** two proposed names collide in the pending group
- **THEN** the assistant SHALL flag the collision before the single group approval and preserve explicit corrections
