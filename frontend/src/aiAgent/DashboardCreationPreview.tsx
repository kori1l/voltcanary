import { Trans, useTranslation } from "react-i18next";
import type { AgentAction } from "./aiAgentApi";
import type { DashboardDefinition } from "../dashboards/dashboardsApi";
import { lazy, Suspense } from "react";
const DashboardDefinitionPreview = lazy(() =>
  import("../features/dashboards/components/DashboardDefinitionPreview").then((module) => ({
    default: module.DashboardDefinitionPreview,
  })),
);

function object(value: unknown): Record<string, unknown> {
  return value && typeof value === "object" && !Array.isArray(value)
    ? (value as Record<string, unknown>)
    : {};
}

export function DashboardCreationPreview({
  action,
  compact = false,
}: {
  action: AgentAction;
  compact?: boolean;
}) {
  const { t } = useTranslation();
  const parameters = action.parameters;
  const definition = object(parameters.definition);
  const time = object(object(definition.defaultContext).time);
  const names = Array.isArray(parameters.deviceNames)
    ? parameters.deviceNames.filter((name): name is string => typeof name === "string")
    : [];
  const panels = Array.isArray(definition.widgets) ? definition.widgets.map(object) : [];
  const renderable =
    definition.schemaVersion === 1 &&
    Array.isArray(definition.sections) &&
    definition.layouts &&
    panels.every((panel) => typeof panel.type === "string" && typeof panel.id === "string");
  const periods: Record<string, string> = {
    LAST_1_HOUR: t("aiAgent.lastHour"),
    LAST_6_HOURS: t("aiAgent.last6Hours"),
    LAST_24_HOURS: t("aiAgent.last24Hours"),
    LAST_7_DAYS: t("aiAgent.last7Days"),
    LAST_30_DAYS: t("aiAgent.last30Days"),
  };
  return (
    <section aria-label={t("aiAgent.dashboardDraftPreview")}>
      {compact ? (
        <p className="assistant-preview-context">
          <Trans
            i18nKey="aiAgent.privateDraft3"
            values={{
              value0: names.join(", "),
              value1: periods[String(time.preset)] ?? t("aiAgent.selectedInterval"),
            }}
          />
        </p>
      ) : (
        <dl>
          <dt>{t("aiAgent.name")}</dt>
          <dd>{String(definition.name ?? t("aiAgent.notSpecified"))}</dd>
          {parameters.templateId ? (
            <>
              <dt>{t("aiAgent.template")}</dt>
              <dd>
                <Trans
                  i18nKey="aiAgent.v2"
                  values={{
                    value0: String(parameters.templateName ?? parameters.templateId),
                    value1: String(parameters.templateVersion),
                  }}
                />
              </dd>
            </>
          ) : null}
          <dt>{t("aiAgent.devices")}</dt>
          <dd>{names.join(", ")}</dd>
          <dt>{t("aiAgent.interval2")}</dt>
          <dd>{periods[String(time.preset)] ?? t("aiAgent.selectedInterval")}</dd>
          <dt>{t("aiAgent.access")}</dt>
          <dd>{t("aiAgent.privateDraft2")}</dd>
        </dl>
      )}
      {renderable ? (
        <Suspense fallback={<p role="status">{t("aiAgent.openingPreview")}</p>}>
          <DashboardDefinitionPreview definition={definition as unknown as DashboardDefinition} />
        </Suspense>
      ) : (
        <>
          <p>{t("aiAgent.panels")}</p>
          <ul>
            {panels.map((panel) => (
              <li key={String(panel.id)}>{String(panel.title)}</li>
            ))}
          </ul>
        </>
      )}
      {!compact ? (
        <p>{t("aiAgent.noPublishingSharingOrChangesToTheDefaultDashboardMissing")}</p>
      ) : null}
    </section>
  );
}
