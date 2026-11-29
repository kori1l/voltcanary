import type { AgentPlan } from "./aiAgentApi";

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
