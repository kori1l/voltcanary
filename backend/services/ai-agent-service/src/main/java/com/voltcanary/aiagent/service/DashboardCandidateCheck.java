package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;

/** Last admission of a verified dashboard candidate before its review is saved or kept. */
@FunctionalInterface
public interface DashboardCandidateCheck {
    void accept(
        AgentPlan plan,
        AuthorizedPlanningContext.Prepared context,
        OrchestrationPorts.Refinement refinement
    );
}
