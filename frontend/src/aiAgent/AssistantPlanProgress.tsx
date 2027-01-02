import {
  PlanStatus,
  StepStatus,
  terminalPlanStatuses,
  undispatchedStepStatuses,
  ControlAction,
} from "./assistantStates";
import { AssistantRefinementOutcome } from "./AssistantRefinementOutcome";
import { DEVICE_GROUP_INTENT } from "./deviceGroup";
import type { MessageKey } from "../i18n";
import { useTranslation } from "react-i18next";
import { Link } from "react-router-dom";
import type { OrchestrationProgress } from "./conversationApi";

const labels: Record<StepStatus, MessageKey> = {
  READY: "aiAgent.readyForPreparation",
  BLOCKED: "aiAgent.waitingForThePreviousStep",
  PREPARING: "aiAgent.preparing",
  WAITING_INPUT: "aiAgent.answerRequired",
  WAITING_CONFIRMATION: "aiAgent.waitingForConfirmation",
  WAITING_DATA: "aiAgent.waitingForData",
  EXECUTING: "aiAgent.running",
  SUCCEEDED: "aiAgent.succeeded",
  FAILED: "aiAgent.failed",
  UNKNOWN: "aiAgent.checkingOutcome",
  CANCELLED: "aiAgent.cancelled",
  SUPERSEDED: "aiAgent.supersededByANewStep",
};
const intents: Partial<Record<string, MessageKey>> = {
  CREATE_DEVICE: "aiAgent.creatingDevice",
  [DEVICE_GROUP_INTENT]: "aiAgent.creatingDevicesFromList",
  CREATE_DASHBOARD: "aiAgent.preparingDashboard",
  UPDATE_DASHBOARD_DRAFT: "aiAgent.updatingDashboardDraft",
  CREATE_DATA_SOURCE: "aiAgent.connectingSource",
  CREATE_SIMULATOR_CONFIG: "aiAgent.configuringSimulator",
  VALIDATE_SIMULATOR_YAML: "aiAgent.validatingConfiguration",
  CREATE_ALERT_RULE: "aiAgent.creatingRule",
  UPDATE_ALERT_RULE: "aiAgent.updatingRule",
  TEST_ALERT_RULE: "aiAgent.testingRule",
  LIST_ALERT_RULES: "aiAgent.listingRules",
  LIST_ALERTS: "aiAgent.listingAlerts",
  EXPLAIN_ALERT: "aiAgent.explainingAlert",
  ACKNOWLEDGE_ALERT: "aiAgent.acknowledgingAlert",
  RESOLVE_ALERT: "aiAgent.closingAlert",
  OPEN_TELEMETRY_WINDOW: "aiAgent.viewingTelemetry",
  READ_LATEST_TELEMETRY: "aiAgent.viewingTelemetry",
  CHECK_CONNECTION: "aiAgent.checkingConnection",
  EXPLAIN_TELEMETRY_INTERVAL: "aiAgent.explainingInterval",
  CREATE_DEMO_DEVICE: "aiAgent.creatingDemoDevice",
  START_SIMULATION: "aiAgent.startingSimulation",
  STOP_SIMULATION: "aiAgent.stoppingSimulation",
};

/** A step still EXECUTING while no request is pending was interrupted before its receipt was read. */
function needsReceiptCheck(status: StepStatus, busy: boolean) {
  return status === StepStatus.UNKNOWN || (status === StepStatus.EXECUTING && !busy);
}

function stepLabel(planStatus: PlanStatus, status: StepStatus): MessageKey {
  return planStatus === PlanStatus.EXPIRED && undispatchedStepStatuses.has(status)
    ? "aiAgent.notCompletedPlanExpired"
    : labels[status];
}

export function AssistantPlanProgress({
  plan,
  requestId,
  busy,
  onControl,
  onContinue,
}: {
  plan: OrchestrationProgress;
  requestId?: string;
  busy: boolean;
  onControl: (action: ControlAction, stepId?: string | null) => void;
  onContinue?: (stepId: string) => void;
}) {
  const { t } = useTranslation();
  const terminal = terminalPlanStatuses.has(plan.status);
  return (
    <section aria-label={t("aiAgent.actionPlan")} className="assistant-plan-progress">
      <strong>{t("aiAgent.actionPlan")}</strong>
      <ol>
        {plan.steps.map((step) => (
          <li key={step.stepId}>
            <span>
              {t(intents[step.intentId] ?? "aiAgent.action")}:{" "}
              {t(stepLabel(plan.status, step.status))}
            </span>
            {step.existingDevices?.length ? (
              <ul>
                {step.existingDevices.map((device) => (
                  <li key={device.deviceId}>
                    <Link to={`/devices/${encodeURIComponent(device.deviceId)}`}>
                      {t("aiAgent.openExistingDevice", { name: device.name })}
                    </Link>
                  </li>
                ))}
              </ul>
            ) : step.diagnostic ? (
              <p role="status">{step.diagnostic.message}</p>
            ) : null}
            {step.refinementOutcome ? (
              <AssistantRefinementOutcome
                outcome={step.refinementOutcome}
                current={step.refinementOutcome.requestId === requestId}
              />
            ) : null}
            {onContinue && plan.status === PlanStatus.ACTIVE && step.status === StepStatus.READY ? (
              <button type="button" disabled={busy} onClick={() => onContinue(step.stepId)}>
                {t("aiAgent.continuePreparation")}
              </button>
            ) : null}
            {!terminal && step.status === StepStatus.FAILED ? (
              <button
                type="button"
                disabled={busy}
                onClick={() => onControl(ControlAction.RETRY, step.stepId)}
              >
                {t(
                  step.intentId === DEVICE_GROUP_INTENT && step.reviewId
                    ? "aiAgent.retryUnfinishedRows"
                    : "aiAgent.allowPreparationRetry",
                )}
              </button>
            ) : null}
            {needsReceiptCheck(step.status, busy) && plan.status !== PlanStatus.EXPIRED ? (
              <button
                type="button"
                disabled={busy}
                onClick={() => onControl(ControlAction.RETRY, step.stepId)}
              >
                {t("aiAgent.checkExecutionResult")}
              </button>
            ) : null}
          </li>
        ))}
      </ol>
      {!terminal ? (
        <button type="button" onClick={() => onControl(ControlAction.CANCEL)}>
          {t("aiAgent.cancelPlan")}
        </button>
      ) : null}
      {plan.status === PlanStatus.CANCELLED || plan.status === PlanStatus.EXPIRED ? (
        <p>{t("aiAgent.completedActionsHaveBeenPreservedStartANewPlanFor")}</p>
      ) : null}
    </section>
  );
}
