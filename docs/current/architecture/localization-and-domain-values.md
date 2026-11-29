# Localization and domain values

The console uses i18next, react-i18next and the browser language detector.
`frontend/src/i18n/locales/{en,ru}.json` own presentation text. English is the
fallback; a saved `voltcanary.language` preference takes precedence over browser
language. The picker is available on authentication screens and in desktop/mobile
navigation. Changing language preserves forms and active work. The document
language, date/number formatting and API `Accept-Language` follow the selection.

Use `useTranslation()` in React components and `Trans` for complete sentences
containing markup. Use named interpolation and i18next plural forms rather than
concatenating translated words or branching on language. Non-React presentation
helpers use the shared `t` function. Translation keys are checked by TypeScript.
Module-level labels resolve at use time, so a language switch cannot freeze them
in the startup language. User names, entered data and retained chat messages are
not translated retrospectively.

Server-owned messages in ai-agent-service, dashboard-service and device-service
use typed message enums and UTF-8 `*-messages.properties` / `*-messages_ru.properties`.
`LocalizedMessages` uses Spring's request locale with the bundle's English fallback,
independent of the host's fallback locale. Recognition patterns and model examples
live in the invariant `ai-agent-language.properties` bundle. They are multilingual
input data and must never vary with the current presentation locale. Model-generated
content and existing persisted messages retain their own language; selecting a
console language does not translate their history.

Closed business sets use domain enums or const objects with derived TypeScript
types, rather than display labels. Assistant plan/step/control/consultation states
and identity roles/statuses are validated with Zod at the changed API boundaries.
Preparation failures use stable `PlanningFailure` diagnostic codes, transported in
the existing safety-note list; failure classification and automatic replies never
match summary prose or provider-error sentences. Assistant enum parity is checked
against the canonical protocol schema. Intent IDs
and provider types remain catalog-owned extensible identifiers. Do not put arbitrary
names, metric keys or every transport string into one global enum.

Dashboard navigation groups, catalog tabs and editor states have stable machine
values with separate presentation keys. Delivery attempts persist the
`NotificationEventType` enum as its existing string representation:
`ALERT_CREATED`, `ALERT_ESCALATED`, `NOTIFICATION_TEST`. Unknown delivery events are
rejected before lookup or persistence. Public JSON labels and persisted event names
retain their existing wire values. Conversation titles are initialized from the
first input event, without comparing translated placeholder text.

Run `cd frontend; npm run i18n:check; npm run typecheck; npm run lint; npm run test; npm run build`.
The localization check covers catalog parity, language-specific plurals,
interpolation/component parity, visible JSX text and Cyrillic in Java, Python and
TypeScript source. Multilingual test inputs live in JSON/properties fixtures.
Run backend tests for message loading, notification persistence and conversation
title behavior; resource changes are executable behavior and need verification.
