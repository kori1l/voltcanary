import {
  ConversationRequestStatusSchema,
  ConversationResourceStatusSchema,
  SavedMessageVocabularySchema,
  type ConversationRequestStatus,
  type ConversationMessageRole,
  type ConversationMessageKind,
} from "./conversationProtocol";
import type { ConversationResourceStatus, AgentPlan, DashboardTurnMetadata } from "./aiAgentApi";
import { z } from "zod";
import {
  AssistantConsultationSchema,
  OrchestrationProgressSchema,
  ControlActionSchema,
  type ControlAction,
  type OrchestrationProgress,
  type AssistantConsultation,
} from "./assistantStates";
/** The answer form accepts free text; other answer kinds come from choices. */
const TEXT_ANSWER_KIND = "TEXT";

export type { OrchestrationProgress, AssistantConsultation } from "./assistantStates";
import { t } from "../i18n";
import { apiRequest, apiResponseRequest, prepareAiSession } from "../api/client";

export interface SavedConversation {
  id: string;
  title: string;
  revision: number;
  lastPlanId: string | null;
  createdAt: string;
  updatedAt: string;
  expiresAt: string;
}
export interface SavedMessage {
  id: string;
  sequence: number;
  requestId: string;
  role: ConversationMessageRole;
  kind: ConversationMessageKind;
  text: string;
  redacted: boolean;
  planId?: string;
  turnId?: string;
  outcome?: string;
}
export interface ConversationPage<T> {
  items: T[];
  nextCursor: string | null;
}
export interface RequirementSnapshot {
  revision: number;
  question: { id: string; revision: number; slots: string[]; choices: unknown[] } | null;
  slots: Record<string, { schemaId: string }>;
}
export const getRequirements = (planId: string) =>
  apiRequest<RequirementSnapshot>(`/ai-agent/plans/${encodeURIComponent(planId)}/requirements`);
export async function answerRequirement(
  planId: string,
  snapshot: RequirementSnapshot,
  requestId: string,
  text: string,
) {
  const question = snapshot.question;
  if (!question) throw new Error(t("aiAgent.clarificationIsNoLongerAvailable"));
  await prepareAiSession();
  return apiRequest<RequirementSnapshot>(
    `/ai-agent/plans/${encodeURIComponent(planId)}/requirements/answers`,
    {
      method: "POST",
      body: JSON.stringify({
        planId,
        requestId,
        questionId: question.id,
        expectedQuestionRevision: question.revision,
        expectedRequirementsRevision: snapshot.revision,
        answer: { kind: TEXT_ANSWER_KIND, text },
      }),
    },
  );
}
export interface ConversationDetail {
  conversation: SavedConversation;
  plan: AgentPlan | null;
  resourceStatus: ConversationResourceStatus;
  pendingStatus: ConversationRequestStatus | null;
  orchestration?: OrchestrationProgress;
  acceptedReview?: AgentPlan;
}
export const listAssistantConsultations = async (planId: string) =>
  z
    .array(AssistantConsultationSchema)
    .parse(
      await apiRequest<unknown>(`/ai-agent/plans/${encodeURIComponent(planId)}/consultations`),
    );
export function cancelAssistantConsultation(
  planId: string,
  task: AssistantConsultation,
  requestKey: string,
) {
  return apiRequest<unknown>(
    `/ai-agent/plans/${encodeURIComponent(planId)}/consultations/${encodeURIComponent(task.id)}/cancel`,
    { method: "POST", body: JSON.stringify({ expectedTaskRevision: task.revision, requestKey }) },
  ).then((result) => AssistantConsultationSchema.parse(result));
}
export interface SubmittedMessage {
  requestId: string;
  expectedRevision: number;
  text: string;
  context: Record<string, unknown>;
  parentPlanId?: string;
  metadata: DashboardTurnMetadata;
  automatic: boolean;
  displayText?: string;
  continueStepId?: string;
}
const path = (id: string) => `/ai-agent/conversations/${encodeURIComponent(id)}`;
export async function listConversations(before?: string) {
  const result = await apiRequest<{
    conversations: ConversationPage<SavedConversation>;
    activeConversationId: string | null;
  }>(`/ai-agent/conversations${before ? `?before=${encodeURIComponent(before)}` : ""}`);
  if (!Array.isArray(result?.conversations?.items))
    throw new Error(t("aiAgent.unableToLoadConversationHistory"));
  return result;
}
export const createConversation = (conversationId: string) =>
  apiRequest<SavedConversation>("/ai-agent/conversations", {
    method: "POST",
    body: JSON.stringify({ conversationId }),
  });
export const selectConversation = (id: string) =>
  apiRequest<SavedConversation>(path(id), { method: "PATCH" });
function parseHistoryValue<T>(schema: z.ZodType<T>, value: unknown): T {
  const parsed = schema.safeParse(value);
  if (!parsed.success) throw new Error(t("aiAgent.unableToLoadConversationHistory"));
  return parsed.data;
}

function validateConversation(detail: ConversationDetail): ConversationDetail {
  return {
    ...detail,
    pendingStatus: parseHistoryValue(
      ConversationRequestStatusSchema.nullable(),
      detail.pendingStatus,
    ),
    resourceStatus: parseHistoryValue(ConversationResourceStatusSchema, detail.resourceStatus),
    orchestration:
      detail.orchestration == null
        ? undefined
        : parseHistoryValue(OrchestrationProgressSchema, detail.orchestration),
  };
}
export const getConversation = (id: string) =>
  apiRequest<ConversationDetail>(path(id)).then(validateConversation);
export async function submitConversationMessage(id: string, body: SubmittedMessage) {
  await prepareAiSession();
  return apiRequest<ConversationDetail>(`${path(id)}/messages`, {
    method: "POST",
    body: JSON.stringify(body),
  }).then(validateConversation);
}
export async function controlOrchestration(
  plan: Pick<OrchestrationProgress, "planId" | "revision">,
  action: ControlAction,
  stepId: string | null = null,
) {
  return apiResponseRequest(`/ai-agent/orchestrations/${encodeURIComponent(plan.planId)}/control`, {
    method: "POST",
    body: JSON.stringify({
      version: "assistant-v2",
      kind: "control.request",
      requestId: crypto.randomUUID(),
      expectedRevision: plan.revision,
      action: ControlActionSchema.parse(action),
      stepId,
    }),
  });
}
const BEFORE_FIRST_MESSAGE_SEQUENCE = "0";

export async function conversationMessages(id: string) {
  const items: SavedMessage[] = [];
  let after = BEFORE_FIRST_MESSAGE_SEQUENCE;
  do {
    const page = await apiRequest<ConversationPage<SavedMessage>>(
      `${path(id)}/messages?after=${after}`,
    );
    items.push(
      ...page.items.map((message) => ({
        ...message,
        ...parseHistoryValue(SavedMessageVocabularySchema, message),
      })),
    );
    if (!page.nextCursor) break;
    if (Number(page.nextCursor) <= Number(after))
      throw new Error(t("aiAgent.unableToReadMessageOrder"));
    after = page.nextCursor;
  } while (true);
  return items;
}
