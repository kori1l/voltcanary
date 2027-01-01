# Outcome verifier contract for the planner

Status: the primary runtime calls the verifier before `PlanStore.save`. The existing
`PrimaryDashboardVerification` stays active and runs first. The older conversation path does not
call the verifier, see the limits below.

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
- `outcomes(envelope, compiled, context, evidence, mapper)` derives facts from operations and
  server-resolved choices. `Evidence(goalsByOperation, sources)` carries the goals each operation
  serves and the owner's mapping from catalogue UUID to external source ID. Restore and Keep have no
  compiled edit, so `DashboardRefinement` handles them.

| Status | Meaning | Caller action |
| --- | --- | --- |
| APPLIED | Every check passed and the definition changed | May save a new READY review |
| ALREADY_SATISFIED | Every fact holds and the definition equals the base | Keep the base review, create nothing |
| REJECTED | At least one check failed | Keep the previous review and pending goals |

A compound candidate has one status. `failureCount` and `differenceCount` are exact. The lists are
capped at 32 failures and 512 differences.

## What the planner must supply

1. Goals, dispositions, deferrals and user message IDs come from durable server state. Never take them
   from operation output. Pass the goals of the current dashboard step. Coverage of goals in other
   steps stays with `IntentPlanGraph`.
2. Every pending goal needs at least one outcome. Only a user message can supersede or defer it.
3. Use resolved widget and device IDs. `@operation` and `dataRef` tokens are not accepted as facts.
4. A mask only permits a change. Each created, removed or edited widget also needs an outcome naming
   that widget. `WidgetOrder` does not count, because a full order lists every widget.
5. With one open goal every operation serves it. With several, each operation must carry `goalIds`
   from `context.goals`. The step schema lists the allowed IDs. The server rejects unknown IDs and
   removes the field before the operation compiler. The generated global period copies the goals of
   `rename_dashboard`. A goal without an operation fails GOAL_COVERED.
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

## Runtime connection

`PrimaryDashboardReviews.prepare` runs `DashboardRefinement` on every candidate:

| Result | Saved review | Goals |
| --- | --- | --- |
| APPLIED | New READY review | Named goals are settled and wait for execution |
| ALREADY_SATISFIED | Same review | Named goals are settled |
| KEPT | Same review | All open goals stay PENDING, also after confirmation |
| RESTORED | New review with the exact saved definition and digest | All live goals are settled |
| REJECTED | None | All open goals stay PENDING |

REJECTED becomes `StepPreparationFailure` with the check name as its code. Only OUTCOME_MISSING and
NO_EFFECT may use the existing single repair. `StepState.refinementOutcome` stores the result, and
`DashboardChangeSummary` writes the visible summary from verified differences. An expired base is
saved again with the same definition. A restored definition that differs from the saved one fails with
`RESTORED_REVIEW_CHANGED`.

A dashboard named by its ID was not composed here, so only its name may change. `verifyRootEdit`
compares the result with the owner's current draft: the requested name holds, every open goal is served
and all widgets and layouts stay equal. The owner's existing layout is not judged. If the name already
holds and no earlier review exists, the unchanged definition is saved as a review.

## Limits and open checks

- Code proves recorded facts, not the interpretation of a user's sentence. A goal misread by both the
  planner and the operations still passes. Task 1.6 owns that assessment.
- The expected source is checked for recorded vehicle fields through the owner's
  `devices[].sources` mapping. Registered metrics have no source identity to check.
- The digest is carried, not recomputed. Its algorithm belongs to dashboard-service.
- Columns are 12, 6 and 1, as composition prepares them. Custom screen grids and the legacy
  eight-column tablet layout need explicit columns before they can use this verifier.
- An owner release that changes prepared defaults makes edits of older reviews fail as unexpected
  changes. Prepare the base again before comparing in that case.
- `common-test/contracts/dashboard-composition.json` records owner answers. `CompositionContractTest`
  proves that the real dashboard-service preparation returns them. `OwnerCompositionContractTest`
  proves that operations produce those requests, that the verifier accepts the answers and that the
  local stand-in composes the same definitions. Change the record in both services together. No test
  has called a running dashboard-service over HTTP.
- The older path (`DashboardCreationCompiler`) compiles operations only with
  `AI_DASHBOARD_OPERATIONS_ENABLED=true`, which is off by default. It does not call the verifier.
