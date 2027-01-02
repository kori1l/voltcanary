import { Trans, useTranslation } from "react-i18next";
import i18n from "../i18n";
import type { AgentPlan } from "./aiAgentApi";
import { codeLabel } from "../shared/codeLabel";
import { redactAssistantDetails } from "./assistantContext";

/** Safety notes, parameters, and the model that prepared the plan. */
export function PlanDetails({
  plan,
  conversational,
}: {
  plan: AgentPlan;
  conversational: boolean;
}) {
  const { t } = useTranslation();
  return (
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
            value0:
              plan.providerName ??
              (plan.providerType ? codeLabel(plan.providerType) : t("aiAgent.unavailable")),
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
  );
}
