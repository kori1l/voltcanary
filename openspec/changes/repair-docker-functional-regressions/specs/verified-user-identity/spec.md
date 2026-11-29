## ADDED Requirements

### Requirement: Optional Recovery Mail Configuration Does Not Fail Identity Health

Identity health SHALL distinguish unconfigured optional mail from a configured
SMTP dependency that is unavailable. Recovery requests SHALL keep their explicit
unavailable response when mail is not configured.

#### Scenario: SMTP host is blank

- **WHEN** identity starts without an SMTP host
- **THEN** its mail health contributor SHALL report unconfigured without connecting to localhost
- **AND** unrelated identity operations SHALL remain healthy.

#### Scenario: Configured SMTP is unreachable

- **WHEN** a nonblank SMTP host is configured but cannot be reached
- **THEN** mail health SHALL report DOWN rather than hide the failure.
