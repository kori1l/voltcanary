## ADDED Requirements

### Requirement: Atomic default model replacement
The service SHALL replace a provider's default model in a single transaction scoped to the authenticated account.

#### Scenario: Switch away from a retired model
- **WHEN** the operator chooses another enabled model for the same provider as default
- **THEN** the replacement becomes the sole default and both model configurations remain available

#### Scenario: Create a replacement default model
- **WHEN** the operator creates a model config as default and the provider already has a default
- **THEN** the new model replaces the previous default in the same transaction

#### Scenario: Concurrent settings changes
- **WHEN** model writes for the same provider overlap
- **THEN** the service serializes those writes and a successful default change leaves exactly one default
