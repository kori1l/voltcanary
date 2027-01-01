## ADDED Requirements

### Requirement: Exact owner-backed latest telemetry answer
The assistant SHALL register READ_LATEST_TELEMETRY separately from navigation and
SHALL execute it only through the existing owner-scoped review and receipt path.
Metric names and units SHALL come from current authorized owner discovery.
Observation values and times SHALL come from the owning telemetry read API,
never from a model proposal or a newer batch for another metric.

#### Scenario: A newer batch does not hide an older selected metric
- **WHEN** a caller requests the latest activePowerW and a newer batch contains only voltageV
- **THEN** the owner returns the most recent activePowerW value and its own timestamp
- **AND** the assistant returns that exact value/unit/timestamp with an explicit asOf

#### Scenario: Empty evidence and owner denial stay distinct
- **WHEN** current owner discovery contains no persisted metrics
- **THEN** the result is NO_DATA without a fabricated value or observation timestamp
- **WHEN** owner access or transport fails
- **THEN** no successful evidence or navigation result is returned

### Requirement: Explicit freshness and durable read provenance
The result SHALL carry availability, observation time, asOf and signed age.
Available evidence older than ten minutes SHALL be STALE, future-dated evidence
SHALL be FUTURE, and all other available evidence SHALL be FRESH. Zero SHALL be
retained as a measured value. The ordinary persisted assistant summary SHALL
show value, unit, time and freshness without a model inventing those fields.

#### Scenario: Receipt replay is historical evidence
- **WHEN** the same read receipt is replayed
- **THEN** the recorded evidence and asOf remain unchanged without a new owner/model call
- **AND** a new latest-reading request uses a new ordinary reviewed read

#### Scenario: Read-only execution preserves the immutable review fences
- **WHEN** the caller executes an authorized read-only review with confirmed=false
- **THEN** the read uses the exact review version/digest and the existing graph and receipt path
- **AND** a mutating review still rejects confirmed=false before dispatch

#### Scenario: A question about stored evidence is answered in the same turn
- **WHEN** a user turn prepares a conversation read that requires no confirmation
- **THEN** the server executes that exact review once through the same fences and receipt path and returns its answer
- **AND** the transcript does not state that the user confirmed anything
- **AND** if the read cannot start, the turn stays saved and the review keeps its explicit read action

#### Scenario: A speed reading answers whether the vehicle moves
- **WHEN** the latest reading is a measured speed
- **THEN** the summary says whether the vehicle stands still or moves
- **AND** a stale reading is described as the state at its measurement time, and a future one is not interpreted

### Requirement: Planner facts stay scoped to receipt evidence
The planner provider schema SHALL admit fact_ref only for exact currently
offered facts[].factId values and SHALL omit that alternative when none exist.
For each intent input it SHALL additionally admit only facts whose stored owning
type equals the registered parameter type. Similar UUID strings or scalar/array
JSON shapes SHALL NOT establish compatibility. Provider guidance SHALL expose
these types from registry/receipt metadata without changing canonical facts.
Structural validation SHALL reject an unavailable fact ID without inventing or
silently repairing a binding.

#### Scenario: An explicitly named device is not a fabricated fact
- **WHEN** a new conversation names a device UUID but contains no receipt facts
- **THEN** that UUID cannot be used as a fact_ref
- **AND** the domain skill can load its authorized workflow context with deviceIds

#### Scenario: A created dashboard receipt is not a device binding
- **GIVEN** the conversation contains a receipt-backed dashboard-id fact
- **WHEN** the planner prepares an edit with device-id or array routing inputs
- **THEN** that fact is not offered for those inputs
- **AND** an edit may use inputs=[] with its selected review subject

#### Scenario: Different field names may share an owning type
- **GIVEN** a source receipt output dataSourceId has type source-id
- **WHEN** a sourceId input is registered with type source-id
- **THEN** its fact remains bindable despite the different field names
