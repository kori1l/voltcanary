# commercial-usage Specification

## Purpose

Bound resource creation and paid execution across personal accounts and companies. Preserve owner receipts and protect customer assets when a trial ends or converts.

## Requirements
### Requirement: Shared allowance

Every creation path SHALL enforce the selected account's agreement and reject over-limit batches before mutation.

#### Scenario: Concurrent admission

- **WHEN** two employees request the last device slot concurrently
- **THEN** only one succeeds and the rejected request shows the remaining allowance

#### Scenario: Batch exceeds capacity

- **WHEN** three devices are submitted against two available slots
- **THEN** all entry points SHALL reject the batch without creating a device or consuming a slot

### Requirement: Paid execution

The platform SHALL meter user turns independently of bounded provider calls and prevent duplicate charges.

#### Scenario: Retry after disconnect

- **WHEN** a completed turn is retrieved again
- **THEN** no new provider call or user charge occurs

#### Scenario: Budget exhausted

- **WHEN** a retry would exceed the cost ceiling
- **THEN** execution stops before dispatch and explains the limit

#### Scenario: Unavailable policy

- **WHEN** the agreement cannot be verified for a new paid request
- **THEN** the provider SHALL receive no call and the client SHALL receive an actionable reason

### Requirement: Trial lifecycle

Trial consumption SHALL be bounded and trial cleanup scoped to expired trial data.

#### Scenario: Upgrade

- **WHEN** a trial converts before cleanup
- **THEN** the cleanup skips converted assets and subsequent use follows the contract

#### Scenario: Expired trial

- **WHEN** an expired trial still has running simulators
- **THEN** trial execution SHALL stop and cleanup SHALL exclude unrelated company data

