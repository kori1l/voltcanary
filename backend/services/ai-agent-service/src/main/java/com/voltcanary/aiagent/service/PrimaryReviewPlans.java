package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentPlan;
import java.util.List;

final class PrimaryReviewPlans {

    static AgentPlan replace(AgentPlan plan, AgentAction action) {
        return new AgentPlan(
            plan.id(),
            plan.userId(),
            plan.userMessage(),
            plan.summary(),
            plan.explanation(),
            plan.safetyNotes(),
            List.of(action),
            plan.createdAt(),
            plan.providerType(),
            plan.providerName(),
            plan.modelId(),
            plan.providerId(),
            plan.modelConfigId(),
            plan.fallbackUsed()
        );
    }
}
