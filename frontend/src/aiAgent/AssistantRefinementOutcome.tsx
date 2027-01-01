import { useTranslation } from "react-i18next";
import type { MessageKey } from "../i18n";
import {
  RefinementChangeKind,
  RefinementOutcomeType,
  type RefinementOutcome,
} from "./assistantStates";

const results: Record<RefinementOutcomeType, MessageKey> = {
  APPLIED: "aiAgent.refinementApplied",
  ALREADY_SATISFIED: "aiAgent.refinementAlreadySatisfied",
  KEPT: "aiAgent.refinementKept",
  RESTORED: "aiAgent.refinementRestored",
  REJECTED: "aiAgent.refinementRejected",
};
const changes: Record<RefinementChangeKind, MessageKey> = {
  DASHBOARD_RENAMED: "aiAgent.refinementDashboardRenamed",
  DASHBOARD_PERIOD: "aiAgent.refinementDashboardPeriod",
  WIDGET_ADDED: "aiAgent.refinementWidgetAdded",
  WIDGET_REMOVED: "aiAgent.refinementWidgetRemoved",
  WIDGET_RENAMED: "aiAgent.refinementWidgetRenamed",
  WIDGET_DATA: "aiAgent.refinementWidgetData",
  WIDGET_PERIOD: "aiAgent.refinementWidgetPeriod",
  WIDGET_DISPLAY: "aiAgent.refinementWidgetDisplay",
  WIDGET_TEXT: "aiAgent.refinementWidgetText",
  WIDGET_MOVED: "aiAgent.refinementWidgetMoved",
  WIDGET_RESIZED: "aiAgent.refinementWidgetResized",
  LAYOUT_REFLOWED: "aiAgent.refinementLayoutReflowed",
};
const periods: Partial<Record<string, MessageKey>> = {
  LAST_1_HOUR: "aiAgent.lastHour",
  LAST_6_HOURS: "aiAgent.last6Hours",
  LAST_24_HOURS: "aiAgent.last24Hours",
  LAST_7_DAYS: "aiAgent.last7Days",
  LAST_30_DAYS: "aiAgent.last30Days",
};
const periodChanges: ReadonlySet<RefinementChangeKind> = new Set([
  RefinementChangeKind.DASHBOARD_PERIOD,
  RefinementChangeKind.WIDGET_PERIOD,
]);

/** Shows only what the server verified. The model's own description stays in the message text. */
export function AssistantRefinementOutcome({
  outcome,
  current,
}: {
  outcome: RefinementOutcome;
  current: boolean;
}) {
  const { t } = useTranslation();
  const value = (kind: RefinementChangeKind, text?: string | null) => {
    if (!periodChanges.has(kind)) return text ?? "";
    const period = text ? periods[text] : undefined;
    return period ? t(period) : (text ?? t("aiAgent.refinementPeriodUnset"));
  };
  const label = t(current ? "aiAgent.refinementCurrent" : "aiAgent.refinementPrevious");
  return (
    <section aria-label={label}>
      <strong>{label}</strong>
      <p role={outcome.type === RefinementOutcomeType.REJECTED ? "alert" : "status"}>
        {t(results[outcome.type])}
      </p>
      {outcome.changes.length ? (
        <ul>
          {outcome.changes.map((change) => (
            <li key={`${change.kind}:${change.widgetId ?? ""}`}>
              {t(changes[change.kind], {
                title: change.title ?? change.widgetId ?? "",
                before: value(change.kind, change.before),
                after: value(change.kind, change.after),
              })}
            </li>
          ))}
        </ul>
      ) : null}
      {outcome.openGoalIds.length ? (
        <p>{t("aiAgent.refinementOpenRequests", { count: outcome.openGoalIds.length })}</p>
      ) : null}
      {outcome.failedChecks.length ? (
        <details>
          <summary>{t("aiAgent.refinementFailedChecks")}</summary>
          <ul>
            {outcome.failedChecks.map((check) => (
              <li key={check}>
                <code>{check}</code>
              </li>
            ))}
          </ul>
        </details>
      ) : null}
    </section>
  );
}
