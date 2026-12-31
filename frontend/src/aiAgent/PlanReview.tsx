import { isOneOf } from "../shared/valueMembership";
import {
  AgentTool,
  DeviceSetupState,
  ActionSetupStatus,
  TransportFeedProvider,
} from "./agentToolContract";
import { useTriggeredEffect } from "../components/useTriggeredEffect";
import { ReviewedPlanStatus, ActionExecutionStatus, AgentPlanPlanningStatus } from "./aiAgentApi";
import { DashboardTaskSummaryStatus } from "./aiAgentApi";
import i18n from "../i18n";
import { Trans, useTranslation } from "react-i18next";
import { useEffect, useRef, useState, useSyncExternalStore } from "react";
import { Link } from "react-router-dom";
import { useActionConfirmation } from "../components/useActionConfirmation";
import { sessionIdentityRevision, subscribeSession } from "../api/client";
import { AgentPlan, ExecutePlanResponse, executeAgentPlan, getAgentPlan } from "./aiAgentApi";
import { redactAssistantDetails } from "./assistantContext";
import { DashboardCreationPreview } from "./DashboardCreationPreview";
import { PlanClarificationForm } from "./PlanClarificationForm";
import { DeviceSetupResult } from "./DeviceSetupResult";
import { SOURCE_SETUP_TEXT, isDeviceGroup, isSourceSetupStatus } from "./deviceGroup";
import { NativeTableCreationPreview, nativeTableDefinition } from "./NativeTableCreationPreview";
import { SourceMappingPreview, sourceMappingExample } from "./SourceMappingPreview";
import { VehicleMonitoringPreview, monitoringReview } from "./VehicleMonitoringPreview";
import { planMutates, startedPlanStatuses } from "./planPolicy";

const dashboardTools = [AgentTool.CREATE_DASHBOARD, AgentTool.UPDATE_DASHBOARD_DRAFT] as const;
/** Creation and update commands whose uncertain result can be checked again without a second write. */
const reconcilableTools = [
  AgentTool.UPDATE_VEHICLE_MONITORING,
  AgentTool.CREATE_DEVICE,
  AgentTool.CREATE_NATIVE_TABLE,
  ...dashboardTools,
  AgentTool.APPLY_SOURCE_MAPPING,
] as const;
const recordedStatuses = [ReviewedPlanStatus.FAILED, ...startedPlanStatuses];

