# Support five platform languages

## Why

The console has English and Russian resources, but one screen can still mix them. The assistant prompts demand Russian
answers from every user, the assistant service does not tell the other services which language the user reads, some dates
follow the browser instead of the selected language, and account emails are always English.

The platform must support English, Russian, Spanish, German and Simplified Chinese, and adding another language later must
not require changes in the program logic.

## What changes

- One list of supported languages for the console and one for the services. A check compares both with the resource files.
- Complete console and service texts in Spanish, German and Simplified Chinese.
- The assistant writes its answers in the selected language. Names that the user gave stay as written.
- Requests from the assistant to the owner services carry the selected language.
- Dates, times and numbers follow the selected language everywhere in the console.
- Account recovery and email verification messages use the language of the request that caused them.
- The console loads only the texts of the selected language, with English as the fallback.

## Capabilities

- `platform-languages` is a new capability.

## Impact

Affects `frontend/src/i18n`, `common-web`, the message resources of the identity, device, dashboard and assistant services,
and the assistant prompts. Live assistant evidence recorded with the earlier prompts does not qualify the changed ones.

Alert notifications by email and Telegram stay English. Their recipients have no stored language, so they need a separate
decision about where that preference belongs.
