import { codeLabel } from "../shared/codeLabel";
import { Trans, useTranslation } from "react-i18next";
import { Link } from "react-router-dom";
import { isOneOf } from "../shared/valueMembership";
import { ActionSetupStatus, AgentTool, DeviceSetupState } from "./agentToolContract";
import {
  ActionExecutionStatus,
  ReviewedPlanStatus,
  type AgentPlan,
  type ExecutePlanResponse,
} from "./aiAgentApi";
import { isSourceSetupStatus, SOURCE_SETUP_TEXT } from "./deviceGroup";
import { DeviceSetupResult } from "./DeviceSetupResult";

/** Recorded result of each step, with links to what the plan created. */
export function PlanExecutionResult({
  plan,
  execution,
  conversational,
  onOpen,
}: {
  plan: AgentPlan;
  execution: ExecutePlanResponse;
  conversational: boolean;
  onOpen?: () => void;
}) {
  const { t } = useTranslation();
  return (
    <section aria-label={t("aiAgent.planExecution")}>
      <h3>
        <Trans i18nKey="aiAgent.result2" values={{ value0: codeLabel(execution.status) }} />
      </h3>
      {execution.status === ReviewedPlanStatus.UNKNOWN ? (
        <p>{t("aiAgent.theResponseIsUncertainCheckTaskStatusBeforeAnyFurther")}</p>
      ) : null}
      {execution.actions.map((action) => (
        <article className="registry-row" key={action.actionId}>
          <div>
            <strong>
              {plan.actions.find((step) => step.id === action.actionId)?.title ?? action.tool} ·{" "}
              {codeLabel(action.status)}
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
            isOneOf(action.result.setupStatus, Object.values(DeviceSetupState)) ? (
              <DeviceSetupResult
                key={action.result.deviceId}
                deviceId={action.result.deviceId}
                initialStatus={action.result.setupStatus}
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
  );
}
