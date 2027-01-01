# Backend Architecture

## ADDED Requirements

### Requirement: Services Do Not Embed Persistence Or Transport Details

Service and domain packages SHALL access databases, message brokers and HTTP through repositories, ports or adapters, and SHALL report failures with typed application errors.

#### Scenario: Service needs stored data

- **WHEN** a service class reads or writes stored data
- **THEN** it SHALL call a repository or a persistence port
- **AND** it SHALL NOT use `JdbcTemplate`, `EntityManager` or `KafkaTemplate` directly.

#### Scenario: Service rejects a request

- **WHEN** service or domain code rejects an operation
- **THEN** it SHALL throw an application exception with a typed error code
- **AND** the HTTP status SHALL be chosen in the inbound adapter.

#### Scenario: Controller needs an outbound capability

- **WHEN** a controller needs data from an outbound adapter
- **THEN** it SHALL call an application service or a port
- **AND** it SHALL NOT import the adapter class.

### Requirement: Collaborators Are Injected

Spring-managed classes SHALL receive clients, stores, mappers and clocks through their constructor.

#### Scenario: Class needs a client or a mapper

- **WHEN** a managed class needs an HTTP client, a store, a JSON mapper or the current time
- **THEN** the dependency SHALL be passed to the constructor
- **AND** the class SHALL NOT create it, receive it through a field or replace it after construction.

### Requirement: Collection Reads Are Bounded And Batched

Reading related data for a collection SHALL use a number of queries and remote calls that does not grow with each item.

#### Scenario: Data is needed for many items

- **WHEN** an operation needs related data for a list of items
- **THEN** it SHALL read the data in batches with a declared limit
- **AND** a test SHALL verify that the number of queries or calls does not grow with each item.

#### Scenario: Item is missing or forbidden

- **WHEN** a batch contains an item that is missing or not allowed for the caller
- **THEN** the result SHALL follow the same access rule as a single read
- **AND** the item SHALL NOT be disclosed.

### Requirement: Transactions Exclude Remote Calls

A database transaction SHALL NOT stay open while the service waits for another service.

#### Scenario: Operation needs both a remote answer and a write

- **WHEN** an operation needs data from another service and also writes to the database
- **THEN** the remote call SHALL finish before the transaction starts, or run after it commits
- **AND** a failure between the steps SHALL be safe to retry.

### Requirement: Process Memory Is Bounded

State kept in memory by a managed class SHALL have a size limit, an expiry or an explicit removal.

#### Scenario: State is stored by an external identifier

- **WHEN** a class keeps entries by device, source, run, event or client address
- **THEN** finished or expired entries SHALL be removed
- **AND** a test SHALL verify the removal.

### Requirement: Failures Stay Visible

Code that handles a failure SHALL leave a safe trace of its reason.

#### Scenario: Exception is replaced or ignored

- **WHEN** a catch block replaces or ignores an exception
- **THEN** it SHALL keep the cause, record a safe reason code or document why neither is needed
- **AND** private data SHALL NOT be written to logs.

#### Scenario: Metric cannot be read

- **WHEN** the value of an operational metric cannot be read
- **THEN** the metric SHALL show that the value is unknown
- **AND** it SHALL NOT report zero.

### Requirement: Internal Credentials Have No Default Outside Local Development

Services SHALL refuse to start outside local development when an internal service credential is missing or equals a published development value.

#### Scenario: Credential is missing in a deployed environment

- **WHEN** a service starts outside local development without its own internal credential
- **THEN** startup SHALL fail with a message that names the missing setting
- **AND** the message SHALL NOT contain a credential value.

### Requirement: Quality Checks Prevent Regressions

Repository checks SHALL reject new violations of the layer, injection and size rules in services and shared modules.

#### Scenario: Cleaned category is violated again

- **WHEN** a change adds a violation in a category that has been cleaned
- **THEN** the repository check SHALL fail and name the file and the rule.

#### Scenario: Category still has known violations

- **WHEN** a category has a recorded baseline of known places
- **THEN** the check SHALL fail for every place outside the baseline
- **AND** the baseline SHALL NOT grow.
