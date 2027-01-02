# Design

## Starting point

Each assistant operation is an `AgentTool` with a skill package. The planner
chooses the intent, the skill model proposes a typed command, the server prepares
a review and `ToolExecutor` runs it. Two kinds of tools exist already:

- conversation reads (`READ_LATEST_TELEMETRY`, `CHECK_CONNECTION`,
  `EXPLAIN_TELEMETRY_INTERVAL`) run in the same turn without confirmation and the
  server writes the answer;
- reviewed writes (`CREATE_ALERT_RULE`) fix every fact before confirmation.

Alert operations use these two kinds. The graph, the journal, the budgets and the
confirmation flow stay as they are.

## Intents

| Intent | Kind | Owner call |
| --- | --- | --- |
| `LIST_ALERTS` | Read | `GET /alerts/page` |
| `EXPLAIN_ALERT` | Read | `GET /alerts/{id}`, its rule, its notification attempts and the stored readings at the opening |
| `LIST_ALERT_RULES` | Read | `GET /alert-rules`, `GET /alert-rules/effective` |
| `ACKNOWLEDGE_ALERT` | Reviewed | `POST /alerts/{id}/ack` |
| `RESOLVE_ALERT` | Reviewed | `POST /alerts/{id}/resolve` |
| `UPDATE_ALERT_RULE` | Reviewed | `PUT /alert-rules/{id}` with `expectedVersion` |

`EXPLAIN_ALERT` and `UPDATE_ALERT_RULE` exist. They keep their names and get the
behaviour described here.

## Choosing the alert or the rule

The planner does not see alerts or rules. It selects the intent and leaves the
inputs empty. `workflow.context` of the skill then holds `alertChoices` or
`alertRuleChoices`: ID, name, device, state and time, read with the caller's
authorization. The skill matches the user's words and the dialogue against this
list. One match is used. Several matches become a question with the real names. An
alert selected in the console is always part of the list.

The server rejects a command whose ID is not in the list and gives the model the
reason, as it does for telemetry metrics. Lists are bounded: 20 alerts and 30
rules, newest first. The context says when more exist, and the skill can load the
list again for one device.

## Answers

The server writes the answers from owner data in the user's language. The model
adds no values. A list states the time of the check and how many records exist
beyond those shown. An empty list says that alerts come only from enabled rules
and built-in checks, so it does not prove that the equipment works.

An explanation separates facts from causes. It uses the rule as it is now. When
the rule changed after the alert opened, the answer says so. A missing rule,
reading or channel is reported as missing and does not fail the answer.

## Reviews

Acknowledgement and closing show the alert, its device and state, and what will
follow. Two effects of the owner are easy to miss, so the review states them:

- closing by hand sends no notification to the recipients;
- after closing by hand, a rule with automatic recovery opens a new alert only
  after the values return to normal and leave the limit again.

An alert that is already in the requested state blocks the review with a plain
answer. The state can also change between review and confirmation. Both owner
operations keep the first result, so the execution reports the actual state.

A new rule gets every value that the owner requires before the review. An unnamed
severity becomes a warning. The owner delays only rules that recover, so a delay
turns automatic recovery on, both in a new rule and in a change.

A rule change shows only the changed settings, each with the old and the new
value. Unchanged settings are not sent. `config` is sent whole because the owner
replaces it, and unknown keys are preserved. The metric, the unit and the
recipients are checked only when they change, so a rule with a disabled channel
can still be switched off. Every change starts a new rule version. Alerts that
are already open no longer recover automatically after that, so the review names
how many of them will have to be closed by hand.

Rules over device variables have their own editor and are not changed here.

## Repeated and uncertain execution

Acknowledgement and closing are safe to repeat. A rule change carries the
reviewed version. If the owner reports a conflict, the assistant reads the rule:
when it already holds every requested value the change has succeeded, otherwise
the step fails and a new review is needed. These three intents therefore join the
operations that can be reconciled after an uncertain response.

## Code placement

`AlertReads` is the port for owner reads, with an HTTP adapter next to the channel
read. Choices, answers and reviews are separate classes in the service package.
`LegacyAlertOperations` keeps rule creation, the rule test and the telemetry link.

## Alternatives

- **One alert tool with an operation field.** It would hide reads and writes behind
  one confirmation policy. Rejected.
- **Model tool calls in a loop.** The project excludes hidden tool loops. Rejected.
- **Alert references in the planner request.** It would add an owner read and
  tokens to every message, including those about dashboards. Rejected.
