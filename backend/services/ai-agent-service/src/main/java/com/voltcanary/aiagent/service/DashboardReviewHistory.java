package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.domain.AiAgentFailure;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.port.PlanStore;
import com.voltcanary.common.business.failure.ApplicationFailure;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/** Owner-scoped immutable review ancestry, independent of model-generated layouts. */
final class DashboardReviewHistory {

    static final String RESTORED_FROM = "_restoredFromReviewId";
    private final PlanStore store;
    private final AuthorizedPlanningContext contexts;

    DashboardReviewHistory(PlanStore store, AuthorizedPlanningContext contexts) {
        this.store = store;
        this.contexts = contexts;
    }

    static boolean reviewed(PlanStore.Stored value) {
        return (
            value.status() == ReviewedPlanStatus.READY &&
            value.plan().actions().size() == DashboardReviewPolicy.ACTION_COUNT &&
            value.plan().actions().getFirst().tool() == AgentTool.CREATE_DASHBOARD &&
            value.plan().actions().getFirst().parameters().containsKey("definition")
        );
    }

    /** Newest first. One statement for each ancestor, because each names only its own parent. */
    private List<PlanStore.Stored> ancestors(PlanStore.Stored current) {
        return ancestors(current, null);
    }

    private static boolean available(PlanStore.Stored value, String parentKey) {
        return (
            reviewed(value) ||
            (parentKey != null &&
                value.status() == ReviewedPlanStatus.SUPERSEDED &&
                value.plan().actions().size() == DashboardReviewPolicy.ACTION_COUNT &&
                value.plan().actions().getFirst().tool() == AgentTool.CREATE_DASHBOARD &&
                value.plan().actions().getFirst().parameters().containsKey("definition"))
        );
    }

    private List<PlanStore.Stored> ancestors(PlanStore.Stored current, String parentKey) {
        return ancestors(current, parentKey, value -> available(value, parentKey));
    }

    private List<PlanStore.Stored> ancestors(
        PlanStore.Stored current,
        String parentKey,
        Predicate<PlanStore.Stored> eligible
    ) {
        var result = new ArrayList<PlanStore.Stored>();
        var scope = new AuthorizedPlanningContext.Scope(
            current.plan().userId(),
            current.accountId()
        );
        var seen = new HashSet<UUID>();
        seen.add(current.plan().id());
        var context = store.context(current.plan().id(), scope);
        for (int count = 0; count < DashboardReviewPolicy.MAX_HISTORY_DEPTH; count++) {
            Object linked = parentKey == null ? null : context.get(parentKey);
            if (linked == null && context.get("_clarification") instanceof Map<?, ?> state) {
                linked = state.get("parentPlanId");
            }
            if (!(linked instanceof String parent)) {
                break;
            }
            UUID id;
            try {
                id = UUID.fromString(parent);
            } catch (IllegalArgumentException invalid) {
                break;
            }
            if (!seen.add(id)) {
                break;
            }
            var entry = store.historyEntry(id, scope);
            if (entry.isEmpty()) {
                break;
            }
            context = entry.get().context();
            if (eligible.test(entry.get().review())) {
                result.add(entry.get().review());
            }
        }
        return result;
    }

    List<UUID> previousIds(PlanStore.Stored current) {
        var values = new ArrayList<>(
            ancestors(current)
                .stream()
                .map(item -> item.plan().id())
                .toList()
        );
        Collections.reverse(values);
        return List.copyOf(values);
    }

    CreationTaskPlanning.PreparedTask restore(
        AgentPlan requested,
        PlanStore.Stored parent,
        String authorization
    ) {
        return restore(requested, parent, authorization, null);
    }

    CreationTaskPlanning.PreparedTask restore(
        AgentPlan requested,
        PlanStore.Stored parent,
        String authorization,
        String parentKey
    ) {
        return restore(requested, parent, authorization, parentKey, value ->
            available(value, parentKey)
        );
    }