export function PlanReview({
  plan,
  onOpen,
  onClarify,
  clarifying = false,
  onClarificationDirty,
  conversational = false,
  onBusyChange,
  onExecution,
}: {
  plan: AgentPlan;
  onOpen?: () => void;
  onClarify?: (answer: string) => Promise<boolean>;
  clarifying?: boolean;
  onClarificationDirty?: (dirty: boolean) => void;
  conversational?: boolean;
  onBusyChange?: (busy: boolean) => void;
  onExecution?: (execution: ExecutePlanResponse) => void;
}) {
  const { t } = useTranslation();
  const confirmation = useActionConfirmation();
  const identity = useSyncExternalStore(
    subscribeSession,
    sessionIdentityRevision,
    sessionIdentityRevision,
  );
  const originalIdentity = useRef(identity);
  const fingerprint = JSON.stringify([
    plan.planId,
    plan.version,
    plan.payloadDigest,
    plan.task?.branchId,
    plan.task?.revision,
    plan.task?.status,
    identity,
  ]);
  const current = useRef(fingerprint);
  current.current = fingerprint;
  const [execution, setExecution] = useState<ExecutePlanResponse | null>(plan.execution ?? null);
  const [taskStatus, setTaskStatus] = useState(plan.executionStatus);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const pending = useRef(false);
  const mutating = planMutates(plan);
  const dashboardCreation =
    plan.actions.length === 1 && isOneOf(plan.actions[0].tool, dashboardTools);
  const nativeCreation =
    plan.actions.length === 1 && plan.actions[0].tool === AgentTool.CREATE_NATIVE_TABLE;
  const monitoring =
    plan.actions.length === 1 && plan.actions[0].tool === AgentTool.UPDATE_VEHICLE_MONITORING;
  const nativePreviewReady = plan.actions.every((action) => {
    if (action.tool === AgentTool.UPDATE_VEHICLE_MONITORING)
      return monitoringReview(action) !== null;
    if (action.tool === AgentTool.CREATE_NATIVE_TABLE)
      return nativeTableDefinition(action) !== null;
    if (action.tool === AgentTool.APPLY_SOURCE_MAPPING)
      return sourceMappingExample(action) !== null;
    return true;
  });
  const needsInput =
    plan.planningStatus === AgentPlanPlanningStatus.NEEDS_INPUT ||
    plan.actions.length === 0 ||
    Boolean(plan.task && plan.task.status !== DashboardTaskSummaryStatus.READY);
  const expired =
    taskStatus === ReviewedPlanStatus.EXPIRED ||
    Boolean(plan.expiresAt && Date.parse(plan.expiresAt) <= Date.now());
  const recorded =
    (execution?.planId === plan.planId && execution.status !== ReviewedPlanStatus.READY) ||
    isOneOf(taskStatus, recordedStatuses);
  const deviceGroup = isDeviceGroup(plan.actions);
  const canReconcile =
    (execution?.status ?? taskStatus) === ReviewedPlanStatus.UNKNOWN &&
    plan.actions.length === 1 &&
    !deviceGroup &&
    (isOneOf(plan.actions[0].tool, reconcilableTools) ||
      (plan.actions[0].tool === AgentTool.CREATE_DATA_SOURCE &&
        plan.actions[0].parameters.provider === TransportFeedProvider.HSL_HFP));

  // The same reviewed plan can arrive again with a newer recorded execution.
  useTriggeredEffect([fingerprint], [plan.execution, plan.executionStatus], () => {
    setExecution(plan.execution ?? null);
    setTaskStatus(plan.executionStatus);
  });
  useTriggeredEffect([fingerprint], [], () => setError(null));
  useEffect(() => {
    current.current = fingerprint;
    return () => {
      current.current = "unmounted";
    };
  }, [fingerprint]);
  useEffect(() => {
    onBusyChange?.(busy);
    return () => onBusyChange?.(false);
  }, [busy, onBusyChange]);

  async function execute(reconcile = false) {
    if (
      pending.current ||
      busy ||
      clarifying ||
      !nativePreviewReady ||
      (recorded && !(reconcile && canReconcile)) ||
      needsInput ||
      (expired && !(reconcile && canReconcile && (nativeCreation || monitoring)))
    )
      return;
    const reviewed = current.current;
    pending.current = true;
    try {
      if (
        mutating &&
        !(reconcile && (nativeCreation || monitoring) && expired) &&
        !(conversational && dashboardCreation) &&
        (await confirmation.confirm({
          title: t("aiAgent.confirmAndExecutePlan"),
          object: plan.summary,
          impact: plan.actions
            .map((action, index) => `${index + 1}. ${action.title}: ${action.description}`)
            .join("\n"),
          dependencies: t("aiAgent.onlyTheReviewedVersionIsExecutedCurrentDomainAccess"),
        })) === null
      )
        return;
      if (current.current !== reviewed || originalIdentity.current !== sessionIdentityRevision())
        return;
      setBusy(true);
      setError(null);
      const result = await executeAgentPlan(
        plan.planId,
        mutating,
        plan.version,
        plan.payloadDigest,
      );
      if (current.current === reviewed) {
        setExecution(result);
        onExecution?.(result);
      }
    } catch (failure) {
      if (current.current === reviewed)
        setError(failure instanceof Error ? failure.message : t("aiAgent.planExecutionFailed"));
    } finally {
      pending.current = false;
      if (current.current === reviewed) setBusy(false);
    }
  }

  async function refreshStatus() {
    if (pending.current) return;
    const reviewed = current.current;
    pending.current = true;
    setBusy(true);
    setError(null);
    try {
      const status = await getAgentPlan(plan.planId);
      if (current.current === reviewed) {
        setTaskStatus(status.executionStatus);
        setExecution(status.execution ?? null);
        if (status.execution) onExecution?.(status.execution);
      }
    } catch (failure) {
      if (current.current === reviewed)
        setError(failure instanceof Error ? failure.message : t("aiAgent.taskStatusUnavailable"));
    } finally {
      pending.current = false;
      if (current.current === reviewed) setBusy(false);
    }
  }

  if (identity !== originalIdentity.current)
    return <p role="alert">{t("aiAgent.sessionChangedPrepareTheTaskAgain")}</p>;
  return (
    <section className={`panel form-stack${conversational ? " assistant-review" : ""}`}>
      {confirmation.dialog}
      <h2>{plan.summary}</h2>
      {!needsInput && (!conversational || deviceGroup) ? (
        <p className={deviceGroup ? "assistant-review-lines" : undefined}>{plan.explanation}</p>
      ) : null}
      {needsInput ? (
        <div role="status">
          {(plan.task &&
          plan.task.status !== DashboardTaskSummaryStatus.READY &&
          plan.actions.length
            ? [t("aiAgent.showingTheLastPreparedVersionPendingChangesHaveNotBeen")]
            : plan.questions?.length
              ? plan.questions
              : [plan.explanation || t("aiAgent.specifyTheActionAndRequiredParameters")]
          )
            .filter((question) => !conversational || question !== plan.explanation)
            .map((question) => (
              <p key={question}>{question}</p>
            ))}
        </div>
      ) : !conversational ? (
        <p>
          {mutating
            ? t("aiAgent.thisPlanChangesObjectsReviewEachStepBeforeExecution")
            : t("aiAgent.readOnlyPlan")}
        </p>
      ) : null}
      {expired ? (
        <p role="status">
          {nativeCreation && canReconcile
            ? t("aiAgent.reviewExpiredInspectTheSavedReceiptToRecoverTheExisting")
            : t("aiAgent.planExpiredPrepareAndReviewANewTask")}
        </p>
      ) : null}
      {plan.actions.map((action, index) => (
        <article className="registry-row" key={action.id}>
          <div>
            {!(conversational && (dashboardCreation || nativeCreation)) ? (
              <strong>
                {index + 1}. {action.title}
              </strong>
            ) : null}
            {isOneOf(action.tool, dashboardTools) ? (
              <DashboardCreationPreview action={action} compact={conversational} />
            ) : action.tool === AgentTool.CREATE_NATIVE_TABLE ? (
              <NativeTableCreationPreview action={action} />
            ) : (
              <p className="assistant-review-lines">{action.description}</p>
            )}
            {action.tool === AgentTool.UPDATE_VEHICLE_MONITORING ? (
              <VehicleMonitoringPreview action={action} />
            ) : null}
            {action.tool === AgentTool.APPLY_SOURCE_MAPPING ? (
              <SourceMappingPreview action={action} />
            ) : null}
            {!conversational ? (
              <small>
                {action.requiresConfirmation
                  ? t("aiAgent.changesRequireReview")
                  : t("aiAgent.readOnlyAction")}
              </small>
            ) : null}
            {!conversational ? (
              <details>
                <summary>{t("aiAgent.technicalParameters")}</summary>
                <pre>{JSON.stringify(redactAssistantDetails(action.parameters), null, 2)}</pre>
              </details>
            ) : null}
          </div>
        </article>
      ))}
      {onClarify &&
      plan.planningStatus !== AgentPlanPlanningStatus.FAILED &&
      !recorded &&
      !expired ? (
        <PlanClarificationForm
          required={needsInput}
          busy={busy || clarifying}
          onSubmit={onClarify}
          onDirtyChange={onClarificationDirty}
        />
      ) : null}
      {!(conversational && (needsInput || recorded)) ? (
        <button
          className="primary-button"
          type="button"
          disabled={busy || clarifying || !nativePreviewReady || recorded || needsInput || expired}
          onClick={() => void execute()}
        >
          {busy
            ? t("aiAgent.executing")
            : recorded
              ? t("aiAgent.executionRecorded")
              : needsInput
                ? t("aiAgent.clarificationRequired")
                : conversational && nativeCreation
                  ? t("aiAgent.createThisTable")
                  : conversational && dashboardCreation
                    ? plan.actions[0].tool === AgentTool.UPDATE_DASHBOARD_DRAFT
                      ? t("aiAgent.updateThisDashboard")
                      : t("aiAgent.createThisDashboard")
                    : mutating
                      ? t("aiAgent.reviewAndExecute")
                      : t("aiAgent.runReadOnly")}
        </button>
      ) : null}
      {plan.version !== undefined && (!conversational || recorded) ? (
        <button type="button" disabled={busy || clarifying} onClick={() => void refreshStatus()}>
          {conversational ? t("aiAgent.checkTaskStatus") : t("aiAgent.checkTaskStatus")}
        </button>
      ) : null}
      {canReconcile ? (
        <button
          type="button"
          disabled={busy || !nativePreviewReady || (expired && !nativeCreation && !monitoring)}
          onClick={() => void execute(true)}
        >
          {plan.actions[0].tool === AgentTool.APPLY_SOURCE_MAPPING
            ? t("aiAgent.checkMappingReceipt")
            : monitoring
              ? t("aiAgent.inspectMonitoringReceipt")
              : expired && nativeCreation
                ? t("aiAgent.inspectSavedTableReceipt")
                : t("aiAgent.reconcileCreation")}
        </button>
      ) : null}
      {error ? (
        <p className="error-message" role="alert">
          {error}
        </p>
      ) : null}
      {execution ? (
        <section aria-label={t("aiAgent.planExecution")}>
          <h3>
            <Trans i18nKey="aiAgent.result2" values={{ value0: execution.status }} />
          </h3>
          {execution.status === ReviewedPlanStatus.UNKNOWN ? (
            <p>{t("aiAgent.theResponseIsUncertainCheckTaskStatusBeforeAnyFurther")}</p>
          ) : null}
          {execution.actions.map((action) => (
            <article className="registry-row" key={action.actionId}>
              <div>
                <strong>
                  {plan.actions.find((step) => step.id === action.actionId)?.title ?? action.tool} ·{" "}
                  {action.status}
                </strong>
                {typeof action.result?.summary === "string" && !conversational ? (
                  <p className="assistant-result-text">{action.result.summary}</p>
                ) : null}
                {action.error ? <p>{action.error}</p> : null}
                {action.result?.setupStatus === ActionSetupStatus.SOURCE_NOT_CONNECTED ? (
                  <p>{t("aiAgent.deviceCreatedADataSourceHasNotBeenConnectedYet")}</p>
                ) : null}
                {isSourceSetupStatus(action.result?.setupStatus) ? (
                  <p>{t(SOURCE_SETUP_TEXT[action.result.setupStatus])}</p>
                ) : null}
                {typeof action.result?.deviceId === "string" &&
                ["WAITING_FOR_DATA", DeviceSetupState.TELEMETRY_READY].includes(
                  String(action.result?.setupStatus),
                ) ? (
                  <DeviceSetupResult
                    key={action.result.deviceId}
                    deviceId={action.result.deviceId}
                    initialStatus={String(action.result.setupStatus)}
                  />
                ) : null}
                {action.result?.setupStatus === ActionSetupStatus.PRIVATE_DRAFT ? (
                  <p>{t("aiAgent.privateDraftSavedCheckTheDataInTheStandardEditor")}</p>
                ) : null}
                {typeof action.result?.route === "string" &&
                action.result.route.startsWith("/") &&
                !action.result.route.startsWith("//") ? (
                  <Link to={action.result.route} onClick={onOpen}>
                    {t("aiAgent.openResult")}
                  </Link>
                ) : null}
                {action.status === ActionExecutionStatus.SUCCESS &&
                action.tool === AgentTool.CREATE_DEVICE &&
                typeof action.result?.deviceId === "string" &&
                /^[0-9a-f-]{36}$/i.test(action.result.deviceId) ? (
                  <p>
                    <Link
                      to={`/ai-agent?deviceId=${encodeURIComponent(action.result.deviceId)}&workflow=dashboard`}
                      onClick={onOpen}
                    >
                      {t("aiAgent.prepareASeparateDashboard")}
                    </Link>
                  </p>
                ) : null}
              </div>
            </article>
          ))}
        </section>
      ) : null}
      <details>
        <summary>
          {conversational ? t("aiAgent.taskDetails") : t("aiAgent.advancedDiagnostics")}
        </summary>
        {plan.safetyNotes.map((note) => (
          <p key={note}>{note}</p>
        ))}
        {conversational
          ? plan.actions.map((action) => (
              <details key={action.id}>
                <summary>{action.title}</summary>
                <pre>{JSON.stringify(redactAssistantDetails(action.parameters), null, 2)}</pre>
              </details>
            ))
          : null}
        <p>
          <Trans
            i18nKey="aiAgent.providerFallback"
            values={{
              value0: plan.providerName ?? plan.providerType ?? t("aiAgent.unavailable"),
              value1:
                plan.fallbackUsed === undefined
                  ? t("aiAgent.unknown")
                  : plan.fallbackUsed
                    ? t("aiAgent.used")
                    : t("aiAgent.notUsed"),
            }}
          />
        </p>
        {plan.version !== undefined ? (
          <p>
            <Trans
              i18nKey="aiAgent.versionExpires"
              values={{
                value0: plan.version,
                value1: plan.expiresAt
                  ? new Date(plan.expiresAt).toLocaleString(i18n.resolvedLanguage)
                  : t("aiAgent.unknown"),
              }}
            />
          </p>
        ) : null}
      </details>
    </section>
  );
}
