import { AgentPlanPlanningStatus } from "./aiAgentApi";
import { t } from "../i18n";
import type { AgentPlan } from "./aiAgentApi";
import { PlanningFailureSchema } from "./assistantStates";

export interface AssistantDefaultReply {
  message: string;
  label: string;
}

export function assistantDefaultReply(plan: AgentPlan | null): AssistantDefaultReply | null {
  if (
    plan?.planningStatus !== AgentPlanPlanningStatus.NEEDS_INPUT ||
    plan.execution ||
    (plan.expiresAt && Date.parse(plan.expiresAt) <= Date.now())
  )
    return null;
  if (plan.safetyNotes.some((note) => PlanningFailureSchema.safeParse(note).success)) return null;
  const question = plan.clarification;
  if (question?.requiresExplicitChoice) return null;
  if (!question?.missingFields.length || !question.suggestedValues) return null;
  const values = question.missingFields.map((field) => question.suggestedValues[field]);
  if (
    values.some(
      (value) =>
        value == null || typeof value === "object" || (typeof value === "string" && !value.trim()),
    )
  )
    return null;
  const message = t("aiAgent.useTheSuggestedValuesValueKeepTheOtherParametersUnchanged", {
    value0: JSON.stringify(question.suggestedValues),
  });
  if (message.length > 2000) return null;
  return { label: values.map(String).join("; "), message };
}
