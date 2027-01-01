package com.voltcanary.aiagent.orchestration.context;

import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import java.util.List;
import lombok.RequiredArgsConstructor;

/** Reads what the plan already confirmed and rejects a turn whose confirmed state changed. */
@RequiredArgsConstructor
public final class ConfirmedContext {

    private final OrchestrationPorts.Receipts receipts;
    private final ContextSources.Reviews reviews;
    private final ContextSources.Initial initial;

    List<AssistantProtocol.Fact> facts(
        IntentPlans.ModelInput input,
        OrchestrationPorts.Session session
    ) {
        for (var confirmed : input.state().facts()) {
            if (
                confirmed.output() != null &&
                !receipts.output(confirmed.output(), session).equals(confirmed.fact().value())
            ) {
                throw IntentPlans.reject("RECEIPT_CONTEXT_CHANGED");
            }
        }
        return input.state().facts().stream().map(IntentPlans.Confirmed::fact).toList();
    }

    ContextSources.BaseReview baseReview(
        IntentPlans.ModelInput input,
        OrchestrationPorts.Session session
    ) {
        boolean includesBase = initial.includesBaseReview(input);
        var base = includesBase ? reviews.read(input, session) : null;
        if (includesBase && base == null && input.state().focus().reviewId() != null) {
            throw IntentPlans.reject("MANDATORY_BASE_REVIEW_UNAVAILABLE");
        }
        return base;
    }

    List<AssistantProtocol.Choice> plannerChoices(
        IntentPlans.ModelInput input,
        OrchestrationPorts.Session session
    ) {
        return initial.plannerChoices(input, session);
    }

    /** The context that belongs to the skill itself; null when the skill has none. */
    AssistantProtocol.LoadedContext initial(
        IntentPlans.ModelInput input,
        OrchestrationPorts.Session session
    ) {
        return initial.read(input, session);
    }
}
