import i18n, { t as translate } from "../../../i18n";
import { useTranslation } from "react-i18next";
import { useMemo, useState } from "react";
import { sessionIdentityRevision } from "../../../api/client";
import {
  listWidgetTypes,
  previewDashboardDefinition,
  type DashboardQueryBatch,
} from "../../../dashboards/dashboardQueriesApi";
import type { Breakpoint, DashboardDefinition } from "../../../dashboards/dashboardsApi";
import { registerManifestSizes } from "../model/widgetSizes";
import { dashboardScreens, screenDefinition } from "../model/dashboardScreens";
import { DashboardCanvas } from "./DashboardCanvas";
import { useTriggeredEffect } from "../../../components/useTriggeredEffect";

/** The reviewed definition is never transformed into a second preview-only dashboard. */
export function DashboardDefinitionPreview({ definition }: { definition: DashboardDefinition }) {
  const { t } = useTranslation();
  const encoded = JSON.stringify(definition);
  const stable = useMemo<DashboardDefinition>(() => JSON.parse(encoded), [encoded]);
  const [result, setResult] = useState<{ key: string; batch: DashboardQueryBatch } | null>(null);
  const [failure, setFailure] = useState<{ key: string; message: string } | null>(null);
  const [retry, setRetry] = useState(0);
  const [breakpoint, setBreakpoint] = useState<Breakpoint>("desktop");
  const [selected, setSelected] = useState("");
  useTriggeredEffect([retry], [encoded, stable], () => {
    const controller = new AbortController(),
      identity = sessionIdentityRevision();
    setFailure(null);
    setResult(null);
    void listWidgetTypes(controller.signal)
      .then(registerManifestSizes)
      .catch(() => {
        // Only the smallest panel sizes come from here; built-in sizes are used without them.
      });
    void previewDashboardDefinition(stable, controller.signal)
      .then((batch) => {
        if (!controller.signal.aborted && identity === sessionIdentityRevision())
          setResult({ key: encoded, batch });
      })
      .catch((error) => {
        if (!controller.signal.aborted && identity === sessionIdentityRevision())
          setFailure({
            key: encoded,
            message:
              error instanceof Error ? error.message : translate("features.previewUnavailable"),
          });
      });
    return () => controller.abort();
  });
  const screens = dashboardScreens(stable),
    active = screens.find((screen) => screen.id === selected) ?? screens[0];
  const batch = result?.key === encoded ? result.batch : null,
    error = failure?.key === encoded ? failure.message : null;
  return (
    <section
      className="dashboard-definition-preview"
      aria-label={t("features.dashboardPanelLayout")}
    >
      <header className="dashboard-preview-heading">
        <div>
          <strong>{stable.name}</strong>
          <small>{t("features.preview")}</small>
        </div>
        <label>
          {t("features.screenSize")}{" "}
          <select
            aria-label={t("features.previewScreenSize")}
            value={breakpoint}
            onChange={(event) => setBreakpoint(event.target.value as Breakpoint)}
          >
            <option value="desktop">{t("features.desktop")}</option>
            <option value="tablet">{t("features.tablet")}</option>
            <option value="mobile">{t("features.phone")}</option>
          </select>
        </label>
      </header>
      {screens.length > 1 ? (
        <div className="action-row" aria-label={t("features.dashboardScreens")}>
          {screens.map((screen) => (
            <button
              type="button"
              key={screen.id}
              aria-pressed={screen.id === active.id}
              onClick={() => setSelected(screen.id)}
            >
              {screen.title}
            </button>
          ))}
        </div>
      ) : null}
      <p className="muted-text" role="status">
        {error
          ? t("features.dataUnavailableValue", { value0: error })
          : batch
            ? t("features.realDataAsOfValueEmptyPanelsIndicateMissingData", {
                value0: new Date(batch.asOf).toLocaleString(i18n.resolvedLanguage),
              })
            : t("features.loadingPanelData")}
      </p>
      <DashboardCanvas
        definition={screenDefinition(stable, active.id)}
        panels={batch?.panels ?? []}
        stale={false}
        previewBreakpoint={breakpoint}
        onRetry={() => setRetry((value) => value + 1)}
      />
      {error ? (
        <button type="button" onClick={() => setRetry((value) => value + 1)}>
          {t("features.retryLoadingData")}
        </button>
      ) : null}
    </section>
  );
}
