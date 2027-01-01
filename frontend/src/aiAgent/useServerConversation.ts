import { ControlAction } from "./assistantStates";
import { useTriggeredEffect } from "../components/useTriggeredEffect";
import {
  ConversationRequestStatus,
  CONVERSATION_MESSAGE_MAX_CHARACTERS,
} from "./conversationProtocol";
import {
  ReviewedPlanStatus,
  ConversationResourceStatus,
  AgentPlanPlanningStatus,
  executeAgentPlan,
  getAgentPlan,
  getDashboardTask,
  type ExecutePlanResponse,
} from "./aiAgentApi";
import { HttpStatus } from "../api/httpStatus";
import { isOneOf } from "../shared/valueMembership";
import { useTranslation } from "react-i18next";
import { t as translate } from "../i18n";
import {
  useEffect,
  useRef,
  useState,
  useSyncExternalStore,
  useCallback,
  useEffectEvent,
} from "react";
import {
  ApiError,
  isAuthenticated,
  sessionIdentityRevision,
  subscribeSession,
} from "../api/client";
import {
  lastAssistantTask,
  rememberAssistantTask,
  lastDashboardTask,
  rememberDashboardTask,
  forgetDashboardTask,
} from "./assistantTaskRecovery";
import {
  controlOrchestration,
  createConversation,
  getConversation,
  listConversations,
  selectConversation,
  submitConversationMessage,
  type SavedConversation,
  type SubmittedMessage,
  answerRequirement,
  getRequirements,
  type RequirementSnapshot,
} from "./conversationApi";
import { saveConversationDraft } from "./conversationDrafts";
import { planMutates } from "./planPolicy";
import { choiceContext } from "./questionChoice";
import type { QuestionChoice } from "./assistantStates";
import type { AssistantPhase } from "./AssistantProgress";
import {
  fresh,
  hydrate,
  reviewSelection,
  dashboardReview,
  type Conversation,
} from "./conversationState";

export type { ConversationTurn } from "./conversationState";

const INITIAL_ASYNC_GENERATION = 0;
const INITIAL_TASK_REVISION = 0;
const SINGLE_ANSWER_SLOT = 1;
const PENDING_REQUEST_POLL_INTERVAL_MS = 3000;
const REVIEW_INDEX_STEP = 1;
const NO_REVIEW_INDEX = -1;
const NETWORK_FAILURE_STATUS = 0;

