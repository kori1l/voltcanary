> **Optional** · [Current queue and completion rules](../README.md#execution)
> Started on explicit request. Independent of the launch order.

# Implementation and verification

- [x] 1.1 Define the list of languages once for the console and once for the services, and compare them in `i18n:check`.
- [x] 1.2 Load the texts of the selected language on demand and render after they are available.
- [x] 1.3 Format dates, times, numbers and lists in the selected language instead of the browser language.
- [x] 1.4 Show statuses, severities, types and other platform codes through one translated dictionary, and decide by status or code instead of by message text.
- [x] 2.1 Translate the console texts into Spanish, German and Simplified Chinese.
- [x] 2.2 Translate the messages of the identity, device, dashboard and assistant services.
- [x] 2.3 Send account emails in the language of the request that caused them.
- [x] 3.1 Remove the fixed answer language from the assistant prompts and state the selected language in each model call.
- [x] 3.2 Send the selected language from the assistant to the owner services.
- [x] 3.3 Cover the five languages in the recognition patterns.
- [x] 4.1 Run the console and backend checks and look at each language in a browser on desktop and mobile width.
- [ ] 4.2 Check the answers of a live model in the five languages. Needs authorization for a paid run.
- [x] 4.3 Check the five languages against the running services in Docker: account emails, errors, templates, review cards and the console pages.
