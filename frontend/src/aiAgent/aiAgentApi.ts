import type { PlanStatus } from "./assistantStates";
import { t } from "../i18n";
import { apiRequest, prepareAiSession } from "../api/client";

export interface AgentAction {
  id: string;
  tool: string;
  title: string;
  description: string;
  requiresConfirmation: boolean;
  parameters: Record<string, unknown>;
}

export interface AgentPlan {
  task?: DashboardTaskSummary | null;
  restoredFromReviewId?: string | null;
  planId: string;
  previousReviewIds?: string[];
  summary: string;
  explanation: string;
  confirmationRequired: boolean;
  safetyNotes: string[];
  actions: AgentAction[];
  providerType?: string;
  providerName?: string;
  modelId?: string;
  providerId?: string | null;
  modelConfigId?: string | null;
  fallbackUsed?: boolean;
  version?: number;
  payloadDigest?: string;
  expiresAt?: string;
  planningStatus?: AgentPlanPlanningStatus;
  questions?: string[];
  clarification?: {
    missingFields: string[];
    suggestedReply: string;
    suggestionLabel: string;
    suggestedValues: Record<string, string | number | boolean>;
    requiresExplicitChoice?: boolean;
  } | null;
  executionStatus?: ReviewedPlanStatus | PlanStatus;
  execution?: ExecutePlanResponse | null;
}

/** The assistant keeps a resumable task only for dashboards. */
export const DASHBOARD_TASK_KIND = "DASHBOARD";

export interface DashboardTaskSummary {
  taskId: string;
  branchId: string;
  revision: number;
  kind: typeof DASHBOARD_TASK_KIND;
  originalRequest: string;
  name: string | null;
  lastAcceptedReviewId: string | null;
  status: DashboardTaskSummaryStatus;
  failureCategory: string | null;
  expiresAt: string;
  selectionStatus?: DashboardTaskSummarySelectionStatus;
  pending: {
    changeId: string;
    turnId: string;
    request: string;
    disposition: DashboardTaskSummaryDisposition;
  }[];
}

export interface DashboardTurnMetadata {
  requestId: string;
  taskId?: string;
  branchId?: string;
  expectedTaskRevision?: number;
  baseReviewId?: string;
  acceptedSuggestion?: boolean;
}

export async function getDashboardTask(taskId: string, branchId?: string) {
  const result = await apiRequest<{ task: DashboardTaskSummary; lastReview: AgentPlan | null }>(
    `/ai-agent/dashboard-tasks/${encodeURIComponent(taskId)}${branchId ? `?branchId=${encodeURIComponent(branchId)}` : ""}`,
  );
  if (
    !result?.task ||
    typeof result.task.taskId !== "string" ||
    typeof result.task.branchId !== "string" ||
    !Number.isInteger(result.task.revision)
  ) {
    throw new Error(t("aiAgent.unableToRestoreTheTaskTryRestoringItAgain"));
  }
  return result;
}

export interface ActionExecution {
  actionId: string;
  tool: string;
  status: ActionExecutionStatus;
  result: Record<string, unknown>;
  error: string | null;
}

export interface ExecutePlanResponse {
  planId: string;
  status: ReviewedPlanStatus;
  actions: ActionExecution[];
}

export async function clarifyAgentPlan(
  planId: string,
  message: string,
  metadata?: DashboardTurnMetadata,
) {
  await prepareAiSession();
  return apiRequest<AgentPlan>(`/ai-agent/plans/${encodeURIComponent(planId)}/clarifications`, {
    method: "POST",
    body: JSON.stringify({ message, ...metadata }),
  });
}

export async function createAgentPlan(
  message: string,
  context: Record<string, unknown> = {},
  providerId?: string,
  modelConfigId?: string,
  metadata?: DashboardTurnMetadata,
) {
  await prepareAiSession();
  return apiRequest<AgentPlan>("/ai-agent/plans", {
    method: "POST",
    body: JSON.stringify({ message, context, providerId, modelConfigId, ...metadata }),
  });
}

export function executeAgentPlan(
  planId: string,
  confirmed: boolean,
  expectedVersion?: number,
  payloadDigest?: string,
) {
  return apiRequest<ExecutePlanResponse>(`/ai-agent/plans/${planId}/execute`, {
    method: "POST",
    body: JSON.stringify({ confirmed, expectedVersion, payloadDigest }),
  });
}

export function getAgentPlan(planId: string) {
  return apiRequest<AgentPlan>(`/ai-agent/plans/${encodeURIComponent(planId)}`);
}

export function listAgentTools() {
  return apiRequest<string[]>("/ai-agent/tools");
}

export function getAssistantProfile() {
  return apiRequest<{ sourceMappingEnabled?: boolean }>("/ai-agent/orchestration/profile");
}

export const AgentPlanPlanningStatus = {
  READY: "READY",
  NEEDS_INPUT: "NEEDS_INPUT",
  FAILED: "FAILED",
} as const;

export type AgentPlanPlanningStatus =
  (typeof AgentPlanPlanningStatus)[keyof typeof AgentPlanPlanningStatus];

export const DashboardTaskSummaryStatus = {
  NEW: "NEW",
  PENDING: "PENDING",
  READY: "READY",
  NEEDS_INPUT: "NEEDS_INPUT",
  FAILED: "FAILED",
} as const;

export type DashboardTaskSummaryStatus =
  (typeof DashboardTaskSummaryStatus)[keyof typeof DashboardTaskSummaryStatus];

export const DashboardTaskSummarySelectionStatus = {
  UNVERIFIED: "UNVERIFIED",
  AVAILABLE: "AVAILABLE",
  UNAVAILABLE: "UNAVAILABLE",
} as const;

export type DashboardTaskSummarySelectionStatus =
  (typeof DashboardTaskSummarySelectionStatus)[keyof typeof DashboardTaskSummarySelectionStatus];

export const DashboardTaskSummaryDisposition = {
  PENDING: "PENDING",
  APPLIED: "APPLIED",
  FAILED: "FAILED",
  SUPERSEDED: "SUPERSEDED",
} as const;

export type DashboardTaskSummaryDisposition =
  (typeof DashboardTaskSummaryDisposition)[keyof typeof DashboardTaskSummaryDisposition];

export const ReviewedPlanStatus = {
  READY: "READY",
  NEEDS_INPUT: "NEEDS_INPUT",
  RUNNING: "RUNNING",
  SUCCESS: "SUCCESS",
  PARTIAL_SUCCESS: "PARTIAL_SUCCESS",
  FAILED: "FAILED",
  UNKNOWN: "UNKNOWN",
  EXPIRED: "EXPIRED",
  SUPERSEDED: "SUPERSEDED",
} as const;

export type ReviewedPlanStatus = (typeof ReviewedPlanStatus)[keyof typeof ReviewedPlanStatus];

export const ActionExecutionStatus = {
  READY: "READY",
  RUNNING: "RUNNING",
  SUCCESS: "SUCCESS",
  FAILED: "FAILED",
  UNKNOWN: "UNKNOWN",
} as const;

export type ActionExecutionStatus =
  (typeof ActionExecutionStatus)[keyof typeof ActionExecutionStatus];

export const ConversationResourceStatus = {
  NONE: "NONE",
  AVAILABLE: "AVAILABLE",
  UNAVAILABLE: "UNAVAILABLE",
  EXPIRED: "EXPIRED",
} as const;

export type ConversationResourceStatus =
  (typeof ConversationResourceStatus)[keyof typeof ConversationResourceStatus];
