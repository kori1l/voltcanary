# Operate alerts with the assistant

## Why

The assistant can create an alert rule, but it cannot work with the alert that
the rule opens. It cannot say what needs attention now, mark an alert as taken
into work, or close it. An explanation needs an alert ID and answers in English
only. A rule change sends the proposed fields without showing the old values and
without checking that the rule is still the one the user reviewed.

The alert service already owns all of these operations. Only the assistant
skills are missing.

## What Changes

- Questions about current alerts, existing rules and the reason for one alert are
  answered at once from owner data. They change nothing and ask for no approval.
- An explanation names the device, the condition, the stored value at the opening,
  the lifecycle and the outcome of every notification.
- Acknowledging an alert, closing it and changing a rule are prepared as reviews
  and run only after confirmation.
- The review of a rule change lists old and new values. The owner rejects the
  change if the rule was edited after the review.
- The assistant picks an alert or a rule from a list read for this user. It never
  asks the user for an ID.

Deleting rules, changing notification channels and acting on many alerts with one
approval are not included. A rule can be switched off instead of deleted.

## Impact

- `ai-agent-service`: four new intents (`LIST_ALERTS`, `LIST_ALERT_RULES`,
  `ACKNOWLEDGE_ALERT`, `RESOLVE_ALERT`), a new read port, two review builders and
  the planner routing text.
- `alert-service`: an optional `expectedVersion` in `PUT /alert-rules/{id}`.
- `common-events`: alert status, rule scope and notification enums move here, as
  the other alert enums did.
- Console: step labels. The common review and answer views are reused.
- No new framework, table, event or model call.
