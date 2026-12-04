import { IncidentMode } from "../../../dashboards/dashboardQueriesApi";
import { Trans, useTranslation } from "react-i18next";
import type { DashboardWidget } from "../../../dashboards/dashboardsApi";
import type { WidgetManifest } from "../../../dashboards/dashboardQueriesApi";

export function WidgetCalculationSettings({
  draft,
  manifest,
  query,
}: {
  draft: DashboardWidget;
  manifest: WidgetManifest;
  query: (patch: Record<string, unknown>) => void;
}) {
  const { t } = useTranslation();
  return (
    <>
      <legend>{t("features.calculationAndTime")}</legend>
      {manifest.reducers.length ? (
        <label>
          {t("features.calculation")}{" "}
          <select
            value={String(draft.query.reducer ?? manifest.reducers[0])}
            onChange={(event) => query({ reducer: event.target.value })}
          >
            {manifest.reducers.map((reducer) => (
              <option key={reducer}>
                {{
                  RAW: t("features.recordedSamples"),
                  AVG: "Average",
                  MEAN: "Average",
                  MIN: "Minimum",
                  MAX: "Maximum",
                  P95: "95th percentile",
                }[reducer] ?? reducer}
              </option>
            ))}
          </select>
        </label>
      ) : null}
      <label>
        {t("features.timeBasis")}{" "}
        <select
          value={String((draft.query.time as { mode?: string } | undefined)?.mode ?? "INHERITED")}
          onChange={(event) =>
            query({
              time: {
                mode: event.target.value,
                preset: event.target.value === "CALENDAR" ? "TODAY" : "LAST_24_HOURS",
                timezone: Intl.DateTimeFormat().resolvedOptions().timeZone,
              },
            })
          }
        >
          <option value="INHERITED">{t("features.dashboardTime")}</option>
          <option value="RELATIVE">{t("features.relativeInterval")}</option>
          <option value="CALENDAR">{t("features.calendarDay")}</option>
        </select>
      </label>
      {manifest.resultType === "INCIDENTS" ? (
        <label>
          {t("features.incidentBasis")}{" "}
          <select
            value={String(draft.query.incidentMode ?? IncidentMode.ACTIVE)}
            onChange={(event) => query({ incidentMode: event.target.value })}
          >
            <option value={IncidentMode.ACTIVE}>{t("features.currentActiveIncidents")}</option>
            <option value={IncidentMode.CREATED}>{t("features.createdWithinInterval")}</option>
          </select>
        </label>
      ) : null}
      <small>
        <Trans
          i18nKey="features.recordedEvidenceThisConfigurationDoesNotChangeAlertRules"
          values={{ value0: manifest.timeBasis }}
        />
      </small>
      {["RISK", "PREDICTION", "INCIDENTS", "MAINTENANCE", "ENERGY_RANKING"].includes(
        manifest.resultType,
      ) ? (
        <label>
          {t("features.maximumDisplayedRows")}{" "}
          <input
            type="number"
            min={1}
            max={50}
            step={1}
            value={Number(draft.query.rows ?? 10)}
            onChange={(event) =>
              query({
                rows: Math.min(50, Math.max(1, Math.trunc(Number(event.target.value) || 1))),
              })
            }
          />
        </label>
      ) : null}
      {(draft.query.time as { mode?: string } | undefined)?.mode === "RELATIVE" ? (
        <label>
          {t("features.widgetRelativePeriod")}{" "}
          <select
            value={String((draft.query.time as { preset?: string }).preset ?? "LAST_24_HOURS")}
            onChange={(event) =>
              query({ time: { ...(draft.query.time as object), preset: event.target.value } })
            }
          >
            {[
              "LAST_1_HOUR",
              "LAST_6_HOURS",
              "LAST_24_HOURS",
              "LAST_7_DAYS",
              "LAST_30_DAYS",
              ...(manifest.resultType === "MAINTENANCE" ? ["NEXT_7_DAYS", "NEXT_30_DAYS"] : []),
            ].map((preset) => (
              <option key={preset}>{preset}</option>
            ))}
          </select>
        </label>
      ) : null}
    </>
  );
}
