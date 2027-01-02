## ADDED Requirements

### Requirement: Supported languages

The platform SHALL support English, Russian, Spanish, German and Simplified Chinese in the console and in the texts that its
services write for the console. It SHALL answer in English when the requested language is not supported.

#### Scenario: Select a language

- **WHEN** the user selects one of the supported languages
- **THEN** the console SHALL show its labels, dates and numbers in that language without losing entered data
- **AND** it SHALL keep the choice for the next visit and send it with each API request

#### Scenario: Regional or unsupported language

- **WHEN** a request names a regional variant of a supported language
- **THEN** the service SHALL use the supported base language
- **AND** a request with an unsupported language SHALL be answered in English, whatever the language of the host

#### Scenario: Status, severity or type

- **WHEN** the console shows a platform code such as a device status, an alert severity or a device type
- **THEN** it SHALL show the name of the code in the selected language
- **AND** it SHALL keep the given name of a type that the platform does not know

### Requirement: Complete translations

The repository check SHALL fail when a supported language lacks a console or service message, a plural form that the language
needs, or a placeholder of the English text.

#### Scenario: Add a language

- **WHEN** a developer adds a language to the list without all its message files
- **THEN** the check SHALL fail and name the missing files or keys

### Requirement: Language of the assistant

The assistant SHALL write its answers, questions, titles and suggestions in the language that the user selected in the
console. It SHALL keep names and quoted texts from the user unchanged.

#### Scenario: Message in another language

- **WHEN** a user with the German console writes a request in Russian and gives a name in Russian
- **THEN** the answer SHALL be in German and the name SHALL stay exactly as written

#### Scenario: Error from an owner service

- **WHEN** an owner service rejects an operation that the assistant requested
- **THEN** the text of the rejection SHALL be in the language that the user selected

#### Scenario: Language changed before confirmation

- **WHEN** a user reviews a dashboard from a template, selects another language and then confirms the creation
- **THEN** the platform SHALL create the dashboard with the texts that the user reviewed

### Requirement: Language of account emails

Password reset and email verification messages SHALL use the language of the request that caused them, including when a
background worker sends them later.

#### Scenario: Delayed delivery

- **WHEN** a user requests a password reset in Spanish and the mail server accepts the message only on a later attempt
- **THEN** the message SHALL be in Spanish
