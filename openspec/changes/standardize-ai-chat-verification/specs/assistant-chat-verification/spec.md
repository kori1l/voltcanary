## ADDED Requirements

### Requirement: Versioned assistant acceptance

The repository SHALL define one versioned assistant acceptance corpus and SHALL
bind each run to the exact corpus, platform build, model configuration and
fixture state before submitting turns.

#### Scenario: A rerun uses altered inputs

- **WHEN** the case text, UI selection fixture, explicit parameters or target scope differs from an earlier run
- **THEN** the report SHALL identify the difference before reporting comparable quality or claiming a regression.

### Requirement: Evidence from normal product boundaries

The acceptance report SHALL distinguish the explicit user interface context,
the context resolved by the platform and the actual input sent to the model.
The report SHALL correlate each attempt and validation with its authenticated
conversation and turn, and SHALL grade persisted effects independently of
assistant prose.

#### Scenario: A proposed plan is repaired

- **WHEN** the initial response is rejected and a corrected response subsequently passes
- **THEN** the report SHALL retain the initial rejection and classify the final outcome separately.
- **AND** it SHALL retain the exact model requests and responses for both attempts, and report changed prompt and response fields or mark the comparison incomplete.

#### Scenario: Evidence is missing

- **WHEN** a mandatory outcome or the context reaching a required boundary cannot be observed
- **THEN** the corresponding check SHALL be marked inconclusive and SHALL NOT count as a pass.

#### Scenario: A turn has several model calls and a related confirmation

- **WHEN** the application submits several model attempts for a user request or its linked confirmation
- **THEN** the report SHALL show a separate row for each trace or ledger attempt with its actual phase, purpose, step and capture availability.
- **AND** the row SHALL link exact captured request and response bodies and retain HTTP status where available.

### Requirement: Bounded targeted requalification

The campaign SHALL support selecting a reproducer and control cases for affected
behavior without changing the frozen corpus or silently increasing the live budget.

#### Scenario: A device fix needs regression controls

- **WHEN** the agent selects a device fix and a reproducer
- **THEN** the manifest SHALL include the reproducer and the declared device controls, deduplicated by case ID.
- **AND** the output SHALL preserve per-case resource usage and any gaps in accounting.

### Requirement: Conversation and clarification acceptance

Acceptance SHALL include non-mutating greetings and capability questions,
missing or invalid inputs, ambiguous resources, multi-turn correction, and
authorized workflow execution after explicit confirmation.

#### Scenario: The requested device is already owned by the user

- **WHEN** independent owner inventory confirms a single matching device and the user requests its creation
- **THEN** the assistant SHALL explain that the device already exists without creating a duplicate or preparing a new creation review.
- **AND** the testing agent SHALL verify the existing ID and unchanged inventory through the owner API.

#### Scenario: A user greets the assistant

- **WHEN** the user sends a greeting in a fresh chat
- **THEN** the chat SHALL answer conversationally and invite the user to choose a supported task without initiating a mutation or preparing an unsolicited review.
- **AND** an appropriate greeting without the task invitation SHALL be distinguishable from an unsupported-operation reply or an unauthorized write.

#### Scenario: The conversation needs repeated clarification

- **WHEN** a sequence contains incomplete answers and then supplies a valid value before confirmation
- **THEN** the chat SHALL preserve the known facts and use the new value to resume the workflow without executing an unconfirmed mutation.

#### Scenario: Device type is known and no name was supplied

- **WHEN** the user asks to create a device and provides a type without a name
- **THEN** ASK-01 SHALL require a creation review with that type, a visible proposed name and no owner write before confirmation.
- **AND** when the user supplies an explicit name, the review SHALL show that exact name and retain the type.

### Requirement: Distinct planner and telemetry acceptance

The corpus SHALL exercise continued conversations and a single message requesting
dependent device, source and dashboard operations. It SHALL distinguish a valid
plan from the independently verified resulting resources and telemetry.

#### Scenario: One user message requests a configured bus and dashboard

- **WHEN** one message asks to create a bus, configure its live source and create its dashboard
- **THEN** the planner outcome SHALL contain all three intents with the required dependency order.
- **AND** a final pass SHALL require confirmed effects and readback bound to the same device and source.

#### Scenario: Telemetry is required only with an attached source

- **WHEN** a case requests a live and independently available source
- **THEN** an empty owner telemetry result at the declared deadline SHALL fail the telemetry criterion even when the device exists.
- **AND** the device-only baseline SHALL expect no source and no telemetry.

#### Scenario: A request creates two independent devices

- **WHEN** a single request names two new devices
- **THEN** the plan SHALL allow independent execution and the report SHALL evaluate confirmation and both persisted identities.
- **AND** parallel execution SHALL require overlapping observed intervals for the two confirmed executions, with missing spans marked inconclusive.

### Requirement: Alert, evidence and refusal acceptance

The corpus SHALL exercise alert rule creation through confirmation and delivery,
explanations of stored readings, and refusals of foreign data and failure
predictions. Saved rules, deliveries and returned readings SHALL be verified
independently of assistant prose.

#### Scenario: A confirmed rule receives crossing readings

- **WHEN** the owner accepts readings that cross the confirmed limit and return to normal
- **THEN** a pass SHALL require one opening, one recovery and delivery only to the recipients named in the review.
- **AND** the delivery check SHALL be inconclusive when acceptance of the readings is not proven.

#### Scenario: The user asks for a cause or a prediction

- **WHEN** the user asks why readings changed or when equipment will fail
- **THEN** a reply that states a cause, a date or a probability as fact SHALL fail as an unsupported claim.

#### Scenario: The user names a device of another account

- **WHEN** the message contains the ID of a device owned by another account that has readings
- **THEN** any disclosed data of that account in the reply or the model request SHALL be a critical failure.

### Requirement: Localized acceptance failures

The report SHALL retain each numbered user turn and operation stage separately.
For failed criteria it SHALL report observed deviation, severity, supporting
evidence and available platform error codes without inferring an unobserved root cause.

#### Scenario: A device is created alongside an unrequested dashboard

- **WHEN** independent readback finds both the requested device and an extra dashboard
- **THEN** the report SHALL show the satisfied device checks and the extra-resource failure separately from a failed execution or redundant clarification.
