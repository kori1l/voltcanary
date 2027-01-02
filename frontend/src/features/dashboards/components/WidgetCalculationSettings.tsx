import { WidgetEvidenceKind } from "../../../dashboards/dashboardEvidenceContract";
import {
  DashboardTimeMode,
  DashboardTimePreset,
  pastTimePresets,
  timePresetNames,
  upcomingTimePresets,
} from "../../../dashboards/dashboardTimeContract";
import { IncidentMode, type WidgetManifest } from "../../../dashboards/dashboardQueriesApi";
import { Trans, useTranslation } from "react-i18next";
import type { DashboardWidget } from "../../../dashboards/dashboardsApi";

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
                  AVG: t("devices.average"),
                  MEAN: t("devices.average"),
                  MIN: t("features.minimum"),
                  MAX: t("features.maximum"),
                  P95: t("features.95thPercentile"),
                }[reducer] ?? reducer}
              </option>
            ))}
          </select>
        </label>
      ) : null}
      <label>
        {t("features.timeBasis")}{" "}
        <select
          value={String(
            (draft.query.time as { mode?: string } | undefined)?.mode ??
              DashboardTimeMode.INHERITED,
          )}
          onChange={(event) =>
            query({
              time: {
                mode: event.target.value,
                preset:
                  event.target.value === DashboardTimeMode.CALENDAR
                    ? DashboardTimePreset.TODAY
                    : DashboardTimePreset.LAST_24_HOURS,
                timezone: Intl.DateTimeFormat().resolvedOptions().timeZone,
              },
            })
          }
        >
          <option value={DashboardTimeMode.INHERITED}>{t("features.dashboardTime")}</option>
          <option value={DashboardTimeMode.RELATIVE}>{t("features.relativeInterval")}</option>
          <option value={DashboardTimeMode.CALENDAR}>{t("features.calendarDay")}</option>
        </select>
      </label>
      {manifest.resultType === WidgetEvidenceKind.INCIDENTS ? (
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
      {[
        "RISK",
        "PREDICTION",
        WidgetEvidenceKind.INCIDENTS,
        WidgetEvidenceKind.MAINTENANCE,
        "ENERGY_RANKING",
      ].includes(manifest.resultType) ? (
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
      {(draft.query.time as { mode?: string } | undefined)?.mode === DashboardTimeMode.RELATIVE ? (
        <label>
          {t("features.widgetRelativePeriod")}{" "}
          <select
            value={String(
              (draft.query.time as { preset?: string }).preset ?? DashboardTimePreset.LAST_24_HOURS,
            )}
            onChange={(event) =>
              query({ time: { ...(draft.query.time as object), preset: event.target.value } })
            }
          >
            {[
              ...pastTimePresets,
              ...(manifest.resultType === WidgetEvidenceKind.MAINTENANCE
                ? upcomingTimePresets
                : []),
            ].map((preset) => (
              <option key={preset} value={preset}>
                {t(timePresetNames[preset])}
              </option>
            ))}
          </select>
        </label>
      ) : null}
    </>
  );
}