export function useServerConversation() {
  const { t } = useTranslation();
  const identity = useSyncExternalStore(
    subscribeSession,
    sessionIdentityRevision,
    sessionIdentityRevision,
  );
  const [conversation, setConversation] = useState<Conversation>(fresh);
  const [history, setHistory] = useState<SavedConversation[]>([]),
    [historyCursor, setHistoryCursor] = useState<string | null>(null);
  const [busy, setBusy] = useState(false),
    [error, setError] = useState<string | null>(null),
    [draftSaved, setDraftSaved] = useState(true);
  const [phase, setPhase] = useState<AssistantPhase>("planning");
  const [activeTurnId, setActiveTurnId] = useState<string | null>(null);
  const current = useRef(conversation);
  current.current = conversation;
  const generation = useRef(INITIAL_ASYNC_GENERATION),
    pending = useRef(false),
    mounted = useRef(true);
  /** Conversation requested while the history is still being restored. It starts afterwards. */
  const recovering = useRef(false),
    requestedStart = useRef<{ context: Record<string, unknown>; draft: string } | null>(null);
  const retry = useRef<{ fingerprint: string; body: SubmittedMessage } | null>(null);
  const requirementRetry = useRef<{
    planId: string;
    questionId: string;
    text: string;
    snapshot: RequirementSnapshot;
    requestId: string;
  } | null>(null);
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
      generation.current++;
    };
  }, []);
  const active = useCallback(
    (version: number, actor: number) =>
      mounted.current && version === generation.current && actor === sessionIdentityRevision(),
    [],
  );
  const refreshHistory = useCallback(
    async (version: number, actor: number, before?: string) => {
      const result = await listConversations(before);
      if (active(version, actor)) {
        setHistory((items) =>
          before
            ? [
                ...items,
                ...result.conversations.items.filter(
                  (item) => !items.some((old) => old.id === item.id),
                ),
              ]
            : result.conversations.items,
        );
        setHistoryCursor(result.conversations.nextCursor);
      }
      return result;
    },
    [active],
  );
  const startRequested = useEffectEvent(() => {
    const requested = requestedStart.current;
    requestedStart.current = null;
    if (requested) void newConversation(requested.context, requested.draft);
  });
  useTriggeredEffect([identity], [active, refreshHistory], () => {
    const version = ++generation.current,
      actor = sessionIdentityRevision();
    pending.current = false;
    recovering.current = false;
    requestedStart.current = null;
    retry.current = null;
    requirementRetry.current = null;
    setConversation(fresh());
    setHistory([]);
    setHistoryCursor(null);
    setError(null);
    setDraftSaved(true);
    setActiveTurnId(null);
    if (!isAuthenticated()) {
      setBusy(false);
      return;
    }
    pending.current = true;
    recovering.current = true;
    setBusy(true);
    setPhase("recovering");
    void (async () => {
      try {
        const result = await refreshHistory(version, actor);
        if (result.activeConversationId && !requestedStart.current && active(version, actor)) {
          const restored = await hydrate(await getConversation(result.activeConversationId));
          if (active(version, actor) && !requestedStart.current) setConversation(restored);
        }
      } catch (failure) {
        if (active(version, actor))
          setError(
            failure instanceof Error
              ? failure.message
              : translate("aiAgent.historyUnavailableRefreshTheConversation"),
          );
      } finally {
        if (active(version, actor)) {
          pending.current = false;
          recovering.current = false;
          setBusy(false);
          startRequested();
        }
      }
    })();
  });
  function patch(values: Partial<Conversation>) {
    if (values.draft !== undefined)
      setDraftSaved(
        saveConversationDraft(current.current.saved ? current.current.id : "new", values.draft),
      );
    setConversation((previous) => ({ ...previous, ...values }));
  }
  async function newConversation(context: Record<string, unknown> = {}, draft = "") {
    if (pending.current) {
      if (recovering.current) requestedStart.current = { context, draft };
      return;
    }
    const version = ++generation.current,
      actor = sessionIdentityRevision();
    retry.current = null;
    const next = { ...fresh(), draft, context };
    setConversation(next);
    setError(null);
    saveConversationDraft("new", draft);
    if (!isAuthenticated()) return;
    pending.current = true;
    setBusy(true);
    try {
      const saved = await createConversation(next.id);
      if (active(version, actor)) {
        saveConversationDraft(saved.id, draft);
        setConversation({ ...next, saved: true, revision: saved.revision });
        await refreshHistory(version, actor);
      }
    } catch (failure) {
      if (active(version, actor))
        setError(
          failure instanceof Error ? failure.message : t("aiAgent.unableToSaveConversation"),
        );
    } finally {
      if (active(version, actor)) {
        pending.current = false;
        setBusy(false);
      }
    }
  }
  async function select(id: string) {
    if (pending.current) return;
    const version = ++generation.current,
      actor = sessionIdentityRevision();
    pending.current = true;
    setBusy(true);
    setPhase("recovering");
    setError(null);
    try {
      await selectConversation(id);
      const restored = await hydrate(await getConversation(id));
      if (active(version, actor)) {
        retry.current = null;
        setConversation(restored);
      }
    } catch (failure) {
      if (active(version, actor))
        setError(failure instanceof Error ? failure.message : t("aiAgent.conversationUnavailable"));
    } finally {
      if (active(version, actor)) {
        pending.current = false;
        setBusy(false);
      }
    }
  }
  async function reload() {
    if (pending.current) return;
    const previous = current.current,
      version = ++generation.current,
      actor = sessionIdentityRevision();
    pending.current = true;
    setBusy(true);
    setPhase("recovering");
    try {
      const history = await refreshHistory(version, actor);
      const id = previous.saved ? previous.id : history.activeConversationId;
      if (id) {
        const restored = await hydrate(
          await getConversation(id),
          previous.saved ? previous : undefined,
        );
        if (active(version, actor)) setConversation(restored);
      }
      if (active(version, actor)) setError(null);
    } catch (failure) {
      if (active(version, actor))
        setError(
          failure instanceof Error ? failure.message : t("aiAgent.unableToRefreshConversation"),
        );
    } finally {
      if (active(version, actor)) {
        pending.current = false;
        setBusy(false);
      }
    }
  }
  const pollPendingRequest = useEffectEvent(reload);
  useTriggeredEffect([conversation.id], [conversation.pendingStatus], () => {
    if (conversation.pendingStatus !== ConversationRequestStatus.PENDING) return;
    const timer = window.setInterval(
      () => void pollPendingRequest(),
      PENDING_REQUEST_POLL_INTERVAL_MS,
    );
    return () => window.clearInterval(timer);
  });
  async function answerTypedName(
    previous: Conversation,
    text: string,
    version: number,
    actor: number,
  ) {
    const plan = previous.orchestration;
    const question = plan?.pendingQuestion;
    if (!plan || !question || previous.plan?.clarification?.missingFields.join(",") !== "name")
      return false;
    let attempt = requirementRetry.current;
    if (
      attempt?.planId !== plan.planId ||
      attempt.questionId !== question.questionId ||
      attempt.text !== text
    ) {
      const snapshot = await getRequirements(plan.planId);
      if (!active(version, actor)) return true;
      if (!snapshot.question) return false;
      if (snapshot.question.id !== question.questionId)
        throw new Error(t("aiAgent.clarificationChangedRefreshTheConversation"));
      const [slot] = snapshot.question.slots;
      if (
        snapshot.question.slots.length !== SINGLE_ANSWER_SLOT ||
        snapshot.question.choices.length ||
        snapshot.slots[slot]?.schemaId !== "text-v1"
      )
        return false;
      attempt = {
        planId: plan.planId,
        questionId: question.questionId,
        text,
        snapshot,
        requestId: crypto.randomUUID(),
      };
      requirementRetry.current = attempt;
    }
    await answerRequirement(plan.planId, attempt.snapshot, attempt.requestId, text);
    if (!active(version, actor)) return true;
    const detail = await getConversation(previous.id);
    const restored = await hydrate(detail, previous);
    if (active(version, actor)) {
      requirementRetry.current = null;
      saveConversationDraft(previous.id, "");
      setConversation({ ...restored, draft: "" });
    }
    return true;
  }
  async function send(
    override?: string,
    automatic = false,
    displayText?: string,
    continueStepId?: string,
    chosen?: QuestionChoice,
  ) {
    let previous = current.current;
    if (chosen) previous = { ...previous, context: choiceContext(chosen, previous.context) };
    const text = (override ?? previous.draft).trim();
    if (
      !text ||
      text.length > CONVERSATION_MESSAGE_MAX_CHARACTERS ||
      pending.current ||
      previous.pendingStatus === ConversationRequestStatus.PENDING
    )
      return;
    const version = ++generation.current,
      actor = sessionIdentityRevision();
    pending.current = true;
    setPhase("planning");
    setBusy(true);
    setError(null);
    try {
      if (!automatic && !continueStepId && (await answerTypedName(previous, text, version, actor)))
        return;
      if (!previous.saved) {
        const saved = await createConversation(previous.id);
        if (!active(version, actor)) return;
        saveConversationDraft(saved.id, previous.draft);
        previous = { ...previous, saved: true, revision: saved.revision };
        setConversation(previous);
      }
      const status = previous.plan?.execution?.status ?? previous.plan?.executionStatus;
      // A failed preparation still owns the user's pending intent; a short reply must keep that task.
      const continuation =
        previous.plan &&
        previous.resourceStatus !== ConversationResourceStatus.UNAVAILABLE &&
        !isOneOf(status, [
          ReviewedPlanStatus.SUCCESS,
          ReviewedPlanStatus.FAILED,
          ReviewedPlanStatus.PARTIAL_SUCCESS,
          ReviewedPlanStatus.RUNNING,
          ReviewedPlanStatus.UNKNOWN,
          ReviewedPlanStatus.EXPIRED,
        ]);
      const fingerprint = JSON.stringify([
        previous.id,
        previous.plan?.planId,
        text,
        previous.context,
        automatic,
        continueStepId,
      ]);
      if (retry.current?.fingerprint !== fingerprint) {
        const task =
          !previous.plan || continuation ? (previous.task ?? previous.plan?.task) : undefined;
        const taskId = task?.taskId ?? crypto.randomUUID(),
          requestId = crypto.randomUUID();
        retry.current = {
          fingerprint,
          body: {
            requestId,
            expectedRevision: previous.revision,
            text,
            context: previous.context,
            ...(continuation && !continueStepId ? { parentPlanId: previous.plan?.planId } : {}),
            automatic,
            displayText,
            continueStepId,
            metadata: {
              requestId,
              taskId,
              branchId: task?.branchId ?? taskId,
              expectedTaskRevision: task?.revision ?? INITIAL_TASK_REVISION,
              acceptedSuggestion: automatic,
            },
          },
        };
      }
      setActiveTurnId(retry.current.body.requestId);
      const response = await submitConversationMessage(previous.id, retry.current.body);
      if (!active(version, actor)) return;
      if (response.pendingStatus !== ConversationRequestStatus.PENDING) retry.current = null;
      if (response.pendingStatus === ConversationRequestStatus.COMPLETED) {
        // An offered choice is sent on its own, so text the user is still typing stays.
        saveConversationDraft(previous.id, override === undefined ? "" : previous.draft);
        saveConversationDraft("new", "");
      }
      const restored = await hydrate(response, previous);
      if (!active(version, actor)) return;
      restored.allowAutoReply = response.pendingStatus === ConversationRequestStatus.COMPLETED;
      restored.autoAnsweredFields = automatic
        ? [
            ...new Set([
              ...(previous.autoAnsweredFields ?? []),
              ...(previous.plan?.clarification?.missingFields ?? []),
            ]),
          ]
        : previous.autoAnsweredFields;
      setConversation(restored);
      if (
        response.pendingStatus === ConversationRequestStatus.FAILED ||
        response.pendingStatus === ConversationRequestStatus.UNKNOWN
      )
        setError(t("aiAgent.messageSavedAResponseWasNotPreparedYouCanSend"));
      const plan = response.plan;
      if (plan) {
        rememberAssistantTask(plan.planId);
        if (plan.task) rememberDashboardTask(plan.task.taskId, plan.task.branchId);
        else forgetDashboardTask();
      }
      if (
        plan &&
        response.pendingStatus === ConversationRequestStatus.COMPLETED &&
        plan.actions.length &&
        !planMutates(plan) &&
        plan.planningStatus !== AgentPlanPlanningStatus.NEEDS_INPUT &&
        !plan.execution
      ) {
        setPhase("reading");
        await executeAgentPlan(plan.planId, false, plan.version, plan.payloadDigest);
        const completed = await hydrate(await getConversation(previous.id), restored);
        if (active(version, actor)) setConversation(completed);
      }
      await refreshHistory(version, actor);
    } catch (failure) {
      if (active(version, actor)) {
        setError(
          failure instanceof Error
            ? failure.message
            : t("aiAgent.unableToReceiveAResponseRetryTheMessageWithThe"),
        );
        if (failure instanceof ApiError && failure.status === HttpStatus.CONFLICT) {
          retry.current = null;
          requirementRetry.current = null;
          try {
            const restored = await hydrate(await getConversation(previous.id), previous);
            if (active(version, actor)) setConversation(restored);
          } catch {
            /* Keep original error. */
          }
        }
      }
    } finally {
      if (active(version, actor)) {
        pending.current = false;
        setBusy(false);
        setActiveTurnId(null);
      }
    }
  }
  async function recover() {
    const id = lastAssistantTask(),
      pointer = lastDashboardTask();
    if ((!id && !pointer) || pending.current) return;
    const version = ++generation.current,
      actor = sessionIdentityRevision();
    pending.current = true;
    setPhase("recovering");
    setBusy(true);
    setError(null);
    try {
      const recovered = pointer ? await getDashboardTask(pointer.taskId, pointer.branchId) : null;
      const plan = recovered?.lastReview ?? (id ? await getAgentPlan(id) : null),
        task = recovered?.task ?? plan?.task ?? undefined;
      if (active(version, actor))
        setConversation({
          ...fresh(),
          title: t("aiAgent.restoredTask"),
          plan,
          task,
          ...(plan ? reviewSelection(plan) : {}),
          turns: [
            {
              id: crypto.randomUUID(),
              role: "assistant",
              text: t("aiAgent.savedTaskRestoredMessagesFromBeforeHistoryWasEnabledAre"),
              planId: plan?.planId,
            },
          ],
        });
    } catch (failure) {
      if (active(version, actor))
        setError(failure instanceof Error ? failure.message : t("aiAgent.taskUnavailable"));
    } finally {
      if (active(version, actor)) {
        pending.current = false;
        setBusy(false);
      }
    }
  }
  async function selectReview(index: number) {
    const previous = current.current,
      id = previous.reviewIds?.[index];
    if (!id || pending.current || previous.plan?.execution) return;
    const version = ++generation.current,
      actor = sessionIdentityRevision();
    pending.current = true;
    setPhase("recovering");
    setBusy(true);
    setError(null);
    try {
      const plan = await getAgentPlan(id);
      if (active(version, actor)) {
        if (
          !dashboardReview(plan) ||
          !isOneOf(plan.executionStatus, [
            undefined,
            ReviewedPlanStatus.READY,
            ...(previous.orchestration ? [ReviewedPlanStatus.SUPERSEDED] : []),
          ])
        )
          throw new Error(t("aiAgent.thisVersionIsNoLongerAvailableForEditing"));
        rememberAssistantTask(plan.planId);
        retry.current = null;
        if (plan.task) rememberDashboardTask(plan.task.taskId, plan.task.branchId, plan.planId);
        setConversation({
          ...previous,
          plan,
          task: plan.task ?? undefined,
          retainedPreview: undefined,
          reviewIndex: index,
        });
      }
    } catch (failure) {
      if (active(version, actor))
        setError(failure instanceof Error ? failure.message : t("aiAgent.unableToOpenVersion"));
    } finally {
      if (active(version, actor)) {
        pending.current = false;
        setBusy(false);
      }
    }
  }
  function executed(execution: ExecutePlanResponse) {
    setConversation((value) =>
      value.plan?.planId === execution.planId
        ? { ...value, plan: { ...value.plan, execution, executionStatus: execution.status } }
        : value,
    );
    void reload();
  }
  async function control(action: ControlAction, stepId: string | null = null) {
    const previous = current.current,
      plan = previous.orchestration;
    if (!plan || (pending.current && action !== ControlAction.CANCEL)) return;
    const version = ++generation.current,
      actor = sessionIdentityRevision();
    pending.current = true;
    setBusy(true);
    setError(null);
    retry.current = null;
    try {
      await controlOrchestration(plan, action, stepId);
      if (!active(version, actor)) return;
      const restored = await hydrate(await getConversation(previous.id), previous);
      if (active(version, actor)) setConversation(restored);
    } catch (failure) {
      if (!active(version, actor)) return;
      if (
        failure instanceof ApiError &&
        isOneOf(failure.status, [NETWORK_FAILURE_STATUS, HttpStatus.CONFLICT])
      ) {
        try {
          const restored = await hydrate(await getConversation(previous.id), previous);
          if (!active(version, actor)) return;
          setConversation(restored);
          setError(
            failure.status === HttpStatus.CONFLICT
              ? t("aiAgent.planStatusUpdatedCheckItBeforeTheNextAction")
              : t("aiAgent.commandResponseNotReceivedCheckTheRefreshedPlanStatus"),
          );
          return;
        } catch {
          // Keep the original command error if current state is also unavailable.
        }
      }
      if (active(version, actor))
        setError(
          failure instanceof Error ? failure.message : t("aiAgent.unableToChangePlanStatus"),
        );
    } finally {
      if (active(version, actor)) {
        pending.current = false;
        setBusy(false);
        setActiveTurnId(null);
      }
    }
  }
  async function moreHistory() {
    const version = generation.current,
      actor = sessionIdentityRevision();
    if (historyCursor && !pending.current)
      try {
        await refreshHistory(version, actor, historyCursor);
      } catch (failure) {
        if (active(version, actor))
          setError(failure instanceof Error ? failure.message : t("aiAgent.historyUnavailable"));
      }
  }
  const ids = conversation.reviewIds ?? [],
    selected = conversation.reviewIndex ?? ids.length - REVIEW_INDEX_STEP,
    reviewing = ids[selected] === conversation.plan?.planId;
  return {
    conversation,
    history,
    busy,
    phase,
    activeTurnId,
    error,
    draftSaved,
    patch,
    send,
    choose: (choice: QuestionChoice) =>
      send(choice.label, false, undefined, undefined, choice),
    recover,
    reload,
    newConversation,
    select,
    executed,
    selectReview,
    control,
    moreHistory,
    hasMoreHistory: !!historyCursor,
    undoIndex: reviewing ? selected - REVIEW_INDEX_STEP : selected,
    redoIndex:
      reviewing && selected + REVIEW_INDEX_STEP < ids.length
        ? selected + REVIEW_INDEX_STEP
        : NO_REVIEW_INDEX,
    canRecover: Boolean(lastAssistantTask() || lastDashboardTask()),
  };
}
