package com.voltcanary.aiagent.service;

import static com.voltcanary.aiagent.service.PrimaryReviewPlans.replace;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Dashboard composition, undo and draft-version admission; returns a review candidate only. */
@lombok.RequiredArgsConstructor
final class PrimaryDashboardReviews {

    private final ObjectMapper mapper;
    private final ProtocolValidator validator;
    private final PlanStore reviews;
    private final AuthorizedPlanningContext authority;
    private final DashboardCompositionCompiler compositions;
    private final DashboardDraftTarget draftTarget;

    record Candidate(
        AgentPlan plan,
        AuthorizedPlanningContext.Prepared context,
        OrchestrationPorts.Refinement refinement
    ) {}

    Candidate prepare(
        AgentPlan plan,
        AgentAction action,
        AuthorizedPlanningContext.Prepared context,
        PlanStore.Stored prior,
        AgentTool tool,
        String intentId,
        JsonNode payload,
        UUID requestId,
        String authorization,
        Object pinnedDraftTarget,
        DashboardGoalScope goals
    ) {
        DashboardSkillContract.validate(
            mapper,
            validator,
            intentId,
            payload,
            context.context(),
            goals
        );
        var verification = new DashboardRefinement(mapper, prior, goals, requestId);
        OrchestrationPorts.Refinement refinement;
        var domainPayload = DashboardSkillContract.domainPayload(mapper, intentId, payload);
        var envelope = DashboardOperationProtocol.parse(domainPayload, mapper);
        var compiled = DashboardOperationCompiler.compile(envelope, context, requestId.toString());
        if (compiled.restoreSteps() != null) {
            if (prior == null) throw IntentPlans.reject("UNDO_REVIEW_UNAVAILABLE");
            Map<String, Object> restore =
                compiled.restoreSteps() == 0
                    ? Map.of("keepReview", true)
                    : Map.of("restoreSteps", compiled.restoreSteps());
            plan = replace(
                plan,
                new AgentAction(
                    action.id(),
                    tool,
                    action.title(),
                    action.description(),
                    true,
                    restore
                )
            );
            var history = new DashboardReviewHistory(reviews, authority);
            CreationTaskPlanning.PreparedTask restored;
            if (tool == AgentTool.UPDATE_DASHBOARD_DRAFT) {
                if (
                    !(pinnedDraftTarget instanceof Map<?, ?> target) ||
                    !(target.get("dashboardId") instanceof String dashboardId)
                ) {
                    throw IntentPlans.reject("DASHBOARD_DRAFT_INVALID");
                }
                restored = history.restoreDraft(
                    plan,
                    prior,
                    authorization,
                    draftTarget,
                    dashboardId
                );
            } else {
                restored = history.restore(plan, prior, authorization, "v2ParentReviewId");
            }
            plan = restored.plan();
            context = restored.context();
            refinement =
                context.context().get(DashboardReviewHistory.RESTORED_FROM) instanceof
                    String saved &&
                compiled.restoreSteps() != 0
                    ? verification.restored(
                          plan,
                          reviews.find(UUID.fromString(saved), context.scope())
                      )
                    : verification.kept();
        } else {
            var proposed = new AgentAction(
                action.id(),
                tool,
                action.title(),
                action.description(),
                true,
                compiled.intent()
            );
            plan = compositions.compile(plan, context, proposed, authorization);
            if (plan.actions().size() != 1) throw new DashboardPreparationRejected(
                plan.explanation()
            );
            PrimaryDashboardVerification.verify(mapper, prior, plan, compiled, envelope, context);
            refinement = verification.verify(
                plan,
                envelope,
                compiled,
                context,
                DashboardOperationGoals.read(payload, goals)
            );
            var metadata = new LinkedHashMap<>(plan.actions().getFirst().parameters());
            metadata.put("planningProtocol", DashboardOperationProtocol.VERSION);
            metadata.put("operationChanges", compiled.allowedChanges());
            metadata.put("expectedOutcomes", compiled.expectedOutcomes());
            metadata.put("responsiveReflow", compiled.responsiveReflow());
            plan = replace(
                plan,
                new AgentAction(
                    action.id(),
                    tool,
                    action.title(),
                    action.description(),
                    true,
                    Map.copyOf(metadata)
                )
            );
        }
        if (tool == AgentTool.UPDATE_DASHBOARD_DRAFT) {
            var target = draftTarget.load(prior, authorization);
            if (!target.equals(pinnedDraftTarget)) throw IntentPlans.conflict(
                "DASHBOARD_DRAFT_VERSION_CHANGED"
            );
            var prepared = plan.actions().getFirst();
            var values = new LinkedHashMap<>(prepared.parameters());
            values.putAll(target);
            plan = replace(
                plan,
                new AgentAction(
                    prepared.id(),
                    AgentTool.UPDATE_DASHBOARD_DRAFT,
                    AssistantMessages.UPDATE_DASHBOARD_DRAFT.text(),
                    AssistantMessages.THIS_DASHBOARD_WILL_BE_UPDATED_AFTER_ITS_VERSION_IS.text(),
                    true,
                    Map.copyOf(values)
                )
            );
        }
        return new Candidate(plan, context, refinement);
    }
}
