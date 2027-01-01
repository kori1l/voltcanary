import { isOneOf } from "../shared/valueMembership";
import { AgentTool } from "./agentToolContract";
import type {
  ConversationRequestStatus,
  ConversationMessageKind,
  ConversationMessageRole,
} from "./conversationProtocol";
import type { ConversationResourceStatus } from "./aiAgentApi";
import { ReviewedPlanStatus, AgentPlanPlanningStatus } from "./aiAgentApi";
import { t } from "../i18n";
import { getAgentPlan, type AgentPlan, type DashboardTaskSummary } from "./aiAgentApi";
import {
  conversationMessages,
  type ConversationDetail,
  type OrchestrationProgress,
} from "./conversationApi";
import { lastDashboardTask } from "./assistantTaskRecovery";
import { readConversationDraft } from "./conversationDrafts";

const FIRST_REVIEW_INDEX = 0;
const EMPTY_REVIEW_COUNT = 0;
const REVIEW_INDEX_STEP = 1;
const INITIAL_CONVERSATION_REVISION = 0;

export interface ConversationTurn {
  id: string;
  role: ConversationMessageRole;
  text: string;
  planId?: string;
  turnId?: string;
  requestId?: string;
  automatic?: boolean;
  redacted?: boolean;
  kind?: ConversationMessageKind;
  outcome?: string;
}
export interface Conversation {
  id: string;
  title: string;
  turns: ConversationTurn[];
  plan: AgentPlan | null;
  draft: string;
  context: Record<string, unknown>;
  revision: number;
  saved: boolean;
  allowAutoReply?: boolean;
  pendingStatus?: ConversationRequestStatus | null;
  resourceStatus?: ConversationResourceStatus;
  task?: DashboardTaskSummary;
  retainedPreview?: AgentPlan;
  autoAnsweredFields?: string[];
  reviewIds?: string[];
  reviewIndex?: number;
  orchestration?: OrchestrationProgress;
}
export function dashboardReview(plan: AgentPlan) {
  return (
    plan.actions.some(
      (action) =>
        isOneOf(action.tool, [AgentTool.CREATE_DASHBOARD, AgentTool.UPDATE_DASHBOARD_DRAFT]) &&
        action.parameters.definition,
    ) && plan.planningStatus !== AgentPlanPlanningStatus.NEEDS_INPUT
  );
}
export function reviewSelection(plan: AgentPlan, previous?: Conversation) {
  const inherited =
    plan.previousReviewIds ??
    (previous?.reviewIds ?? []).slice(
      FIRST_REVIEW_INDEX,
      (previous?.reviewIndex ??
        (previous?.reviewIds?.length ?? EMPTY_REVIEW_COUNT) - REVIEW_INDEX_STEP) +
        REVIEW_INDEX_STEP,
    );
  const reviewIds = [...new Set([...inherited, ...(dashboardReview(plan) ? [plan.planId] : [])])];
  return { reviewIds, reviewIndex: reviewIds.length - REVIEW_INDEX_STEP };
}
export const fresh = (): Conversation => ({
  id: crypto.randomUUID(),
  title: t("aiAgent.newConversation"),
  turns: [],
  plan: null,
  draft: readConversationDraft("new"),
  context: {},
  revision: INITIAL_CONVERSATION_REVISION,
  saved: false,
  allowAutoReply: false,
});

export async function hydrate(
  detail: ConversationDetail,
  previous?: Conversation,
): Promise<Conversation> {
  const saved = detail.conversation,
    messages = await conversationMessages(saved.id);
  let plan = detail.plan;
  const reviews: Pick<Conversation, "reviewIds" | "reviewIndex"> = plan
    ? reviewSelection(plan, previous)
    : {};
  const pointer = lastDashboardTask();
  if (
    !previous &&
    plan?.task &&
    pointer?.selectedReviewId &&
    pointer.taskId === plan.task.taskId &&
    pointer.branchId === plan.task.branchId &&
    plan.executionStatus === ReviewedPlanStatus.READY
  ) {
    try {
      const selected = await getAgentPlan(pointer.selectedReviewId);
      if (
        dashboardReview(selected) &&
        selected.task?.taskId === pointer.taskId &&
        selected.task.branchId === pointer.branchId &&
        selected.executionStatus === ReviewedPlanStatus.READY
      ) {
        plan = selected;
        reviews.reviewIndex = reviews.reviewIds?.indexOf(selected.planId) ?? FIRST_REVIEW_INDEX;
      }
    } catch {
      /* The latest server review remains available if an old snapshot expired. */
    }
  }
  const retainedPreview =
    plan && dashboardReview(plan)
      ? undefined
      : detail.acceptedReview && dashboardReview(detail.acceptedReview)
        ? detail.acceptedReview
        : (previous?.retainedPreview ??
          (previous?.plan && dashboardReview(previous.plan) ? previous.plan : undefined));
  return {
    ...fresh(),
    ...(previous ?? {}),
    id: saved.id,
    title: saved.title,
    revision: saved.revision,
    saved: true,
    turns: messages.map((message) => ({ ...message, planId: message.planId ?? undefined })),
    plan,
    task: plan?.task ?? undefined,
    draft: readConversationDraft(saved.id),
    resourceStatus: detail.resourceStatus,
    pendingStatus: detail.pendingStatus,
    orchestration: detail.orchestration,
    retainedPreview,
    allowAutoReply: false,
    ...reviews,
  };
}
