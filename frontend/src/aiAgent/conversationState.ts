import { t } from "../i18n";
import { getAgentPlan, type AgentPlan, type DashboardTaskSummary } from "./aiAgentApi";
import {
  conversationMessages,
  type ConversationDetail,
  type OrchestrationProgress,
} from "./conversationApi";
import { lastDashboardTask } from "./assistantTaskRecovery";
import { readConversationDraft } from "./conversationDrafts";

export interface ConversationTurn {
  id: string;
  role: "user" | "assistant";
  text: string;
  planId?: string;
  turnId?: string;
  automatic?: boolean;
  redacted?: boolean;
  kind?: string;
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
  pendingStatus?: string | null;
  resourceStatus?: string;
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
        ["CREATE_DASHBOARD", "UPDATE_DASHBOARD_DRAFT"].includes(action.tool) &&
        action.parameters.definition,
    ) && plan.planningStatus !== "NEEDS_INPUT"
  );
}
export function reviewSelection(plan: AgentPlan, previous?: Conversation) {
  const inherited =
    plan.previousReviewIds ??
    (previous?.reviewIds ?? []).slice(
      0,
      (previous?.reviewIndex ?? (previous?.reviewIds?.length ?? 0) - 1) + 1,
    );
  const reviewIds = [...new Set([...inherited, ...(dashboardReview(plan) ? [plan.planId] : [])])];
  return { reviewIds, reviewIndex: reviewIds.length - 1 };
}
export const fresh = (): Conversation => ({
  id: crypto.randomUUID(),
  title: t("aiAgent.newConversation"),
  turns: [],
  plan: null,
  draft: readConversationDraft("new"),
  context: {},
  revision: 0,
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
    plan.executionStatus === "READY"
  ) {
    try {
      const selected = await getAgentPlan(pointer.selectedReviewId);
      if (
        dashboardReview(selected) &&
        selected.task?.taskId === pointer.taskId &&
        selected.task.branchId === pointer.branchId &&
        selected.executionStatus === "READY"
      ) {
        plan = selected;
        reviews.reviewIndex = reviews.reviewIds?.indexOf(selected.planId) ?? 0;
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
