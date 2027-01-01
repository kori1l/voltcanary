package com.voltcanary.aiagent.service;

import static com.voltcanary.aiagent.service.PrimaryReviewPlans.replace;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.aiagent.domain.DashboardEditScope;
import com.voltcanary.aiagent.domain.DashboardOperation;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Dashboard composition, undo and draft-version admission; returns a review candidate only. */
@lombok.RequiredArgsConstructor
final class PrimaryDashboardReviews {

    static final String DEVICE_NAMES = "deviceNames";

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
        if (DashboardEditScope.of(context.context()) == DashboardEditScope.NAME_ONLY) {
            return rename(
                plan,
                action,
                context,
                prior,
                envelope,
                authorization,
                pinnedDraftTarget,
                verification,
                DashboardOperationGoals.read(payload, goals)
            );
        }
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

    /** Saves the owner's exact definition with one field replaced; nothing is recomposed. */
    private Candidate rename(
        AgentPlan plan,
        AgentAction action,
        AuthorizedPlanningContext.Prepared context,
        PlanStore.Stored prior,
        DashboardOperationProtocol.Envelope envelope,
        String authorization,
        Object pinnedDraftTarget,
        DashboardRefinement verification,
        Map<String, Set<String>> goalsByOperation
    ) {
        if (
            envelope.operations().size() != DashboardReviewPolicy.ACTION_COUNT ||
            !(envelope.operations().getFirst() instanceof
                    DashboardOperation.RenameDashboard renamed)
        ) throw IntentPlans.reject("DASHBOARD_NAME_ONLY_EDIT");
        if (
            !draftTarget.current(prior, pinnedDraftTarget, authorization).equals(pinnedDraftTarget)
        ) throw IntentPlans.conflict("DASHBOARD_DRAFT_VERSION_CHANGED");
        var draft = draftTarget.read(
            String.valueOf(((Map<?, ?>) pinnedDraftTarget).get(DashboardDraftTarget.DASHBOARD_ID)),
            authorization
        );
        if (!draft.target().equals(pinnedDraftTarget)) throw IntentPlans.conflict(
            "DASHBOARD_DRAFT_VERSION_CHANGED"
        );
        // The owner stores a trimmed dashboard name.
        String name = renamed.name().trim();
        var definition = draft.definition().<ObjectNode>deepCopy().put("name", name);
        var refinement = verification.renamed(
            draft,
            definition,
            name,
            goalsByOperation.get(renamed.id())
        );
        var values = new LinkedHashMap<String, Object>(draft.target());
        values.put("definition", mapper.convertValue(definition, Map.class));
        values.put(DEVICE_NAMES, context.context().getOrDefault(DEVICE_NAMES, List.of()));
        values.put("planningProtocol", DashboardOperationProtocol.VERSION);
        var reviewed = replace(
            plan,
            new AgentAction(
                action.id(),
                AgentTool.UPDATE_DASHBOARD_DRAFT,
                AssistantMessages.UPDATE_DASHBOARD_DRAFT.text(),
                AssistantMessages.THIS_DASHBOARD_WILL_BE_UPDATED_AFTER_ITS_VERSION_IS.text(),
                true,
                Map.copyOf(values)
            )
        );
        return new Candidate(reviewed, context, refinement);
    }
}
