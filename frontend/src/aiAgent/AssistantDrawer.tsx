import { DeviceStatus, listDevices, type Device } from "../devices/devicesApi";
import { AssistantContextPicker } from "./AssistantContextPicker";
import { AssistantHistoryMenu, AssistantLayoutMenu } from "./AssistantWindowMenus";
import { isOneOf } from "../shared/valueMembership";
import { startedPlanStatuses } from "./planPolicy";
import { DashboardTaskSummaryStatus, ConversationResourceStatus } from "./aiAgentApi";
import { ConversationRequestStatus } from "./conversationProtocol";
import { UsageAllowance } from "../shared/UsageAllowance";
import { t as translate, t } from "../i18n";
import { Trans, useTranslation } from "react-i18next";
import { AssistantReviewHistory } from "./AssistantReviewHistory";
import { AssistantPlanProgress } from "./AssistantPlanProgress";
import { AssistantQuestionChoices } from "./AssistantQuestionChoices";
import { PlanStatus } from "./assistantStates";
import { AssistantConsultations } from "./AssistantConsultations";
import { AssistantTurnTrace, AssistantTraceProgress } from "./AssistantTurnTrace";
import { DashboardCreationPreview } from "./DashboardCreationPreview";
import {
  ArrowUp,
  ChevronDown,
  Minus,
  PanelRight,
  Plus,
  Sparkles,
  SquarePen,
  X,
} from "lucide-react";
import { useEffect, useRef, useState, useEffectEvent } from "react";
import { useLocation } from "react-router-dom";
import { PlanReview } from "./PlanReview";
import { useAssistantConversation } from "./useAssistantConversation";
import { assistantDefaultReply } from "./assistantDefaultReply";
import { useAssistantAutoReply } from "./useAssistantAutoReply";
import {
  readAssistantWindow,
  saveAssistantWindow,
  AssistantWindowMode,
  AssistantWindowPosition,
} from "./assistantWindowState";
import "./assistant.css";
import { buildAssistantContext } from "./assistantContext";
import { useTriggeredEffect } from "../components/useTriggeredEffect";

const AssistantMenu = { LAYOUT: "layout", HISTORY: "history", CONTEXT: "context" } as const;
type AssistantMenu = (typeof AssistantMenu)[keyof typeof AssistantMenu];

