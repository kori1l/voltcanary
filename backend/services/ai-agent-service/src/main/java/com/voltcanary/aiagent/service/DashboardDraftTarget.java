package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.adapter.PlanningContextRead;
import com.voltcanary.aiagent.model.ActionExecutionStatus;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.port.PlanStore;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.client.RestClient;

/** Fresh owning-domain draft identity. No model IDs, reconstruction or duplicate composition path. */
public final class DashboardDraftTarget {

    static final String DASHBOARD_ID = "dashboardId";
    private static final String DRAFT_ETAG = "draftEtag";

    private final RestClient dashboards;
    private final ObjectMapper mapper;
    private final PlanStore reviews;

    public DashboardDraftTarget(
        RestClient.Builder builder,
        String baseUrl,
        ObjectMapper mapper,
        PlanStore reviews
    ) {
        this.dashboards = builder.clone().baseUrl(baseUrl).build();
        this.mapper = mapper;
        this.reviews = reviews;
    }

    /** The owner's current version together with the exact definition it protects. */
    record Draft(Map<String, Object> target, JsonNode definition) {
        String etag() {
            return String.valueOf(target.get(DRAFT_ETAG));
        }
    }

    /** A dashboard named by the user has no review of ours; the owner's draft is the only base. */
    Draft read(String dashboardId, String authorization) {
        String id = UUID.fromString(dashboardId).toString();
        JsonNode draft = PlanningContextRead.read(
            dashboards,
            "/dashboards/" + id + "/draft",
            authorization,
            true
        );
        if (
            !id.equals(draft.path("dashboardId").asText()) ||
            !draft.path("definition").isObject() ||
            !draft.path("etag").isTextual()
        ) {
            throw IntentPlans.reject("DASHBOARD_DRAFT_INVALID");
        }
        return new Draft(
            Map.of(
                DASHBOARD_ID,
                id,
                DRAFT_ETAG,
                draft.path("etag").asText(),
                "baseRevision",
                draft.path("baseRevision").asInt()
            ),
            draft.path("definition")
        );
    }

    /** Re-reads the pinned target through the same base that produced it. */
    Map<String, Object> current(PlanStore.Stored base, Object pinned, String authorization) {
        if (base != null) {
            return load(base, authorization);
        }
        if (
            !(pinned instanceof Map<?, ?> target) ||
            !(target.get(DASHBOARD_ID) instanceof String id)
        ) {
            throw IntentPlans.reject("DASHBOARD_DRAFT_INVALID");
        }
        return read(id, authorization).target();
    }

    Map<String, Object> load(PlanStore.Stored base, String authorization) {
        if (base == null || base.plan().actions().size() != DashboardReviewPolicy.ACTION_COUNT) {
            throw IntentPlans.reject("EXECUTED_DASHBOARD_BASE_REQUIRED");
        }
        var action = base.plan().actions().getFirst();
        String id = null;
        if (action.tool() == AgentTool.UPDATE_DASHBOARD_DRAFT) {
            id = String.valueOf(action.parameters().get(DASHBOARD_ID));
        }
        if (base.status() == ReviewedPlanStatus.SUCCESS) {
            id = savedId(base);
        }
        if (id == null) {
            throw IntentPlans.reject("EXECUTED_DASHBOARD_BASE_REQUIRED");
        }
        var draft = read(id, authorization);
        if (base.status() == ReviewedPlanStatus.SUCCESS) {
            if (
                !mapper
                    .valueToTree(action.parameters().get("definition"))
                    .equals(draft.definition())
            ) {
                throw IntentPlans.conflict("DASHBOARD_BASE_CHANGED_REVIEW_CURRENT_DRAFT");
            }
        } else if (
            !String.valueOf(action.parameters().get(DRAFT_ETAG)).equals(
                draft.target().get(DRAFT_ETAG)
            )
        ) {
            throw IntentPlans.conflict("DASHBOARD_DRAFT_VERSION_CHANGED");
        }
        return draft.target();
    }

    String savedId(PlanStore.Stored review) {
        if (
            review.status() != ReviewedPlanStatus.SUCCESS ||
            review.plan().actions().size() != DashboardReviewPolicy.ACTION_COUNT
        ) {
            return null;
        }
        var action = review.plan().actions().getFirst();
        if (
            action.tool() != AgentTool.CREATE_DASHBOARD &&
            action.tool() != AgentTool.UPDATE_DASHBOARD_DRAFT
        ) {
            return null;
        }
        return reviews
            .actionResults(review.plan())
            .stream()
            .filter(
                receipt ->
                    receipt.actionId().equals(action.id()) &&
                    receipt.status() == ActionExecutionStatus.SUCCESS
            )
            .map(receipt -> receipt.result().get(DASHBOARD_ID))
            .filter(id -> id instanceof String || id instanceof UUID)
            .map(id -> UUID.fromString(id.toString()).toString())
            .findFirst()
            .orElseThrow(() -> IntentPlans.reject("DASHBOARD_RECEIPT_REQUIRED"));
    }
}
