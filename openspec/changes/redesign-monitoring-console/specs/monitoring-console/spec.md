## ADDED Requirements

### Requirement: Responsive entry

The console SHALL offer optional demo and own-equipment entry with manual controls accessible when AI is unavailable.

#### Scenario: Model outage

- **WHEN** a user opens the console during an outage
- **THEN** the user can inspect readings and edit permitted settings manually

#### Scenario: Optional demo

- **WHEN** a new user chooses personal equipment
- **THEN** the console SHALL open setup without provisioning simulator data

### Requirement: Readable operations

Launch views SHALL preserve usable content and actions on tablet, phone and desktop without page-wide horizontal overflow.

#### Scenario: Long labels

- **WHEN** a tablet user filters a device list with long localized labels
- **THEN** filters can collapse, active criteria remain visible and complete values and row actions remain accessible

#### Scenario: Phone review

- **WHEN** a user reviews a group on a phone
- **THEN** every row can be inspected and corrected before confirmation

#### Scenario: Keyboard navigation

- **WHEN** a user opens and cancels a confirmation using the keyboard
- **THEN** focus SHALL return to the invoking control and no change SHALL be saved
