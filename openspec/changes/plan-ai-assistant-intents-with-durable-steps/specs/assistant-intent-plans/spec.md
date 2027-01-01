## ADDED Requirements

### Requirement: Typed generic resource dependency bindings

New configurable plan steps SHALL bind exact versioned schema/data/import/mutation resources through successful owner receipts, record local reference resolution and prevent UNKNOWN remote operations from becoming confirmed dependency facts.

#### Scenario: Compound schema creation
- **WHEN** one plan creates a schema then imports rows and publishes a rule
- **THEN** later steps use actual receipt-resolved IDs and exact validated revisions

#### Scenario: Cancelled mutation timeout
- **WHEN** a remote write is uncertain when the plan is cancelled
- **THEN** the plan retains UNKNOWN reconciliation identity and never treats cancellation as rollback



### Requirement: Model-selected typed intent planning
The assistant SHALL interpret user intent and continuation through model decisions over an authorized compact intent catalogue and relevant actual dialogue. Code SHALL NOT route free-form language by regex, keywords or previous-question wording; the model SHALL receive and interpret relevant prior questions and messages.

#### Scenario: Multi-intent request
- **WHEN** the user requests device creation, source connection and a dashboard
- **THEN** the model may propose dependent steps and the server validates their contracts before scheduling

#### Scenario: Several devices named in one sentence
- **WHEN** the user asks to create several devices and names them in an ordinary sentence
- **THEN** the plan contains one independent creation step per device with its own goal and review
- **AND** a dashboard requested for one of them depends only on that device's step
- **AND** a pasted list with one device per row still uses the single group review
- **AND** a step prepares only its own goal and does not request another plan because the message names other results

#### Scenario: A purpose does not name the device
- **WHEN** the user states only what a new device is for, without saying what it is
- **THEN** the assistant asks what exactly it is and prepares no review

#### Scenario: Question offers choices
- **WHEN** the assistant asks a question with a list of possible answers
- **THEN** the console shows every answer under the question and sends the chosen one as the user's message
- **AND** a chosen device becomes the selected device of that message and of the following turns
- **AND** choices for devices with the same name show what differs between them, or a short ID when nothing does
- **AND** text the user has typed but not sent is kept
- **AND** an expired, cancelled or failed plan offers no answers

#### Scenario: Name is an open decision
- **WHEN** the user says that the device name is not chosen yet
- **THEN** the assistant asks for the name and prepares no review until a name is given or the choice is delegated
- **AND** it answers side questions in the meantime and keeps the values already supplied
- **AND** a request that merely omits the name still receives a proposed name in its review

#### Scenario: Paraphrased continuation
- **WHEN** the user refers to an earlier created resource using a different natural-language phrasing
- **THEN** the model can select a provided confirmed fact without adding a phrase matcher

#### Scenario: Standalone greeting
- **WHEN** the model identifies a standalone greeting or social check-in
- **THEN** it returns GREETING with a reply in the user's language and offers the available device and dashboard creation options
- **AND** the server saves the reply with empty steps and goals, no review or owner mutation, and completes a fresh turn successfully
- **AND** a greeting with an operational request follows normal intent planning

#### Scenario: Known-step follow-up
- **WHEN** one persisted step is awaiting the user's reply or refinement
- **THEN** its skill may interpret that reply directly without a mandatory extra planner call, and model-returned REPLAN_REQUIRED triggers explicit replanning under the same budget if the meaning leaves the skill's scope

#### Scenario: Candidate selection for a growing catalogue
- **WHEN** intent retrieval is enabled for a user turn
- **THEN** the server derives candidates from registered skills and applies current access and capabilities, preserving active steps and necessary dependencies
- **AND** the candidate catalogue and planner output schema describe the same allowed intent IDs
- **AND** an incomplete search uses bounded catalogue expansion or clarification before concluding that a workflow is unsupported

### Requirement: Durable dependency and receipt state
Plans SHALL preserve revisions, retained goals, explicit amendments, confirmed facts and completed receipts across turns and restart; downstream steps SHALL require successful typed dependencies and current access.

#### Scenario: Creation succeeds and connection fails
- **WHEN** a later retry resumes the workflow
- **THEN** the existing device receipt is reused and another device is not created

#### Scenario: Unknown dependency
- **WHEN** a dependency has uncertain execution
- **THEN** downstream composition waits for receipt reconciliation rather than treating the proposed output as real

#### Scenario: Process stops during execution
- **GIVEN** a confirmed step was dispatched and the process stopped before recording its result
- **WHEN** the user reloads the conversation after the request lease ends
- **THEN** the console offers a receipt check for that step
- **AND** the check reconciles the existing receipt without creating a second result

#### Scenario: Independent steps are confirmed together
- **GIVEN** two independent steps of one plan each await their own confirmation
- **WHEN** the user confirms both before either finishes
- **THEN** both executions may run at the same time and each saves only its own step and receipt
- **AND** an uncertain or failed execution does not change the other step's result
- **AND** a message or another plan change still waits until the running confirmations finish
- **AND** one review is dispatched at most once

#### Scenario: Plan lifetime ends
- **GIVEN** an unfinished plan has expired and its conversation is still retained
- **WHEN** the user reloads the conversation
- **THEN** every reader reports EXPIRED with no answerable question or executable review
- **AND** the next message starts a new plan while confirmed results are kept
- **AND** a plan that already succeeded still reports its result

#### Scenario: Plan changes
- **WHEN** the user amends pending work
- **THEN** completed steps remain recorded and affected unconfirmed reviews are invalidated

#### Scenario: Follow-up after a completed plan
- **WHEN** the user requests a dashboard for a device created in an earlier completed plan of this conversation
- **THEN** retained scoped resource events and successful receipts let the model bind the new plan to that actual device without recreating it
