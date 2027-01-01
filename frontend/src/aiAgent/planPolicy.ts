import { ReviewedPlanStatus, type AgentPlan } from "./aiAgentApi";

export function planMutates(plan: AgentPlan) {
  return (
    plan.confirmationRequired ||
    plan.actions.some(
      (action) =>
        action.requiresConfirmation ||
        /create|update|delete|save|rotate|start|stop|disable|enable/i.test(action.tool),
    )
  );
}

/** The plan has changed something or may have; a new version of its review cannot replace it. */
export const startedPlanStatuses: readonly ReviewedPlanStatus[] = [
  ReviewedPlanStatus.RUNNING,
  ReviewedPlanStatus.UNKNOWN,
  ReviewedPlanStatus.SUCCESS,
  ReviewedPlanStatus.PARTIAL_SUCCESS,
];
