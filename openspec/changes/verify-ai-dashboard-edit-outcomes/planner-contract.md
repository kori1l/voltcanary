# Outcome verifier contract for the planner

Status: tasks 1.1 and 1.2 are implemented as separate components with local tests. Nothing calls them
at runtime yet. Wiring them before `PlanStore.save` is task 1.3. The existing
`PrimaryDashboardVerification` stays active and unchanged.

## API

Package `com.voltcanary.aiagent.domain.outcome` in ai-agent-service. It is pure Java and JSON.

```java
VerificationReport report = DashboardOutcomeVerifier.verify(new VerificationInput(
    base,            // PreparedDefinition(definition, digest), null only for an initial creation
    candidate,       // PreparedDefinition(definition, digest) returned by the owner
    mask,            // DashboardChangeMask, the upper bound on differences
    goals,           // AssistantProtocol.Goal list from durable plan state
    outcomes,        // GoalOutcome(goalIds, ExpectedOutcome) facts that must hold
    deferrals,       // GoalDeferral(goalId, approvedByMessageId)
    userMessageIds   // IDs of real user messages in this dialogue
));
```

`DashboardOutcomeInputs` in the `service` package converts existing compiler output:

- `mask(compiled)` turns string tokens into typed fields and fails on an unknown token.
- `outcomes(envelope, compiled, context, goalIds, mapper)` derives facts from operations and
  server-resolved choices. It rejects Restore and Keep, which have no compiled edit.

| Status | Meaning | Caller action |
| --- | --- | --- |
| APPLIED | Every check passed and the definition changed | May save a new READY review |
| ALREADY_SATISFIED | Every fact holds and the definition equals the base | Keep the base review, create nothing |
| REJECTED | At least one check failed | Keep the previous review and pending goals |

A compound candidate has one status. `failureCount` and `differenceCount` are exact. The lists are
capped at 32 failures and 128 differences.

## What the planner must supply

1. Goals, dispositions, deferrals and user message IDs come from durable server state. Never take them
   from operation output. Pass the goals of the current dashboard step. Coverage of goals in other
   steps stays with `IntentPlanGraph`.
2. Every pending goal needs at least one outcome. Only a user message can supersede or defer it.
3. Use resolved widget and device IDs. `@operation` and `dataRef` tokens are not accepted as facts.
4. A mask only permits a change. Each created, removed or edited widget also needs an outcome naming
   that widget. `WidgetOrder` does not count, because a full order lists every widget.
5. Operations do not name goals today, so the projection assigns every fact to every goal of the step.
   One satisfied goal can therefore hide another omitted goal of the same step. Adding goal IDs to
   operations closes this gap without a verifier change.
6. Save only the candidate whose digest equals `report.candidateDigest()`.

## Field masks

| Mask field | Definition paths it may change |
| --- | --- |
| title | title |
| period | query.time.preset |
| visualization | presentation.visualization |
| deviceRefs | binding.deviceIds, query.series, query.sourceId, query.vehicleSources |
| sourceRef | query.sourceId, query.vehicleSources |
| vehicleField | presentation.vehicleField |
| metric | query.metric, query.series |
| unit, reducer | query.unit, query.reducer |
| text | payload.text |
| settings.KEY | presentation.KEY |
| width, height, order | layouts only |
| dashboard name | name |
| dashboard period | defaultContext.time.preset, plus query.time.preset of widgets that followed it |
| dashboard deviceRefs | defaultContext.scope.deviceIds, only growing by devices a widget shows |

Creation, removal, width, height and order permit reflow. Without them layouts must stay equal.
Object key order and number representation are ignored. Array order and absent versus null are not.

## Checks

| Fault | Check IDs |
| --- | --- |
| OUTCOME_MISSING | GOAL_GROUNDED, GOAL_COVERED, OUTCOME_GOAL_LIVE, WIDGET_PRESENT, WIDGET_ROLE, WIDGET_REMOVED, WIDGET_VALUE, WIDGET_SETTING, WIDGET_SIZE, WIDGET_ORDER, DASHBOARD_VALUE |
| NO_EFFECT | EFFECT_PRESENT |
| UNEXPECTED_CHANGE | WIDGET_IDENTITY, WIDGET_BINDING_CONSISTENT, REMOVAL_REQUESTED, CREATION_REQUESTED, CHANGE_REQUESTED, EXISTING_WIDGET_REUSED, WIDGET_FIELD_PRESERVED, DASHBOARD_FIELD_PRESERVED, WIDGET_SEQUENCE_PRESERVED |
| LAYOUT_CONFLICT | LAYOUT_STRUCTURE, LAYOUT_BOUNDS, LAYOUT_OVERLAP, LAYOUT_GAP, LAYOUT_PRESERVED, LAYOUT_SIZE_PRESERVED, LAYOUT_ORDER_PRESERVED, LAYOUT_POSITION_PRESERVED |

A failure carries the check, widget ID, breakpoint, path and goal IDs. It carries no definition values,
so it is safe for traces and repair. `DashboardDifference` does carry reviewed values for summaries.

## Connection point for the integrator

In `PrimaryDashboardReviews.prepare`, next to the existing `PrimaryDashboardVerification.verify` call:

1. Base is `prior` action parameters `definition` and `prepareDigest`, or null without a prior review.
2. Candidate is the compiled action parameters `definition` and `prepareDigest`.
3. Pass goals and user message IDs into `prepare`. It does not receive them today.
4. Map REJECTED to `StepPreparationFailure` with the check ID as the diagnostic code. The recovery
   change owns any retry.
5. Route ALREADY_SATISFIED to the existing review. The response sidecar is task 1.4.

`DashboardCreationCompiler` compiles operations on the older path and needs the same decision there.
No change to `DashboardOperationCompiler` is required.

## Limits and open checks

- Code proves recorded facts, not the interpretation of a user's sentence. A goal misread by both the
  planner and the operations still passes. Task 1.6 owns that assessment.
- The expected source is not verified. The definition stores the owner's external source ID, while the
  assistant knows only the catalogue UUID. A permitted data change to a wrong source passes when
  device and field match. The owner's prepare response needs to return that mapping.
- The digest is carried, not recomputed. Its algorithm belongs to dashboard-service.
- Columns are 12, 6 and 1, as composition prepares them. Custom screen grids and the legacy
  eight-column tablet layout need explicit columns before they can use this verifier.
- An owner release that changes prepared defaults makes edits of older reviews fail as unexpected
  changes. Prepare the base again before comparing in that case.
- Restore needs a comparison with the exact saved definition. That is task 3.2.
- Tests use a local stand-in for owner preparation. A run against dashboard-service is still required.
