# parallel-local-development Specification

## Purpose

Keep shared Docker verification exclusive across local worktrees while allowing independent interface design.

## Requirements
### Requirement: Exclusive shared verification
Local verification SHALL serialize cooperating stack mutations across worktrees and reject a foreign checkout.

#### Scenario: Busy stack
- **WHEN** another checkout holds the lock
- **THEN** wait up to the configured timeout without starting a competing command

#### Scenario: Candidate verification
- **WHEN** a clean candidate is requested
- **THEN** use a distinct project and volumes and keep the prior project recoverable

### Requirement: Autonomous design
The design server SHALL support local examples without Docker.

#### Scenario: Gateway unavailable
- **WHEN** the designer opens a local pump or device fixture
- **THEN** the example remains interactive without real writes
