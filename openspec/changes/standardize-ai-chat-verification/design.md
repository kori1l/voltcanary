# Design

The corpus owns exact prompts, case IDs, explicit UI selection, stage checks and
expected observations. Changes to prompts, thresholds or predicates create a
new version. A release comparison uses matching corpus and fixture digests with
explicit model/runtime differences and an unchanged denominator.
Corpus v6 keeps the ASK-01 turns and fixtures from v5. Its checks cover a
missing type, a reviewed model-proposed name and exact replacement of that name
with the user's choice before confirmation.
Acceptance turns use natural user language, including short typed requests and
dictated continuations. Keep internal operation names and implicit preservation
and scope checks in the expected observations.

The testing agent consumes evidence collected at the gateway, authorized planner
context, model boundary, canonical validation, review, owner execution and
owner readback. Expected observations come from the corpus. A syntactically
valid response and a good-looking review cannot prove a persisted result. The
structural grader is optional, and the product does not interpret requests for
the purpose of evaluation.

On a real model, both first response and final outcome are retained. Missing
evidence blocks the affected check. A prior-step failure leaves dependent
steps visible. Historic diagnostics and deterministic product tests are
not acceptance outcomes for the new corpus.

Placement is under scripts and docs. Use ordinary product entrypoints,
durable request and attempt IDs, the existing owner APIs and account lease.
Do not duplicate the production conversation store or the budget ledger.
Record owner inventory before the test starts. Use contrasting absence and
presence fixtures for creation and duplicate detection.
