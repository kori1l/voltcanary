## ADDED Requirements

### Requirement: Webhook Destinations Are Validated Before Persistence

Webhook channels SHALL require an absolute HTTP(S) URL with a host on create
and update, through the notification provider validation boundary.

#### Scenario: Invalid webhook channel is submitted

- **WHEN** an operator creates or updates a webhook with a missing, malformed, relative or unsupported-scheme destination
- **THEN** the API SHALL reject the request before persisting the invalid configuration.

#### Scenario: Local test webhook is configured

- **WHEN** an operator supplies a valid local HTTP fixture URL
- **THEN** URL validation SHALL accept it without dispatching a notification.
