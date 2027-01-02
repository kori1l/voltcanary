> **Harness** · [Current queue and completion rules](../README.md#execution)
> Before the first AI change freeze the versioned prompts, expected owner outcomes and cleanup IDs. Use 1.3–1.4 for authenticated replay and packaged evidence. Keep 1.5 separate. Never delete historical records as a side effect of a run.

# Implementation and verification

- [x] 1.1 Publish versioned criteria and baseline dialogues with exact fixtures and stable IDs.
- [x] 1.2 Publish an executable campaign preflight and report grader with fixture, configuration and evidence checks.
- [ ] 1.3 Validate the agent-driven campaign on the authenticated product, including owner readback, captured request/response correlation and cleanup.
- [ ] 1.4 Qualify the agreed baseline on the packaged Docker product without changing baseline prompts mid-campaign.
- [ ] 1.5 Retire superseded acceptance entrypoints and delete the approved historical test outputs and database records using a reviewed inventory.
- [x] 1.6 Freeze explicit conversational, standalone, sequential and single-message planner criteria, and report exact model exchange differences for repairs.
- [x] 1.7 Extend the corpus and grader with conversational partial credit, stage-level causes and severity, and independent versus parallel execution checks.
- [x] 1.8 Document exact rendered turns, owner inventory preconditions and independent agent verdicts, including the duplicate-device baseline.
- [x] 1.9 Reconcile model attempts across trace and ledger, keep HTTP error capture, and render per-call evidence and targeted regression scope.
- [x] 1.10 Publish the revised ASK-01 criteria in corpus v6 and verify default and historical focused preflight plus name-proposal grading.
- [x] 1.11 Publish corpus v7 with alert rule, interval explanation, stale reading and refusal dialogues, keep the 17 earlier cases unchanged and grade delivery and disclosure separately.

Evidence for 1.11, 2027-01-01: corpus v7 has 33 cases and 61 turns. The grader tests compare the earlier
cases with v6 and grade scripted observations for a saved rule, a missing delivery, foreign readings and a
failure forecast. No model was called and no platform state was read, so no new case has a result yet.
The first live run of these cases belongs to 1.3 and 1.4.