    CreationTaskPlanning.PreparedTask restoreDraft(
        AgentPlan requested,
        PlanStore.Stored parent,
        String authorization,
        DashboardDraftTarget drafts,
        String dashboardId
    ) {
        return restore(
            requested,
            parent,
            authorization,
            "v2ParentReviewId",
            value ->
                value.plan().actions().size() == DashboardReviewPolicy.ACTION_COUNT &&
                value.plan().actions().getFirst().parameters().containsKey("definition") &&
                dashboardId.equals(drafts.savedId(value))
        );
    }

    private CreationTaskPlanning.PreparedTask restore(
        AgentPlan requested,
        PlanStore.Stored parent,
        String authorization,
        String parentKey,
        Predicate<PlanStore.Stored> eligible
    ) {
        var parameters = requested.actions().getFirst().parameters();
        boolean keep = parameters.equals(Map.of("keepReview", true));
        Object raw = parameters.get("restoreSteps");
        var scope = new AuthorizedPlanningContext.Scope(parent.plan().userId(), parent.accountId());
        PlanStore.Stored target;
        if (keep) {
            if (!eligible.test(parent)) {
                throw invalid();
            }
            target = parent;
        } else {
            if (
                parameters.size() != DashboardReviewPolicy.RESTORE_PARAMETER_COUNT ||
                !(raw instanceof Number steps) ||
                steps.doubleValue() != steps.intValue() ||
                steps.intValue() < DashboardReviewPolicy.FIRST_RESTORE_STEP ||
                steps.intValue() > DashboardReviewPolicy.MAX_HISTORY_DEPTH
            ) {
                throw invalid();
            }
            var older = ancestors(parent, parentKey, eligible);
            if (steps.intValue() > older.size()) {
                throw invalid();
            }
            var chosen = older.get(steps.intValue() - DashboardReviewPolicy.FIRST_RESTORE_STEP);
            // The walk skips references; revalidation below needs those of the chosen review.
            target = store.find(chosen.plan().id(), scope);
        }
        contexts.revalidate(target.refs(), authorization);
        var original = target.plan().actions().getFirst();
        Map<String, Object> reviewed = original.parameters();
        if (keep && DashboardOperationProtocol.VERSION.equals(reviewed.get("planningProtocol"))) {
            var metadata = new LinkedHashMap<>(reviewed);
            metadata.put("operationChanges", Map.of());
            metadata.put("expectedOutcomes", List.of());
            metadata.put("responsiveReflow", false);
            reviewed = Map.copyOf(metadata);
        }
        var action = new AgentAction(
            UUID.randomUUID(),
            original.tool(),
            original.title(),
            original.description(),
            true,
            reviewed
        );
        var plan = new AgentPlan(
            requested.id(),
            requested.userId(),
            requested.userMessage(),
            keep
                ? AssistantMessages.VERSION_PRESERVED_UNCHANGED.text()
                : AssistantMessages.PREVIOUS_VERSION_RESTORED.text(),
            keep
                ? AssistantMessages.THE_EXACT_CURRENT_DASHBOARD_VERSION_WAS_PRESERVED_UNCHANGED.text()
                : AssistantMessages.THE_EXACT_SAVED_DASHBOARD_VERSION_WAS_RESTORED_CHECK_THE.text(),
            requested.safetyNotes(),
            List.of(action),
            requested.createdAt(),
            requested.providerType(),
            requested.providerName(),
            requested.modelId(),
            requested.providerId(),
            requested.modelConfigId(),
            requested.fallbackUsed()
        );
        var values = new LinkedHashMap<>(store.context(target.plan().id(), scope));
        if (keep) {
            values.remove(RESTORED_FROM);
        } else {
            values.put(RESTORED_FROM, target.plan().id().toString());
        }
        return new CreationTaskPlanning.PreparedTask(
            plan,
            new AuthorizedPlanningContext.Prepared(scope, Map.copyOf(values), target.refs())
        );
    }

    private ApplicationFailure invalid() {
        return AiAgentFailure.REVIEW_VERSION_UNAVAILABLE.because(
            AssistantMessages.SELECT_AN_AVAILABLE_PREVIOUS_DASHBOARD_VERSION_FROM_HISTORY.text()
        );
    }
}
