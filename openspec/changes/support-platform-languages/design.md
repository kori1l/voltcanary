# Design

## List of languages

`frontend/src/i18n/languages.json` maps each language code to the name that its speakers use. The TypeScript type, the
picker and the resource loading come from this file. `PlatformLanguage` in `common-web` is the same closed set for Java.
`npm run i18n:check` fails when the two lists differ, or when a language lacks a message file, a key, a plural form or a
placeholder in the console or in a service.

To add a language:

1. Add its code and name to `languages.json`, and its constant to `PlatformLanguage`.
2. Add `locales/<code>.json` and one `*-messages_<code>.properties` for each service that has messages.
3. Run `npm run i18n:check`. It names everything that is missing.

An unsupported language is answered in English. Regional variants use their base language: `es-MX` gets Spanish.
Chinese is Simplified Chinese with the code `zh`.

## Language of the assistant

There is one rule: the assistant writes in the language that the user selected in the console. That is also the language of
the labels, questions and errors around the answer, so one card never mixes two languages. Following the language of each
message was rejected: the server-owned texts of the same card would stay in the selected language, and short messages such
as “ok” or a device name have no language.

The request carries the language in `Accept-Language`. `AnswerLanguage` adds one instruction at the end of the system
instructions of each model call. Prompts and examples name no answer language themselves. Names and quoted texts from the
user are copied unchanged, and codes, keys and references are never translated.

## Dashboard templates

The titles, tasks and panel names of the built-in templates are messages of the dashboard service. A prepared dashboard
keeps the texts that the user reviewed. The digest that compares the review with the state at creation leaves these texts
out, so a user who changes the language between the two steps can still create the reviewed dashboard.

## Recognition patterns

The current planning runtime lets the model interpret the message and needs no patterns. The earlier planning path and a few
deterministic shortcuts, such as an explicit name or a relative period, use `ai-agent-input-patterns.properties`. The
patterns cover the five languages. They are a shortcut and not a condition for a new language: without a match the model
decides. They grant no access; the owner services enforce permissions.

## Loading

English is part of the main bundle, because it is the fallback. The other languages are separate chunks that load on
selection. The console renders after the selected language is loaded, and it changes the language only when the new texts
are there, so a screen never shows half of each.
