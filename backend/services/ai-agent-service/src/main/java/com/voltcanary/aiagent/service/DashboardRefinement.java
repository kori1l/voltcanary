package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.TextNode;
import com.voltcanary.aiagent.domain.outcome.DashboardChangeMask;
import com.voltcanary.aiagent.domain.outcome.DashboardField;
import com.voltcanary.aiagent.domain.outcome.DashboardOutcomeVerifier;
import com.voltcanary.aiagent.domain.outcome.ExpectedOutcome;
import com.voltcanary.aiagent.domain.outcome.GoalOutcome;
import com.voltcanary.aiagent.domain.outcome.PreparedDefinition;
import com.voltcanary.aiagent.domain.outcome.VerificationFailure;
import com.voltcanary.aiagent.domain.outcome.VerificationFault;
import com.voltcanary.aiagent.domain.outcome.VerificationInput;
import com.voltcanary.aiagent.domain.outcome.VerificationReport;
import com.voltcanary.aiagent.domain.outcome.VerificationStatus;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.RefinementOutcomeType;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import com.voltcanary.aiagent.orchestration.plan.StepPreparationFailure;
import com.voltcanary.aiagent.port.PlanStore;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Admits one prepared dashboard candidate, or rejects it before a review is saved. */
record DashboardRefinement(
    ObjectMapper mapper,
    PlanStore.Stored base,
    DashboardGoalScope goals,
    UUID requestId
) {
    private static final String DEFINITION = "definition";
    private static final String DIGEST = "prepareDigest";
    private static final String OUTCOME_CATEGORY = "OUTCOME";
    private static final String PATH_SEPARATOR = "/";
    private static final String GOALS_PATH = "goals";
    private static final String WIDGETS_PATH = "widgets";
    private static final String LAYOUTS_PATH = "layouts";
    /** The writer can correct these; an owner change outside the request needs no second answer. */
    private static final Set<VerificationFault> CORRECTABLE = Set.of(
        VerificationFault.OUTCOME_MISSING,
        VerificationFault.NO_EFFECT
    );
    private static final DashboardChangeMask NO_CHANGES = new DashboardChangeMask(
        Set.of(),
        Map.of()
    );

    private static final DashboardChangeMask NAME_CHANGE = new DashboardChangeMask(
        Set.of(DashboardField.NAME),
        Map.of()
    );

    OrchestrationPorts.Refinement verify(
        AgentPlan plan,
        DashboardOperationProtocol.Envelope envelope,
        DashboardOperationCompiler.Result compiled,
        AuthorizedPlanningContext.Prepared context,
        Map<String, Set<String>> goalsByOperation
    ) {
        var candidate = definition(plan);
        var previous = base == null ? null : definition(base.plan());
        var mask = DashboardOutcomeInputs.mask(compiled);
        var report = DashboardOutcomeVerifier.verify(
            new VerificationInput(
                previous,
                candidate,
                mask,
                goals.evidence(),
                DashboardOutcomeInputs.outcomes(
                    envelope,
                    compiled,
                    context,
                    new DashboardOutcomeInputs.Evidence(
                        goalsByOperation,
                        DashboardCompositionCompiler.externalSources(
                            plan.actions().getFirst().parameters()
                        )
                    ),
                    mapper
                ),
                List.of(),
                goals.userMessageIds()
            )
        );
        if (report.status() == VerificationStatus.REJECTED) {
            throw rejected(report);
        }
        // The preview shows a whole new dashboard, so only an edit needs a list of changes.
        if (previous == null) {
            return new OrchestrationPorts.Refinement(
                outcome(RefinementOutcomeType.APPLIED, List.of(), goals.allSettled(), Set.of()),
                null
            );
        }
        return edited(report, previous, candidate, mask);
    }

    /**
     * The base is the owner's draft, because no review of ours describes such a dashboard. Both sides
     * carry its version: the owner issues no digest for a definition that it did not compose.
     */
    OrchestrationPorts.Refinement renamed(
        DashboardDraftTarget.Draft draft,
        JsonNode definition,
        String name,
        Set<String> served
    ) {
        var previous = new PreparedDefinition(draft.definition(), draft.etag());
        var candidate = new PreparedDefinition(definition, draft.etag());
        var report = DashboardOutcomeVerifier.verifyRootEdit(
            new VerificationInput(
                previous,
                candidate,
                NAME_CHANGE,
                goals.evidence(),
                List.of(
                    new GoalOutcome(
                        served,
                        new ExpectedOutcome.DashboardValue(
                            DashboardField.NAME,
                            TextNode.valueOf(name)
                        )
                    )
                ),
                List.of(),
                goals.userMessageIds()
            )
        );
        if (report.status() == VerificationStatus.REJECTED) {
            throw rejected(report);
        }
        return edited(report, previous, candidate, NAME_CHANGE);
    }

    private OrchestrationPorts.Refinement edited(
        VerificationReport report,
        PreparedDefinition previous,
        PreparedDefinition candidate,
        DashboardChangeMask mask
    ) {
        if (report.status() == VerificationStatus.ALREADY_SATISFIED) {
            return new OrchestrationPorts.Refinement(
                outcome(
                    RefinementOutcomeType.ALREADY_SATISFIED,
                    List.of(),
                    goals.allSettled(),
                    Set.of()
                ),
                AssistantMessages.REFINEMENT_ALREADY_SATISFIED.text()
            );
        }
        return described(
            RefinementOutcomeType.APPLIED,
            AssistantMessages.REFINEMENT_APPLIED,
            DashboardChangeSummary.changes(previous, candidate, report.differences(), mask)
        );
    }

    /** Keeping a version proves nothing about other requests, so their goals stay open. */
    OrchestrationPorts.Refinement kept() {
        return new OrchestrationPorts.Refinement(
            outcome(RefinementOutcomeType.KEPT, List.of(), goals.settledIds(), goals.openIds()),
            AssistantMessages.REFINEMENT_KEPT.text()
        );
    }

    /** The user chose the whole saved version, so it must be that exact definition and digest. */
    OrchestrationPorts.Refinement restored(AgentPlan plan, PlanStore.Stored saved) {
        var candidate = definition(plan);
        var expected = definition(saved.plan());
        if (
            !candidate.digest().equals(expected.digest()) ||
            !candidate.definition().equals(expected.definition())
        ) {
            throw IntentPlans.conflict("RESTORED_REVIEW_CHANGED");
        }
        var previous = definition(base.plan());
        return described(
            RefinementOutcomeType.RESTORED,
            AssistantMessages.REFINEMENT_RESTORED,
            DashboardChangeSummary.changes(
                previous,
                candidate,
                DashboardOutcomeVerifier.differences(previous, candidate),
                NO_CHANGES
            )
        );
    }

    private OrchestrationPorts.Refinement described(
        RefinementOutcomeType type,
        AssistantMessages heading,
        List<AssistantProtocol.RefinementChange> changes
    ) {
        return new OrchestrationPorts.Refinement(
            outcome(type, changes, goals.allSettled(), Set.of()),
            DashboardChangeSummary.text(heading, changes)
        );
    }

    private StepPreparationFailure rejected(VerificationReport report) {
        var decisive = report
            .failures()
            .stream()
            .filter(failure -> !CORRECTABLE.contains(failure.fault()))
            .findFirst();
        String code = decisive.orElse(report.failures().getFirst()).check().name();
        return new StepPreparationFailure(
            new AssistantProtocol.Diagnostic(
                OUTCOME_CATEGORY,
                code,
                AssistantMessages.THE_PREPARED_VERSION_VIOLATES_A_CHECKED_CONDITION.text() + code,
                report
                    .failures()
                    .stream()
                    .map(DashboardRefinement::location)
                    .filter(path -> !path.isEmpty())
                    .distinct()
                    .toList(),
                decisive.isEmpty()
            ),
            new AssistantProtocol.RefinementOutcome(
                RefinementOutcomeType.REJECTED,
                requestId.toString(),
                baseReviewId(),
                List.of(),
                sorted(goals.settledIds()),
                sorted(goals.openIds()),
                report
                    .failures()
                    .stream()
                    .map(failure -> failure.check().name())
                    .distinct()
                    .toList()
            )
        );
    }

    private static String location(VerificationFailure failure) {
        var path = new ArrayList<String>();
        if (failure.breakpoint() != null) {
            path.add(LAYOUTS_PATH);
            path.add(failure.breakpoint().wireValue());
        }
        if (failure.widgetId() != null) {
            if (failure.breakpoint() == null) {
                path.add(WIDGETS_PATH);
            }
            path.add(failure.widgetId());
        }
        path.addAll(failure.path());
        if (path.isEmpty() && !failure.goalIds().isEmpty()) {
            path.add(GOALS_PATH);
            path.addAll(sorted(failure.goalIds()));
        }
        return String.join(PATH_SEPARATOR, path);
    }

    private AssistantProtocol.RefinementOutcome outcome(
        RefinementOutcomeType type,
        List<AssistantProtocol.RefinementChange> changes,
        Set<String> settled,
        Set<String> open
    ) {
        return new AssistantProtocol.RefinementOutcome(
            type,
            requestId.toString(),
            baseReviewId(),
            changes,
            sorted(settled),
            sorted(open),
            List.of()
        );
    }

    private String baseReviewId() {
        return base == null ? null : base.plan().id().toString();
    }

    private PreparedDefinition definition(AgentPlan plan) {
        var parameters = plan.actions().getFirst().parameters();
        if (
            parameters.get(DEFINITION) == null || !(parameters.get(DIGEST) instanceof String digest)
        ) {
            throw IntentPlans.reject("DASHBOARD_DEFINITION_MISSING");
        }
        return new PreparedDefinition(mapper.valueToTree(parameters.get(DEFINITION)), digest);
    }

    private static List<String> sorted(Collection<String> ids) {
        return ids.stream().sorted().toList();
    }
}
