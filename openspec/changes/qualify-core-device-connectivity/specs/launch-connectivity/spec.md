## ADDED Requirements

### Requirement: Four protocol acceptance

Each of HTTP, MQTT, Modbus TCP and OPC UA SHALL independently demonstrate correctly attributed live data and a triggered rule on the candidate build.

#### Scenario: One path missing

- **WHEN** only three protocols have passing evidence
- **THEN** four-protocol release acceptance remains blocked

#### Scenario: Incorrect connection

- **WHEN** a connector fails authentication or mapping validation
- **THEN** the system SHALL report a safe diagnostic and prevent misattributed telemetry

### Requirement: Loss and recovery

Each path SHALL expose stale data and resume correctly after reconnection.

#### Scenario: Source outage

- **WHEN** a source stops and returns with a known new value
- **THEN** the stale interval remains distinguishable and new readings reach only the intended device

#### Scenario: Freshness after replay

- **WHEN** a previously processed observation is replayed after reconnect
- **THEN** an old value SHALL NOT masquerade as a fresh observation

### Requirement: Executable source profiles

The platform SHALL validate the selected adapter profile before activation and at runtime, isolate credential and endpoint access and reject ambiguous mappings.

#### Scenario: Industrial connection

- **WHEN** an OPC UA source uses a granted endpoint reference, browse path, certificate identity and explicit security mode
- **THEN** the platform SHALL resolve one node per mapping, verify trust and validity, and refuse any downgrade or partial activation

#### Scenario: Independent messaging sessions

- **WHEN** authenticated MQTT brokers operate concurrently and one loses its session
- **THEN** the other session SHALL remain isolated and healthy, and retained or retried deliveries SHALL NOT advance freshness incorrectly

#### Scenario: Poll limits and clock provenance

- **WHEN** an HTTP response exceeds its limit, a Modbus group exceeds its shared deadline or a requested source clock is missing
- **THEN** the platform SHALL reject incomplete groups, preserve healthy sibling progress and distinguish receipt time from confirmed observation time
