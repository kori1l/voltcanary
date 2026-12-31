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
import com.voltcanary.aiagent.port.PlanStore;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Dashboard composition, undo and draft-version admission; returns a review candidate only. */
@lombok.RequiredArgsConstructor
public final class PrimaryDashboardReviews {

    private final ObjectMapper mapper;
    private final ProtocolValidator validator;
    private final PlanStore reviews;
    private final AuthorizedPlanningContext authority;
    private final DashboardCompositionCompiler compositions;
    private final DashboardDraftTarget draftTarget;

    record Candidate(AgentPlan plan, AuthorizedPlanningContext.Prepared context) {}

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
        Object pinnedDraftTarget
    ) {
        DashboardSkillContract.validate(mapper, validator, intentId, payload, context.context());
        var domainPayload = DashboardSkillContract.domainPayload(mapper, intentId, payload);
        var envelope = DashboardOperationProtocol.parse(domainPayload, mapper);
        var compiled = DashboardOperationCompiler.compile(envelope, context, requestId.toString());
        if (compiled.restoreSteps() != null) {
            var restored = restore(
                plan,
                action,
                prior,
                tool,
                compiled.restoreSteps(),
                authorization,
                pinnedDraftTarget
            );
            plan = restored.plan();
            context = restored.context();
        } else {
            plan = edited(plan, action, context, prior, tool, envelope, compiled, authorization);
        }
        if (tool == AgentTool.UPDATE_DASHBOARD_DRAFT) {
            plan = forCurrentDraft(plan, prior, authorization, pinnedDraftTarget);
        }
        return new Candidate(plan, context);
    }

    /** Undo: the content of an earlier review becomes the next review. */
    private CreationTaskPlanning.PreparedTask restore(
        AgentPlan plan,
        AgentAction action,
        PlanStore.Stored prior,
        AgentTool tool,
        int steps,
        String authorization,
        Object pinnedDraftTarget
    ) {
        if (prior == null) {
            throw IntentPlans.reject("UNDO_REVIEW_UNAVAILABLE");
        }
        Map<String, Object> restore =
            steps == 0 ? Map.of("keepReview", true) : Map.of("restoreSteps", steps);
        plan = replace(
            plan,
            new AgentAction(action.id(), tool, action.title(), action.description(), true, restore)
        );
        var history = new DashboardReviewHistory(reviews, authority);
        if (tool == AgentTool.UPDATE_DASHBOARD_DRAFT) {
            if (
                !(pinnedDraftTarget instanceof Map<?, ?> target) ||
                !(target.get("dashboardId") instanceof String dashboardId)
            ) {
                throw IntentPlans.reject("DASHBOARD_DRAFT_INVALID");
            }
            return history.restoreDraft(plan, prior, authorization, draftTarget, dashboardId);
        }
        return history.restore(plan, prior, authorization, "v2ParentReviewId");
    }

    private AgentPlan edited(
        AgentPlan plan,
        AgentAction action,
        AuthorizedPlanningContext.Prepared context,
        PlanStore.Stored prior,
        AgentTool tool,
        DashboardOperationProtocol.Envelope envelope,
        DashboardOperationCompiler.Result compiled,
        String authorization
    ) {
        var proposed = new AgentAction(
            action.id(),
            tool,
            action.title(),
            action.description(),
            true,
            compiled.intent()
        );
        plan = compositions.compile(plan, context, proposed, authorization);
        if (plan.actions().size() != 1) {
            throw new DashboardPreparationRejected(plan.explanation());
        }
        PrimaryDashboardVerification.verify(mapper, prior, plan, compiled, envelope, context);
        var metadata = new LinkedHashMap<>(plan.actions().getFirst().parameters());
        metadata.put("planningProtocol", DashboardOperationProtocol.VERSION);
        metadata.put("operationChanges", compiled.allowedChanges());
        metadata.put("expectedOutcomes", compiled.expectedOutcomes());
        metadata.put("responsiveReflow", compiled.responsiveReflow());
        return replace(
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

    /** The draft may have changed while the review was prepared; its version is read again. */
    private AgentPlan forCurrentDraft(
        AgentPlan plan,
        PlanStore.Stored prior,
        String authorization,
        Object pinnedDraftTarget
    ) {
        var target = draftTarget.load(prior, authorization);
        if (!target.equals(pinnedDraftTarget)) {
            throw IntentPlans.conflict("DASHBOARD_DRAFT_VERSION_CHANGED");
        }
        var prepared = plan.actions().getFirst();
        var values = new LinkedHashMap<>(prepared.parameters());
        values.putAll(target);
        return replace(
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
}
