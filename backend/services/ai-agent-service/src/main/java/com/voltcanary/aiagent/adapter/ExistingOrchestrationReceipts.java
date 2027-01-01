package com.voltcanary.aiagent.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.model.ActionExecutionStatus;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import com.voltcanary.aiagent.port.PlanStore;
import com.voltcanary.aiagent.service.AiAgentOrchestrator;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext;
import com.voltcanary.aiagent.service.DeviceGroup;
import com.voltcanary.common.business.failure.FailureKind;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Reuses exact reviewed execution and action receipts, including its existing UNKNOWN reconciler. */
@Component
@RequiredArgsConstructor
public class ExistingOrchestrationReceipts implements OrchestrationPorts.Receipts {

    private static final Set<PlanningResourceKind> CONFIRMED_RESOURCE_KINDS = Set.of(
        PlanningResourceKind.DEVICE,
        PlanningResourceKind.SOURCE,
        PlanningResourceKind.DASHBOARD,
        PlanningResourceKind.ALERT,
        PlanningResourceKind.LOCATION,
        PlanningResourceKind.DATASET
    );

    private final PlanStore plans;
    private final AiAgentOrchestrator execution;
    private final AuthorizedPlanningContext contexts;
    private final ObjectMapper mapper;

    @Override
    public IntentPlans.Receipt inspect(
        IntentPlans.Review review,
        OrchestrationPorts.Session session
    ) {
        checkSession(session);
        var stored = plans.find(review.reviewId(), session.owner());
        var actual = new IntentPlans.Review(
            stored.plan().id(),
            stored.version(),
            stored.digest(),
            stored
                .plan()
                .actions()
                .stream()
                .map(action -> action.id())
                .toList(),
            stored
                .plan()
                .actions()
                .stream()
                .anyMatch(action -> action.requiresConfirmation())
        );
        if (!actual.equals(review)) {
            throw IntentPlans.conflict("REVIEW_CHANGED");
        }
        contexts.revalidate(stored.refs(), session.authorization());
        var actions = new LinkedHashMap<UUID, IntentPlans.ActionReceipt>();
        for (var result : plans.actionResults(stored.plan())) {
            actions.put(
                result.actionId(),
                new IntentPlans.ActionReceipt(result.status(), mapper.valueToTree(result.result()))
            );
        }
        return new IntentPlans.Receipt(actual, stored.status(), Map.copyOf(actions));
    }

    @Override
    public IntentPlans.Receipt execute(
        IntentPlans.Review review,
        OrchestrationPorts.Session session
    ) {
        var before = inspect(review, session);
        if (before.status() != ReviewedPlanStatus.READY) {
            return before;
        }
        execution.execute(
            session.user(),
            review.reviewId(),
            true,
            session.authorization(),
            review.version(),
            review.digest()
        );
        return inspect(review, session);
    }

    @Override
    public IntentPlans.Receipt reconcile(
        IntentPlans.Review review,
        OrchestrationPorts.Session session
    ) {
        var before = inspect(review, session);
        if (before.status() == ReviewedPlanStatus.UNKNOWN || resumesRows(review, session)) {
            execution.execute(
                session.user(),
                review.reviewId(),
                true,
                session.authorization(),
                review.version(),
                review.digest()
            );
        }
        return inspect(review, session);
    }

    @Override
    public JsonNode output(IntentPlans.Output output, OrchestrationPorts.Session session) {
        checkSession(session);
        var stored = plans.find(output.reviewId(), session.owner());
        var receipt = plans
            .actionResults(stored.plan())
            .stream()
            .filter(item -> item.actionId().equals(output.actionId()))
            .findFirst()
            .orElseThrow(() -> IntentPlans.reject("RECEIPT_UNAVAILABLE"));
        if (receipt.status() != ActionExecutionStatus.SUCCESS) {
            throw IntentPlans.reject("RECEIPT_NOT_SUCCESSFUL");
        }
        JsonNode result = mapper.valueToTree(receipt.result());
        JsonNode value = result.at(output.pointer());
        if (value.isMissingNode() || value.isNull()) {
            throw IntentPlans.reject("RECEIPT_OUTPUT_MISSING");
        }
        contexts.revalidate(stored.refs(), session.authorization());
        if (output.resourceKind() != null) {
            if (!CONFIRMED_RESOURCE_KINDS.contains(output.resourceKind()) || !value.isTextual()) {
                throw IntentPlans.reject("RESOURCE_KIND_INVALID");
            }
            var summary = new LinkedHashMap<String, Object>();
            if (result.hasNonNull("deviceId")) {
                summary.put("deviceId", result.path("deviceId").asText());
            }
            if (
                output.resourceKind() == PlanningResourceKind.SOURCE &&
                !summary.containsKey("deviceId")
            ) {
                throw IntentPlans.reject("SOURCE_OWNER_MISSING");
            }
            contexts.revalidate(
                List.of(
                    new AuthorizedPlanningContext.ResourceRef(
                        output.key(),
                        output.resourceKind(),
                        value.asText(),
                        summary
                    )
                ),
                session.authorization()
            );
        }
        return value.deepCopy();
    }

    @Override
    public boolean resumesRows(IntentPlans.Review review, OrchestrationPorts.Session session) {
        var stored = plans.find(review.reviewId(), session.owner());
        return DeviceGroup.resumable(stored.plan(), stored.status());
    }

    private void checkSession(OrchestrationPorts.Session session) {
        if (!contexts.scope(session.user(), session.authorization()).equals(session.owner())) {
            throw new IntentPlans.Rejected(FailureKind.FORBIDDEN, "SESSION_SCOPE_CHANGED");
        }
    }

    @Override
    public void invalidate(IntentPlans.Review review, OrchestrationPorts.Session session) {
        var actual = inspect(review, session);
        if (actual.status() == ReviewedPlanStatus.READY) {
            plans.invalidate(review.reviewId(), session.owner());
        } else if (actual.status().executionStarted()) {
            throw IntentPlans.conflict("REVIEW_ALREADY_DISPATCHED");
        }
    }
}