const suggestions = () => [
  t("aiAgent.whichDevicesNeedAttention"),
  t("aiAgent.explainTheLatestRuleTrigger"),
  t("aiAgent.createAPersonalDashboardForADevice"),
];
export function AssistantDrawer() {
  const { t } = useTranslation();
  const location = useLocation();
  const [open, setOpen] = useState(location.pathname === "/ai-agent");
  const [preferences, setPreferences] = useState(readAssistantWindow);
  const [menu, setMenu] = useState<AssistantMenu | null>(null);
  const [devices, setDevices] = useState<Device[]>([]),
    [deviceError, setDeviceError] = useState<string | null>(null);
  const [executing, setExecuting] = useState(false);
  const assistant = useAssistantConversation(),
    { conversation, busy } = assistant;
  const locked =
    busy || executing || conversation.pendingStatus === ConversationRequestStatus.PENDING;
  const repeatsDefault = conversation.plan?.clarification?.missingFields.some((field) =>
    conversation.autoAnsweredFields?.includes(field),
  );
  const defaultReply =
    !conversation.allowAutoReply ||
    repeatsDefault ||
    conversation.task?.status === DashboardTaskSummaryStatus.FAILED ||
    conversation.task?.status === ConversationRequestStatus.PENDING
      ? null
      : assistantDefaultReply(conversation.plan);
  const autoReply = useAssistantAutoReply(
    conversation.plan?.planId,
    defaultReply,
    locked,
    (message) => {
      if (!conversation.draft.trim()) void assistant.send(message, true, defaultReply?.label);
    },
  );
  const container = useRef<HTMLElement>(null),
    input = useRef<HTMLTextAreaElement>(null);
  const content = useRef<HTMLDivElement>(null);
  const launcher = useRef<HTMLButtonElement>(null),
    wasOpen = useRef(open);
  const headingId = "assistant-window-title";
  useEffect(() => {
    const show = () => setOpen(true);
    window.addEventListener("voltcanary:open-assistant", show);
    return () => window.removeEventListener("voltcanary:open-assistant", show);
  }, []);
  const startConversation = useEffectEvent(assistant.newConversation);
  useEffect(() => {
    if (location.pathname !== "/ai-agent") return;
    setOpen(true);
    const { searchParams, deviceId } = buildAssistantContext(location.pathname, location.search);
    if (searchParams.workflow === "dashboard" && deviceId)
      startConversation(
        { deviceId },
        translate("aiAgent.createAPersonalDashboardForTheSelectedDeviceSuggestA"),
      );
    if (searchParams.workflow === "source-mapping" && searchParams.sourceBinding)
      startConversation(
        { sourceBinding: searchParams.sourceBinding },
        translate("aiAgent.prepareAMappingOfTheSelectedSourceToABoolean"),
      );
  }, [location.pathname, location.search]);
  useEffect(() => {
    if (open) input.current?.focus();
    else if (wasOpen.current) launcher.current?.focus();
    wasOpen.current = open;
  }, [open]);
  useTriggeredEffect([conversation.turns.length], [], () => {
    if (content.current) content.current.scrollTop = content.current.scrollHeight;
  });
  useEffect(() => {
    if (!open) return;
    const escape = (event: KeyboardEvent) => {
      if (
        event.key !== "Escape" ||
        event.defaultPrevented ||
        document.querySelector("dialog[open]")
      )
        return;
      if (menu) setMenu(null);
      else setOpen(false);
    };
    document.addEventListener("keydown", escape);
    return () => document.removeEventListener("keydown", escape);
  }, [open, menu]);
  useEffect(() => {
    if (!menu) return;
    const outside = (event: PointerEvent) => {
      if (!container.current?.contains(event.target as Node)) setMenu(null);
    };
    document.addEventListener("pointerdown", outside);
    return () => document.removeEventListener("pointerdown", outside);
  }, [menu]);
  useEffect(() => {
    if (menu !== AssistantMenu.CONTEXT) return;
    const controller = new AbortController();
    setDeviceError(null);
    void listDevices({ status: DeviceStatus.ACTIVE, limit: 100 }, controller.signal)
      .then(setDevices)
      .catch((error) => {
        if (!controller.signal.aborted)
          setDeviceError(
            error instanceof Error ? error.message : translate("aiAgent.deviceListUnavailable"),
          );
      });
    return () => controller.abort();
  }, [menu]);
  function presentation(
    mode: AssistantWindowMode,
    position: AssistantWindowPosition = preferences.position,
  ) {
    const next = {
      mode,
      position:
        mode === AssistantWindowMode.SIDEBAR && position === AssistantWindowPosition.CENTER
          ? AssistantWindowPosition.RIGHT
          : position,
    };
    setPreferences(next);
    saveAssistantWindow(next);
  }
  return (
    <>
      <button
        ref={launcher}
        className="assistant-button"
        type="button"
        aria-label={t("aiAgent.ai")}
        onClick={() => setOpen(true)}
        hidden={open}
      >
        <Sparkles size={21} aria-hidden="true" />
        <span className="sr-only">{t("aiAgent.openAssistant")}</span>
      </button>
      <section
        ref={container}
        hidden={!open}
        role="dialog"
        aria-modal="false"
        aria-labelledby={headingId}
        className={`assistant-window assistant-window-${preferences.mode} assistant-position-${preferences.position}`}
      >
        <header className="assistant-window-header">
          <div className="assistant-window-title">
            <Sparkles size={18} aria-hidden="true" />
            <button
              type="button"
              id={headingId}
              aria-label={t("aiAgent.conversationHistory")}
              onClick={() => setMenu(menu === AssistantMenu.HISTORY ? null : AssistantMenu.HISTORY)}
              aria-expanded={menu === AssistantMenu.HISTORY}
            >
              <span>{conversation.title}</span>
              <ChevronDown size={14} />
            </button>
          </div>
          <div className="assistant-window-tools">
            <button
              type="button"
              className="ghost-button"
              disabled={locked}
              aria-label={t("aiAgent.newConversation")}
              title={t("aiAgent.newConversation")}
              onClick={() => {
                assistant.newConversation();
                setMenu(null);
              }}
            >
              <SquarePen size={17} />
            </button>
            <button
              type="button"
              className="ghost-button"
              aria-label={t("aiAgent.viewAndPosition")}
              aria-expanded={menu === AssistantMenu.LAYOUT}
              title={t("aiAgent.viewAndPosition")}
              onClick={() => setMenu(menu === AssistantMenu.LAYOUT ? null : AssistantMenu.LAYOUT)}
            >
              <PanelRight size={17} />
            </button>
            <button
              type="button"
              className="ghost-button"
              aria-label={t("aiAgent.minimizeAssistant")}
              title={t("aiAgent.minimizeAssistant")}
              onClick={() => {
                setOpen(false);
                setMenu(null);
              }}
            >
              <Minus size={18} />
            </button>
          </div>
          {menu === AssistantMenu.LAYOUT ? (
            <AssistantLayoutMenu
              preferences={preferences}
              onChange={presentation}
              onClose={() => setMenu(null)}
            />
          ) : null}
          {menu === AssistantMenu.HISTORY ? (
            <AssistantHistoryMenu
              assistant={assistant}
              selectionDisabled={busy || executing}
              locked={locked}
              onClose={() => setMenu(null)}
            />
          ) : null}
        </header>
        <div ref={content} className="assistant-window-content">
          <UsageAllowance />
          {!conversation.turns.length ? (
            <div className="assistant-welcome">
              <span className="assistant-welcome-mark">
                <Sparkles size={25} />
              </span>
              <h2>{t("aiAgent.howCanIHelp")}</h2>
              <div>
                {suggestions().map((prompt) => (
                  <button
                    type="button"
                    key={prompt}
                    onClick={() => {
                      assistant.patch({ draft: prompt });
                      input.current?.focus();
                    }}
                  >
                    {prompt}
                  </button>
                ))}
              </div>
            </div>
          ) : (
            <div className="assistant-conversation" aria-label={t("aiAgent.assistantConversation")}>
              {conversation.turns.map((turn, index) => (
                <div key={turn.id} className={`assistant-turn assistant-turn-${turn.role}`}>
                  {turn.role === "assistant" ? (
                    <div className="assistant-answer-label">
                      <Sparkles size={14} /> {t("aiAgent.voltcanary")}
                    </div>
                  ) : null}
                  {turn.automatic ? (
                    <small className="assistant-auto-label">
                      {t("aiAgent.automaticallySelectedAfterOneMinute")}
                    </small>
                  ) : null}
                  <p>{turn.text}</p>
                  {turn.redacted ? <small>{t("aiAgent.secretValuesHidden")}</small> : null}
                  {turn.role === "user" && turn.turnId && conversation.saved ? (
                    <AssistantTurnTrace
                      conversationId={conversation.id}
                      turnId={turn.turnId}
                      pending={conversation.pendingStatus === ConversationRequestStatus.PENDING}
                    />
                  ) : null}
                  {turn.role === "assistant" &&
                  index === conversation.turns.length - 1 &&
                  conversation.plan &&
                  conversation.resourceStatus !== ConversationResourceStatus.UNAVAILABLE ? (
                    <>
                      <AssistantReviewHistory
                        ids={conversation.reviewIds ?? []}
                        index={conversation.reviewIndex ?? 0}
                        undoIndex={assistant.undoIndex}
                        redoIndex={assistant.redoIndex}
                        disabled={
                          locked ||
                          !!conversation.plan.execution ||
                          isOneOf(conversation.plan.executionStatus, startedPlanStatuses)
                        }
                        onSelect={(index) => {
                          autoReply.cancel();
                          void assistant.selectReview(index);
                        }}
                      />
                      <PlanReview
                        key={conversation.plan.planId}
                        plan={conversation.plan}
                        conversational
                        clarifying={busy || Boolean(conversation.draft.trim())}
                        onBusyChange={setExecuting}
                        onExecution={assistant.executed}
                        onOpen={() => setOpen(false)}
                      />
                    </>
                  ) : null}
                </div>
              ))}
            </div>
          )}
          {conversation.retainedPreview?.actions[0] ? (
            <section aria-label={t("aiAgent.previousPreview")}>
              <p role="status">
                {t("aiAgent.lastPreparedVersionNewChangesHaveNotBeenExecutedYet")}
              </p>
              <DashboardCreationPreview action={conversation.retainedPreview.actions[0]} />
            </section>
          ) : null}
          {conversation.orchestration && conversation.resourceStatus !== "UNAVAILABLE" ? (
            <AssistantQuestionChoices
              plan={conversation.orchestration}
              disabled={locked}
              onChoose={(choice) => {
                autoReply.cancel();
                void assistant.choose(choice);
              }}
            />
          ) : null}
          {conversation.orchestration ? (
            <AssistantPlanProgress
              plan={conversation.orchestration}
              requestId={conversation.turns[conversation.turns.length - 1]?.requestId}
              busy={locked}
              onControl={(action, step) => void assistant.control(action, step)}
              onContinue={(step) =>
                void assistant.send(
                  t("aiAgent.continuePreparingTheSelectedStep"),
                  false,
                  undefined,
                  step,
                )
              }
            />
          ) : null}
          {open &&
          conversation.orchestration &&
          conversation.orchestration.status !== PlanStatus.EXPIRED ? (
            <AssistantConsultations
              key={conversation.orchestration.planId}
              planId={conversation.orchestration.planId}
              revision={conversation.orchestration.revision}
            />
          ) : null}
          {assistant.error ? (
            <p className="error-message" role="alert">
              {assistant.error}
            </p>
          ) : null}
          {conversation.saved || assistant.error ? (
            <button
              type="button"
              className="ghost-button"
              disabled={busy || executing}
              onClick={() => void assistant.reload()}
            >
              {conversation.saved
                ? t("aiAgent.refreshConversation")
                : t("aiAgent.retryLoadingHistory")}
            </button>
          ) : null}
          {conversation.pendingStatus === ConversationRequestStatus.PENDING ? (
            <p role="status">{t("aiAgent.messageSavedWaitingForTheRequestToFinish")}</p>
          ) : null}
          {conversation.resourceStatus === ConversationResourceStatus.UNAVAILABLE ||
          conversation.resourceStatus === ConversationResourceStatus.EXPIRED ? (
            <p role="status">{t("aiAgent.theLinkedTaskIsUnavailableOrExpiredHistoryHasBeen")}</p>
          ) : null}
          {!assistant.draftSaved && conversation.draft ? (
            <p role="status">{t("aiAgent.theDraftIsAvailableOnlyInThisWindowLocalStorage")}</p>
          ) : null}
        </div>
        {busy ? (
          <AssistantTraceProgress
            conversationId={conversation.id}
            turnId={assistant.activeTurnId}
            phase={assistant.phase}
          />
        ) : null}
        {autoReply.visible && defaultReply ? (
          <div className="assistant-auto-reply">
            <span>
              <Trans
                i18nKey="aiAgent.ifYouDoNotStartAnsweringInSI"
                values={{ value0: autoReply.remaining, value1: defaultReply.label }}
                components={{ part0: <strong /> }}
              />
            </span>
            <button type="button" onClick={autoReply.cancel}>
              {t("aiAgent.iWillAnswerMyself")}
            </button>
          </div>
        ) : null}
        {menu === AssistantMenu.CONTEXT ? (
          <AssistantContextPicker
            started={conversation.turns.length > 0}
            devices={devices}
            error={deviceError}
            onSelect={(context) => {
              assistant.patch({ context });
              setMenu(null);
            }}
          />
        ) : null}
        <form
          className="assistant-window-compose"
          data-navigation-persistent="true"
          onSubmit={(event) => {
            event.preventDefault();
            void assistant.send();
          }}
        >
          {typeof conversation.context.deviceId === "string" ? (
            <span className="assistant-context-chip">
              {devices.find((device) => device.id === conversation.context.deviceId)?.name ??
                t("aiAgent.deviceSelected")}
              {!conversation.turns.length ? (
                <button
                  type="button"
                  aria-label={t("aiAgent.removeDeviceFromContext")}
                  onClick={() => assistant.patch({ context: {} })}
                >
                  <X size={12} />
                </button>
              ) : null}
            </span>
          ) : null}
          <textarea
            ref={input}
            aria-label={t("aiAgent.messageToAssistant")}
            value={conversation.draft}
            onCompositionStart={autoReply.cancel}
            onChange={(event) => {
              autoReply.cancel();
              assistant.patch({ draft: event.target.value });
            }}
            maxLength={2000}
            rows={2}
            placeholder={
              conversation.plan
                ? t("aiAgent.whatWouldYouLikeToClarifyOrChangeInThe")
                : t("aiAgent.askAQuestionOrDescribeATask")
            }
            disabled={locked}
          />
          <div className="assistant-compose-actions">
            <button
              type="button"
              className="ghost-button"
              disabled={locked || conversation.turns.length > 0}
              onClick={() => setMenu(menu === AssistantMenu.CONTEXT ? null : AssistantMenu.CONTEXT)}
            >
              <Plus size={16} /> {t("aiAgent.addContext")}
            </button>
            <button
              type="submit"
              className="primary-button"
              aria-label={t("aiAgent.sendMessage")}
              disabled={locked || !conversation.draft.trim()}
            >
              <ArrowUp size={17} />
            </button>
          </div>
        </form>
      </section>
    </>
  );
}
