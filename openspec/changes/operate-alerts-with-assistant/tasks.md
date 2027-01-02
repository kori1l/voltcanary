# Tasks

[Queue and completion rules](../README.md#execution) · [Design](design.md)

## 1. Owner contract

- [x] 1.1 Move alert status, rule scope and notification enums to `common-events`.
- [x] 1.2 Accept an optional `expectedVersion` in `PUT /alert-rules/{id}` and reject a changed rule.

## 2. Reads in the conversation

- [x] 2.1 Add the `AlertReads` port and supply bounded, authorized alert and rule choices to the skills.
- [x] 2.2 Answer `LIST_ALERTS` and `LIST_ALERT_RULES` from owner data in the user's language.
- [x] 2.3 Explain one alert with its condition, stored reading, lifecycle and deliveries, without confirmation.

## 3. Reviewed actions

- [x] 3.1 Prepare and run acknowledgement and closing. Report the actual owner state.
- [x] 3.2 Review a rule change with old and new values, recipients, delay and recovery. Send only the changes with the reviewed version.
- [x] 3.3 Reconcile an uncertain response of these actions without a second effect.

## 4. Routing and console

- [x] 4.1 Route alert questions and actions in the planner and skill guides.
- [x] 4.2 Name the new steps in the console in both languages.

## 5. Verification

- [x] 5.1 Cover success, missing rights, missing data, conflict and repeat with local tests.
- [x] 5.2 Add the dialogues to the verification corpus with expected owner outcomes.
- [x] 5.3 Run the alert dialogues with a live model through the Gateway and compare the saved owner state.
- [x] 5.4 Update the API, flow and architecture documents.

## Evidence, 2027-01-01

Local checks on the working tree above `8f300a78`:

- Java: 942 tests of ai-agent-service and 218 of alert-service passed in one run.
  `AlertActionsTest` covers conflict, repeat and an uncertain response. Its two tests
  of an owner's refusal (403) were added after that run and passed in a focused run.
  `AlertRuleApiTest` covers a rule edited after the review.
- Console: 938 tests and the type check passed.
- `architecture:check`, `structure:check`, `openspec:validate` and `docs:check` passed.
  The 25 corpus grader tests passed.

Live run for 5.3: cases ALERT-01 to ALERT-10 of corpus v7 through the Gateway of an
isolated Docker stack with a copy of the data. The model was `gpt-6-luna`. Deliveries
went to a local receiver. The owner state was saved before and after each turn.

| Case | Last result |
| --- | --- |
| ALERT-01 | The rule was saved, opened and recovered an alert and notified only the named channel. |
| ALERT-02 | Asked for the limit and the recipients, offered only enabled channels, prepared one review. 2 of 2 repeats. |
| ALERT-03 | Named the only available metric and prepared nothing. |
| ALERT-04 | 300 s became 600 s, the first review was replaced and the rule was saved with 600 s. 2 of 2 runs. |
| ALERT-05 | Said that the named channel is disabled and prepared nothing. |
| ALERT-06 | Listed both alerts and explained the chosen one with its reading and delivery. |
| ALERT-07 | Found no open alerts and did not claim that the device works. 5 of 5 repeats. |
| ALERT-08 | Acknowledged and then closed the alert with the user's reason. |
| ALERT-09 | Asked which of two alerts to close and changed nothing. |
| ALERT-10 | Listed the rule and changed only its delay. 2 of 2 runs. |

Defects found by the live runs and fixed: a confirmed rule without a severity was
rejected by the owner; a delay without recovery led to a wrong question; questions
offered a disabled channel; two list requests ended without an answer, most likely
because the skill guide contradicted the device that the plan had already bound.

Limits of this evidence: the agent graded the answers by reading them, without the
report grader. The wording for the recovery of a new rule and for a bound device in
`LIST_ALERTS` changed after the full run, and only ALERT-02 and ALERT-07 were repeated
on it. The console was checked by its tests and not opened against the live stack.
