# Hosted pilot and public trial

Qualify the selected hosted build, enabled features, infrastructure and operating procedures against independent pilot and public trial decisions.

Reuse the audit and production readiness checklist. Before tests record agreed limits for traffic, retention, model cost, response time, recovery time and data loss. Missing targets or evidence block the corresponding decision. Retain sanitized build IDs, configuration, results, dates and accountable owners.

Reuse existing AI qualification scenarios on the selected provider for launch paths. Full configurable-platform acceptance and economy-model selection retain their separate G8 then A6 sequence. Exclude unqualified features at the server boundary.

## Starting points

Use [production readiness](../../../docs/target/production-readiness.md), [audit](../../../docs/current/product-audit.md) and [AI verification](../standardize-ai-chat-verification/tasks.md). Inspect deploy manifests and actual CI before choosing the environment.

## Decisions and dependencies

Freeze targets with the operator before qualification. Keep a signed-off record per candidate in the operations documentation, pointing to redacted reports outside source control. Include build digest, configuration revision, enabled surfaces, test time, operator, expected and actual values, verdict, exception and retest owner. Changes invalidate affected evidence. No external release follows automatically from a checklist.

## Repeatable acceptance example

Evaluate three cases. Missing restore evidence blocks both. A successful real installation without public rate-limit evidence permits only the pilot if other shared checks pass. Successful public tests without client equipment leave pilot acceptance pending.

Use the [execution rules](../README.md#execution) and map each result to the scenario and task ID.
