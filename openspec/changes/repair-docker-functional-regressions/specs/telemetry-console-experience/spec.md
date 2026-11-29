## ADDED Requirements

### Requirement: SQL Timestamp Runtime Uses UTC

Docker Java processes and Maven test forks SHALL explicitly use UTC for JDBC
timestamp interpretation. Other Java launchers SHALL use the same UTC timezone
when accessing the current SQL timestamp storage contract.

#### Scenario: Historical range crosses a repeated local DST hour

- **WHEN** the supported UTC runtime reads a historical range spanning a DST change
- **THEN** local clock repetition SHALL NOT change point counts or range membership
- **AND** tests SHALL preserve the full expected raw point count.

### Requirement: Device Latest Reads Have A Matching Time Index

Persisted measurements SHALL provide a device/time index for device-wide latest
timestamp reads, preserving the existing latest-evidence response semantics.

#### Scenario: Populated inventory requests latest evidence

- **WHEN** the inventory requests latest telemetry for devices with retained history
- **THEN** the database SHALL support an indexed device-wide latest timestamp lookup
- **AND** adding the index SHALL NOT change the selected timestamp or measurements.
