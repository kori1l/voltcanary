## ADDED Requirements

### Requirement: Reviewed group setup

The assistant SHALL preview an editable batch, require one approval for its exact contents and obtain separate approval for subsequent dashboard and alert changes.

#### Scenario: Edited inventory

- **WHEN** the user confirms a superseded revision
- **THEN** the platform rejects it without writing

#### Scenario: Partial failure

- **WHEN** a failed row is retried after restart
- **THEN** successful rows retain their IDs and no devices are duplicated

#### Scenario: One approval per group

- **WHEN** an operator corrects two rows and approves their current group once
- **THEN** the system SHALL process exactly the reviewed rows and await independent approval before saving a dashboard or rule

### Requirement: Connection evidence

The assistant SHALL distinguish simulation, configuration and observed live readings.

#### Scenario: Offline device

- **WHEN** a device exists without telemetry
- **THEN** the assistant reports pending connection and guides the next check

#### Scenario: First observation

- **WHEN** a different device reports the same metric while the selected source is offline
- **THEN** the selected connection SHALL remain pending

### Requirement: Rule delivery

A reviewed rule SHALL route independently to multiple authorized destinations with visible delivery outcomes.

#### Scenario: One destination fails

- **WHEN** a test deviation reaches only one of two recipients
- **THEN** the failed delivery is visible and retry skips the successful recipient

#### Scenario: Recovery after restart

- **WHEN** a rule returns to normal after worker restart
- **THEN** the platform SHALL record recovery and suppress duplicate dispatch of already completed transitions

### Requirement: Evidence-based explanation

The assistant SHALL explain observations using authorized time-bounded data and disclose uncertainty.

#### Scenario: Missing observations

- **WHEN** an interval contains no readings
- **THEN** the reply identifies the gap without inferring healthy operation

#### Scenario: Measured anomaly

- **WHEN** an authorized user asks about a temperature excursion
- **THEN** the answer SHALL give the observed values, time interval and units and distinguish possible causes from measurements
