## ADDED Requirements

### Requirement: Generic analytics discovers device metrics
Without an explicitly configured analytics metric selection, analytics SHALL use
the telemetry owner's observed numeric metrics for that device and calculation
window. It SHALL NOT assume that power exists. An empty catalogue SHALL remain
empty; discovery failures SHALL fail the calculation rather than fabricate data.
Explicit metric selection SHALL retain its exact names and ordering.

#### Scenario: Vehicle without electrical measurements
- **GIVEN** a device has speed and a custom numeric signal but no activePowerW
- **WHEN** generic analytics reads the calculation window
- **THEN** it reads the actual numeric signals and never requests activePowerW
- **AND** boolean signals are not selected as numeric baseline inputs

#### Scenario: No observed numeric signals
- **WHEN** the window catalogue has no numeric metric
- **THEN** the input remains empty with no power fallback

### Requirement: Alert navigation preserves known metric provenance
An alert telemetry link SHALL select a metric only from its actual rule contract.
Without such evidence, it SHALL retain the device and calculation window without
guessing a metric from human text or defaulting to power.

#### Scenario: Alert has no rule metric
- **WHEN** the user opens telemetry for an alert without an available rule
- **THEN** no invented metric selection is added to the link
