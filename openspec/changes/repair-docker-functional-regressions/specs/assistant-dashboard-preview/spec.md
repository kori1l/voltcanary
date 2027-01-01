## ADDED Requirements

### Requirement: Selected review lifecycle scopes planner operations
The dashboard owner SHALL advertise unavailable intents for the selected review.
The planner provider catalogue and response schema SHALL exclude those intents
for the active subject. Executed creation uses UPDATE_DASHBOARD_DRAFT; an
unexecuted creation review uses REFINE_DASHBOARD_REVIEW. Explicitly selected
reviews SHALL also exclude new creation, preserving the existing domain fence.
Other workflows and a new creation without an explicit selected base remain available.
Planner choices and preparation SHALL use one lifecycle policy. A creation review
that is neither unexecuted nor successful SHALL advertise no edit intent.

#### Scenario: Creation review has no editable result
- **GIVEN** a creation review expired, failed, is running or has an unknown result
- **WHEN** the planner receives that review as its subject
- **THEN** no edit intent is required or offered for it
- **AND** rejection feedback does not demand an unavailable intent

#### Scenario: Rename after an executed creation
- **GIVEN** the caller explicitly selected a successful creation review
- **WHEN** the planner selects its dashboard workflow
- **THEN** UPDATE_DASHBOARD_DRAFT is available and REFINE_DASHBOARD_REVIEW is not
- **AND** CREATE_DASHBOARD cannot replace editing that selected base

#### Scenario: User refines an unexecuted creation preview
- **WHEN** the active selected review is an unexecuted creation preview
- **THEN** REFINE_DASHBOARD_REVIEW remains available
- **AND** editing an already-created draft is not advertised for that preview

### Requirement: Plan control refreshes authoritative state
Successful plan controls SHALL reload durable conversation state even when the
HTTP success response has no body. A client SHALL NOT report a JSON parse failure
after a successfully persisted cancellation. Conflict handling SHALL retain its
existing refresh behavior and exact displayed plan revision fence.

#### Scenario: Cancel returns an empty success response
- **WHEN** the displayed plan is cancelled with HTTP 200 and an empty body
- **THEN** the conversation refresh shows the saved cancellation without a parse error

### Requirement: Executed creation remains immutable during later editing
The planner's scoped provider schema SHALL exclude executed steps and ancestors
of executed dependents from supersession choices. A subsequent edit SHALL retain
the successful creation receipt. After a terminal plan it SHALL start a new graph
using the selected executed review, without dependencies on historical step IDs.
Without a selection, the latest dashboard receipt in the conversation SHALL supply
the subject of a draft edit. That recent result SHALL NOT become the review of the
new plan, a base of other workflows or a reason to refuse another target question.
A failed step whose receipt contains a successful action SHALL stay in history.

#### Scenario: Rename after successful creation
- **WHEN** a user asks to rename the dashboard just created in the same conversation
- **THEN** the planner adds a new edit step without superseding creation history
- **AND** confirmation updates the same dashboard ID preserving unrelated settings

#### Scenario: Next message has no selected review
- **GIVEN** a dashboard creation was confirmed and saved and its plan is terminal
- **WHEN** the next message asks for a change without a selected review
- **THEN** the new plan edits that dashboard through UPDATE_DASHBOARD_DRAFT
- **AND** the creation review, digest and receipt stay unchanged

#### Scenario: Saved draft changed elsewhere
- **GIVEN** the saved dashboard no longer matches its latest receipt
- **WHEN** the next message requests another workflow
- **THEN** that workflow remains available
- **AND** a draft edit still reports the owner's exact conflict without a mutation

### Requirement: A dashboard named by its ID can be renamed
The assistant SHALL look up a dashboard whose ID is stated in the current message
through its owner and the caller's authorization. An editable dashboard SHALL
become a typed step input that every draft edit in that turn must bind. Without a
saved composition of this conversation only its name SHALL be editable, and the
owner's remaining definition SHALL stay unchanged. The owner's current draft
version SHALL fence the update.

#### Scenario: Rename a dashboard created elsewhere
- **WHEN** the user asks to rename an accessible dashboard by its ID
- **THEN** one review shows the new name and confirmation updates that same dashboard
- **AND** widgets, layouts and fields unknown to the assistant are preserved

#### Scenario: Another dashboard is the current subject
- **GIVEN** the conversation already has a different dashboard as its subject
- **WHEN** the message states another dashboard's ID
- **THEN** a step that does not bind the stated dashboard is rejected with an exact correction

#### Scenario: The requested change is not a rename
- **WHEN** only the name of the stated dashboard is editable and the user requests another change
- **THEN** the assistant reports it as unsupported and does not apply a part of the request silently

#### Scenario: The dashboard is read-only, missing or unverified
- **WHEN** the owner denies editing, does not find the dashboard or cannot answer
- **THEN** no edit step is prepared and these outcomes stay distinct

### Requirement: An explicitly empty dashboard is supported
Creation SHALL accept a dashboard without widgets only through an explicit typed
operation. Missing data or an omitted widget SHALL NOT be treated as that request.

#### Scenario: The user asks for an empty dashboard
- **WHEN** the user explicitly requests an empty dashboard for a device
- **THEN** the review contains its name and no widgets, and no note is invented

#### Scenario: Widgets are missing by mistake
- **WHEN** a creation proposal has no widgets and no explicit empty operation
- **THEN** preparation rejects it with DASHBOARD_WIDGETS_EMPTY

### Requirement: Clarification names registered parameters
A skill question SHALL name only parameters registered for that skill. The provider
schema SHALL offer exactly those names, and a rejected name SHALL be reported with
the allowed ones.

#### Scenario: Two devices match one description
- **WHEN** a dashboard request matches several accessible devices
- **THEN** the question asks for deviceId and offers every matching device as a bound choice

### Requirement: Graph corrections name exact plan references
Planner feedback SHALL use the code that canonical graph admission uses and name
the exact step, goal and output IDs for unavailable dependencies, cycles, protected
dependents, uncovered goals and output types. It SHALL NOT accept a graph that
canonical admission rejects, repair a proposal silently or add a model retry.

#### Scenario: Replacement depends on an invalidated step
- **WHEN** a proposal replaces a step and depends on one of its dependents
- **THEN** feedback names that dependency as invalidated by the same proposal
- **AND** it lists the retained and proposed step IDs that remain available

### Requirement: Owner discovery precedes a new dashboard proposal
A new dashboard skill SHALL complete explicit owner discovery before proposing
creation. An absent dashboardDataChoices catalogue SHALL mean uninitialized
discovery, distinct from an explicitly loaded empty catalogue. While discovery
is uninitialized, its provider response schema SHALL admit only NEED_CONTEXT.
The caller's existing owner checks SHALL authorize any requested deviceIds.

#### Scenario: A new global request names an existing device
- **WHEN** a new creation step has no resolved device selection or loaded data choices
- **THEN** the model requests workflow.context with the exact requested deviceIds
- **AND** it cannot propose a note as a substitute for missing data discovery
- **AND** data-bound operations are offered only for discovered compatible dataRef values

#### Scenario: A requested note does not require fabricated telemetry
- **WHEN** explicit owner discovery completes with an empty catalogue
- **THEN** note-only creation remains available through the ordinary immutable review
- **AND** no metric or data reference is invented to satisfy that review
