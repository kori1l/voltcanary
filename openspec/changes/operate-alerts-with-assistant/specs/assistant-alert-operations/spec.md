# assistant-alert-operations Specification

## ADDED Requirements

### Requirement: Alert questions are answered from owner data

The assistant SHALL answer questions about current alerts, existing alert rules and
the reason for one alert in the same turn, without confirmation and without
changing data. The server SHALL write the answer from records read with the
caller's authorization, in the language of the conversation.

#### Scenario: Alerts that need attention

- **GIVEN** an account has one open and one acknowledged alert
- **WHEN** the user asks what needs attention now
- **THEN** the answer lists both with name, device, severity, state and opening time
- **AND** it states when the list was read

#### Scenario: No current alerts

- **GIVEN** an account has no open or acknowledged alerts
- **WHEN** the user asks what needs attention now
- **THEN** the answer says that there are none
- **AND** it does not claim that the equipment works correctly

#### Scenario: More alerts than one answer shows

- **GIVEN** more alerts match than one answer can list
- **WHEN** the answer is written
- **THEN** it gives the full count and says that only the newest ones are shown

### Requirement: An alert explanation separates facts from causes

An explanation SHALL state the device, the condition of the rule, the stored
reading at the opening, the lifecycle and the outcome of each notification. It
SHALL report missing facts as missing and SHALL NOT state a cause or a forecast.

#### Scenario: One delivery failed

- **GIVEN** an alert notified one channel and failed to notify another
- **WHEN** the user asks why the alert opened and who was told
- **THEN** the answer names both channels with their separate outcomes

#### Scenario: The rule changed after the alert opened

- **GIVEN** the rule of an alert was edited after the opening
- **WHEN** the user asks for an explanation
- **THEN** the answer shows the current condition and says that it was edited later

### Requirement: The assistant resolves alerts and rules itself

The assistant SHALL choose an alert or a rule only from records read for the
caller, and SHALL ask with the real names when several records match. It SHALL NOT
ask for an ID. The server SHALL reject a command with any other record.

#### Scenario: Two alerts match

- **GIVEN** two current alerts have the same name on different devices
- **WHEN** the user asks to acknowledge the alert by this name
- **THEN** the assistant asks which device is meant and changes nothing

#### Scenario: A record of another account

- **WHEN** a command names an alert that is not in the caller's list
- **THEN** no review is prepared

### Requirement: Alert actions are reviewed and report the owner state

Acknowledging and closing an alert SHALL require confirmation of a review that
names the alert and the effects of the action. The result SHALL be the state read
from the owner after the action.

#### Scenario: Acknowledge an alert

- **GIVEN** an open alert
- **WHEN** the user asks to take it into work and confirms the review
- **THEN** the owner stores the alert as acknowledged by this user
- **AND** the answer says that the alert stays active until recovery or closing

#### Scenario: The alert closed before confirmation

- **GIVEN** a review to acknowledge an open alert
- **WHEN** the alert recovers before the user confirms
- **THEN** the alert stays closed and the answer says so

#### Scenario: Close an alert by hand

- **WHEN** the user asks to close an alert
- **THEN** the review shows the reason or its absence
- **AND** it says that the recipients are not notified

### Requirement: A new rule is complete before confirmation

The review of a new rule SHALL show its severity, delay and recovery. A severity
that the user did not name SHALL be a warning. A rule with a delay SHALL recover
automatically. A question about recipients SHALL offer only enabled channels.

#### Scenario: A delay without a stated severity

- **WHEN** the user asks for a warning after five minutes above a limit
- **THEN** the review shows the severity, the delay and automatic recovery
- **AND** the confirmed rule is saved with the same values

#### Scenario: Recipients are not named

- **GIVEN** two enabled channels and a disabled one
- **WHEN** the user asks for a warning without naming recipients
- **THEN** the question names only the two enabled channels

### Requirement: A rule change shows old and new values

The review of a rule change SHALL list each changed setting with its old and new
value. The owner SHALL apply only these changes, and only to the reviewed version.

#### Scenario: Change the delay

- **GIVEN** a rule with a limit, a delay and one recipient
- **WHEN** the user asks for a longer delay and confirms
- **THEN** the review shows the old and the new delay
- **AND** the limit and the recipient stay as they were

#### Scenario: The rule was edited after the review

- **GIVEN** a reviewed rule change
- **WHEN** another user changes the rule before the confirmation
- **THEN** the owner keeps the other user's change and the step fails

#### Scenario: Alerts of the changed rule are open

- **GIVEN** a rule with automatic recovery has an open alert
- **WHEN** its change is reviewed
- **THEN** the review says that the open alert must be closed by hand
