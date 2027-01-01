package com.voltcanary.aiagent.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.domain.ConversationRedaction;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.context.ContextSources;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanStore;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts.Session;
import com.voltcanary.aiagent.port.PlanStore;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext;
import com.voltcanary.aiagent.service.CurrentWidgetInventory;
import com.voltcanary.aiagent.service.ReviewSubject;
import com.voltcanary.common.business.failure.FailureKind;
import java.util.Set;
import lombok.RequiredArgsConstructor;

/** Immutable reviewed commands are mandatory context for refinement, including a just-superseded review. */
@RequiredArgsConstructor
public final class ScopedReviewContext implements ContextSources.Reviews {

    private final PlanStore reviews;
    private final IntentPlanStore plans;
    private final AuthorizedPlanningContext authority;
    private final ProtocolValidator validator;
    private final ObjectMapper mapper;

    @Override
    public ContextSources.BaseReview read(IntentPlans.ModelInput input, Session session) {
        if (ReviewSubject.requestedDashboard(input).isPresent()) {
            return null;
        }
        var submitted = validator.parse(
            plans.request(session.owner(), input.state().planId(), input.token().requestId())
        );
        var subject = ReviewSubject.forStep(
            submitted.path("selectedReviewId").asText(null),
            input.state()
        ).orElse(null);
        if (subject == null) {
            return null;
        }
        String selected = subject.reviewId().toString();
        if (!session.owner().equals(authority.scope(session.user(), session.authorization()))) {
            throw new IntentPlans.Rejected(FailureKind.FORBIDDEN, "CONTEXT_SCOPE_CHANGED");
        }
        var review = reviews.find(subject.reviewId(), session.owner());
        authority.revalidate(review.refs(), session.authorization());
        var data = mapper
            .createObjectNode()
            .put("reviewId", selected)
            .put("version", review.version())
            .put("digest", review.digest())
            .put("status", review.status().name());
        var actions = data.putArray("actions");
        for (var action : review.plan().actions()) {
            // Reviewed definitions are server-compiled and deeper than raw user input. Apply canonical bounds and the existing secret policy.
            var parameters = mapper.valueToTree(action.parameters());
            validator.parse(parameters.toString());
            var safe = ConversationRedaction.value(parameters, JsonNode.class, mapper);
            if (!safe.equals(parameters)) {
                throw IntentPlans.reject("REVIEW_CONTEXT_CONTAINS_CREDENTIALS");
            }
            var value = actions
                .addObject()
                .put("actionId", action.id().toString())
                .put("tool", action.tool().name());
            value.set("parameters", mapper.valueToTree(action.parameters()));
            if (
                Set.of(AgentTool.CREATE_DASHBOARD, AgentTool.UPDATE_DASHBOARD_DRAFT).contains(
                    action.tool()
                )
            ) {
                value.set(
                    "currentWidgetInventory",
                    CurrentWidgetInventory.from(mapper, parameters)
                );
            }
        }
        validator.parse(data.toString());
        return new ContextSources.BaseReview(selected, review.digest(), data);
    }
}
