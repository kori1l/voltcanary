> **V** · [Current queue and completion rules](../README.md#execution)
> Start at 1.1 with independently expected widget IDs and field masks. Compare saved owner data before and after the requested edit. Reject silent no-ops and changed siblings before recovery runs.

## 1. Outcome verification

Planning amendment,2026-10-26: this remains the postcondition implementation owner.
Tasks1.* and3.1–3.2 provide A5's final offline integration seam after the core
no-repair/no-model-judge first-pass checkpoint. Tasks2.* and3.3–3.4 may
consume shared A6 qualification/browser evidence. Follow the new program; do not
require full live acceptance/archive before A5 or launch a duplicate paid campaign.
- [x] 1.1 Define typed verification inputs/report, grounded pending-goal coverage and compiler-owned field/reflow masks; document natural-language interpretation limits.
- [x] 1.2 Implement code checks for required roles/properties, exact targeted removal/reuse, root preservation, untargeted equality and breakpoint order/geometry.
- [x] 1.3 Integrate atomic verification before READY/save; keep last accepted review and pending goals on rejection.
- [x] 1.4 Implement verified ALREADY_SATISFIED versus rejected no-op and additive outcome sidecars without rewriting immutable reviews.
- [x] 1.5 Generate change summaries from verified differences and route typed diagnostics to the recovery seam without adding a retry loop.
- [ ] 1.6 Assess intent/target correctness beyond writer masks, with bounded source/diff evidence, uncertain handling and A2-accounted model assessment only in the final verification profile; calibrate false acceptance/rejection against independent labels without promoting repaired outcomes into first-pass successes.

Evidence for 1.1 and 1.2, 2026-12-31, branch work/ai-verification: pure components in
`domain/outcome` plus the `DashboardOutcomeInputs` projection, described in the
[planner contract](planner-contract.md). 41 focused tests use hand-written widget IDs, field masks and
corrupted candidates. The full ai-agent-service module and its common dependencies pass locally.
Owner preparation is a test stand-in. Nothing calls the verifier at runtime, and the expected source
ID is not verified. No Docker stack restart or paid model was used.

Evidence for 1.3 to 1.5, 2026-12-31, branch work/ai-verification-wiring from integration commit
3033c476: the primary runtime verifies each candidate before `PlanStore.save`, operations name their
goals, and dashboard-service returns the source identity mapping. `DashboardRefinementScenarioTest`
drives the real runtime with a scripted model through applied, satisfied, executed, rejected, omitted,
no-op, kept and restored edits. Rejection saves no review and keeps goals pending. `CompositionContractTest`
and `OwnerCompositionContractTest` hold both services to the same recorded owner answers. Limits:
the older conversation path has no verifier and must stay behind its disabled flag, and no test
called a running dashboard-service. See the [planner contract](planner-contract.md).

1.6 stays open. The assessment now receives verified differences, and
`scripts/ai_dashboard_eval/calibration.py` measures false acceptance and rejection against independent
labels without scoring repaired attempts. No labels were collected and no model was called, so no rate exists.

## 2. Preview and frontend acceptance
- [x] 2.1 Wire truthful outcomes/pending states to the existing conversation/history/confirmation path; retain shared rendering and real evidence reads.
- [x] 2.2 Add frontend regressions for compact cards, title visibility, map details, axes/markers and deliberate scrolling versus clipping.
- [x] 2.3 Run desktop/mobile browser checks on numeric/boolean/text/empty/stale fixtures and record screenshots plus element-bound measurements.
- [x] 2.4 Compare accepted definition/digest with confirmed private-draft creation and verify no client or execution-time layout substitution.

Evidence for 2.1 to 2.4, 2026-12-31: `AssistantRefinementOutcome` shows the server result and marks
results of earlier requests. `DashboardPreviewAcceptance.test.tsx` and the offline page
`frontend/dashboard-preview-review.html` render the same numeric, boolean, text, empty and stale fixtures.
Measured in a browser at 1280 px and 390 px with desktop and phone profiles: values and states stay inside
their cards and the page has no horizontal overflow. Long text ends with an ellipsis and keeps its full text in the
tooltip. The 50-row history scrolls (2492 px of content in 207 px). At 390 px with the desktop profile a
113 px card cut the value "Закрыты" by 32 px, so narrow cards now put the state under the value (0 px cut).
Screenshots are in the ignored `artifacts/ai-refinement-preview-20261231/`. Map tiles were unavailable offline,
and real HSL data was not used. For 2.4 the scenario test confirms that creation posts the exact reviewed definition,
and `DashboardExecutorBoundaryTest` covers a changed digest. Both use an owner stand-in.

## 3. Quality and contracts
- [x] 3.1 Exercise corrupted candidates: valid schema with wrong target, omitted mandatory goal, no-op, changed binding, hidden extra removal and unintended repacking.
- [x] 3.2 Exercise legitimate already-satisfied requests, allowed top-row reflow, explicit source/period change and exact history restoration.
- [ ] 3.3 Run real-model outcome cases against independent corpus references; report interpretation misses separately from structural verifier failures.
- [ ] 3.4 Align API/verification docs and run affected Java/frontend checks, build, structure and strict OpenSpec validation before rollout approval.

Evidence for 3.1 and 3.2, 2026-12-31: `DashboardOutcomeVerifierTest` covers wrong target, omitted goal,
no-op, changed binding, extra removal, repacking, permitted top-row reflow and an explicit period change.
`OwnerCompositionContractTest` covers an explicit source change against recorded owner answers and rejects a
definition that keeps the old source. `DashboardRefinementScenarioTest` covers satisfied requests and exact restoration.
3.3 needs a separately approved paid model run.

Stage4 handoff: revision2 replace-selected-vehicle does not explicitly assert the
new device for every widget and over-restricts necessary query.series device-ID
changes. Extend independent binding/preservation predicates during the verifier
work; preserve historical snapshots and never retrospectively rescore them.
Evidence: artifacts/dashboard-operation-fixes-binding-audit.json and corrective report.

A5 integration evidence,2026-10-28: opt-in VERIFIED now performs source-grounded compiled-definition assessment before review save through A2/VERIFY/OUTCOME_ASSESSMENT, with literal source/digest/widget checks, no assessment format retry and unchanged diagnostic/default profiles. Offline reject/uncertain/forged-source/invalid-JSON/no-save/shared-budget fixtures pass. Campaign04 observed one accepted valid candidate and one invalid source-evidence rejection. The first-pass corpus still has real omission/preservation failures; the new mixed-case period oracle defect was preserved and corrected only in a separately versioned future corpus. No statistically independent model/calibrated false acceptance rates are established. Technical titles, no-op/sidecars, broader preservation/UI and final qualification tasks remain unchecked. Read-only shared preview was inspected on desktop and390px mobile, with screenshots in artifacts/a5-design-verification-20261028-04/. No full browser acceptance, defaults enable or archive is implied.

## 99. Configurable-platform contract alignment

- [ ] 99.1 Apply the added generic-resource requirement to pending implementation/integration; verify exact VCL/schema/source/receipt contracts and preserve original checked-task evidence and quality gates.
