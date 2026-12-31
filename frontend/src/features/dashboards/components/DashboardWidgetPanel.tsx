import { ReadingQuality } from "../../../telemetry/telemetryEvidenceContract";
import { DashboardScopeMode } from "../../../dashboards/dashboardScopeContract";
import i18n, { t as translate } from "../../../i18n";
import { Trans, useTranslation } from "react-i18next";
import { Info } from "lucide-react";
import { memo, useEffect, useState } from "react";
import { Dialog } from "../../../components/Dialog";
import { Link } from "react-router-dom";
import type { DashboardWidget } from "../../../dashboards/dashboardsApi";
import type { WidgetQueryPanel } from "../../../dashboards/dashboardQueriesApi";
import { useEvidenceClock } from "../../../components/useEvidenceClock";
import { getDashboardPanelInformation } from "../../../dashboards/dashboardQueriesApi";
import { DashboardEvidenceDetails as Evidence } from "./DashboardEvidenceDetails";
import { DashboardBusinessEvidence } from "./DashboardBusinessEvidence";
import { DashboardConfiguredRecords } from "./DashboardConfiguredRecords";
import { DashboardRuleWindowResult } from "./DashboardRuleWindowResult";
const StableEvidence = memo(DashboardBusinessEvidence);

export function DashboardWidgetPanel({
  widget,
  panel,
  stale,
  onRetry,
}: {
  widget: DashboardWidget;
  panel: WidgetQueryPanel | undefined;
  stale: boolean;
  onRetry: () => void;
}) {
  const { t } = useTranslation();
  const [infoOpen, setInfoOpen] = useState(false);
  const safeLink =
    widget.navigation?.href &&
    /^\/(devices|alerts|maintenance|settings)(\/[A-Za-z0-9_-]+)*$/.test(widget.navigation.href)
      ? widget.navigation.href
      : null;
  const ready = panel?.status === "ready";
  const emptyMaintenance =
    widget.type === "maintenance-agenda" && panel?.status === "no_data" && panel.evaluatedCount > 0;
  const data = ready ? panel.data : null;
  const { sources, devices, locations, freshness, ...primary } = data ?? {};
  const status = panel
    ? ((
        {
          ready: "Recorded evidence",
          no_data: "No data",
          no_access: "Access unavailable",
          unavailable: "Unavailable",
          unsupported: "Unsupported",
          invalid: "Configure panel",
        } as Record<string, string>
      )[panel.status] ?? panel.status)
    : "Loading";
  function information() {
    return (
      <div className="dashboard-panel-information">
        <p>
          {status}
          {widget.binding?.mode === DashboardScopeMode.FIXED ? t("features.fixedBinding") : ""}
        </p>
        {panel?.explanation ? <p>{panel.explanation}</p> : null}
        {widget.binding?.mode === DashboardScopeMode.UNBOUND ? (
          <p>{t("features.equipmentAndMeasurementHaveNotBeenSelected")}</p>
        ) : null}
        {panel?.status === "no_data" &&
        ["energy-period", "peak-and-ranking"].includes(widget.type) ? (
          <p>{t("features.noCoveredEnergyIsAvailableCheckThePhysicalMeterRecorded")}</p>
        ) : null}
        {ready ? (
          <>
            <details>
              <summary>{t("features.measurementFieldsAndTechnicalDetails")}</summary>
              <Evidence value={primary} />
            </details>
            {freshness ? (
              <details>
                <summary>{t("features.measurementAgeDetails")}</summary>
                <Evidence value={freshness} />
              </details>
            ) : null}
            {sources ? (
              <details>
                <summary>{t("features.ownerSourceEvidence")}</summary>
                <Evidence value={sources} />
              </details>
            ) : null}
            <details>
              <summary>{t("features.scopeAndProvenance")}</summary>
              <Evidence value={{ devices, locations, ...panel.provenance }} />
            </details>
          </>
        ) : null}
        {panel ? (
          <section className="dashboard-info-summary">
            <h3>{t("features.readSummary")}</h3>
            <Evidence
              value={{
                ...(panel.time
                  ? { from: panel.time.from, to: panel.time.to, timezone: panel.time.timezone }
                  : {}),
                evaluatedEquipment: `${panel.evaluatedCount} of ${panel.requestedCount}`,
                receivedAt: panel.receivedAt,
                measuredAt: panel.measuredAt ?? null,
                age: `${Math.max(0, Math.floor((Date.now() - Date.parse(panel.receivedAt)) / 1000))} s`,
              }}
            />
          </section>
        ) : null}
        {safeLink ? <Link to={safeLink}>{t("features.openRelatedView")}</Link> : null}
      </div>
    );
  }
  const quality =
    widget.type === "latest-value" && data?.value && typeof data.value === "object"
      ? (data.value as Record<string, unknown>).quality
      : null;
  return (
    <div className="dashboard-widget-content" aria-busy={!panel}>
      <button
        type="button"
        className="ghost-button dashboard-panel-info-button"
        title={t("features.panelInformation")}
        aria-label={t("features.informationForValue", { value0: widget.title })}
        onClick={() => setInfoOpen(true)}
      >
        <Info size={15} />
      </button>
      {stale ? (
        <span className="dashboard-state-badge" role="status">
          {t("features.stale")}
        </span>
      ) : null}
      {!ready && !emptyMaintenance ? (
        <span className="dashboard-state-badge" role="status">
          {status}
        </span>
      ) : null}
      {emptyMaintenance ? (
        <div>
          <p role="status">{t("features.noMaintenanceIsScheduledForThisPeriod")}</p>
          <p className="muted-text">
            {t("features.noOperationsOverlapTheSelectedPeriodForAvailableEquipment")}
          </p>
          {panel.time ? (
            <p className="muted-text">
              {new Date(panel.time.from).toLocaleString(i18n.resolvedLanguage)} –{" "}
              {new Date(panel.time.to).toLocaleString(i18n.resolvedLanguage)}
            </p>
          ) : null}
          <Link to="/maintenance">{t("features.openMaintenanceCalendar")}</Link>
        </div>
      ) : null}
      {quality && quality !== ReadingQuality.OK ? (
        <span className="dashboard-state-badge">
          <Trans i18nKey="features.quality4" values={{ value0: String(quality) }} />
        </span>
      ) : null}
      {ready ? (
        widget.type === "configured-records" ? (
          <DashboardConfiguredRecords widget={widget} value={data?.configuredRecords} />
        ) : widget.type === "rule-window-result" ? (
          <DashboardRuleWindowResult value={data?.ruleWindowResult} />
        ) : (
          <StableEvidence widget={widget} panel={panel} />
        )
      ) : null}
      {widget.presentation?.showDetails === true ? (
        <Information panel={panel}>{information}</Information>
      ) : null}
      {panel && !["ready", "no_data", "unsupported"].includes(panel.status) ? (
        <button className="ghost-button" type="button" onClick={onRetry}>
          <Trans i18nKey="features.retry" values={{ value0: widget.title }} />
        </button>
      ) : null}
      {infoOpen ? (
        <Dialog
          title={t("features.informationForValue", { value0: widget.title })}
          side
          onClose={() => setInfoOpen(false)}
        >
          <Information panel={panel}>{information}</Information>
        </Dialog>
      ) : null}
    </div>
  );
}

function Information({
  panel,
  children,
}: {
  panel: WidgetQueryPanel | undefined;
  children: () => React.ReactNode;
}) {
  const { t } = useTranslation();
  useEvidenceClock();
  const path = panel?.provenance.detailsPath;
  const [details, setDetails] = useState<{ path: string; panel: WidgetQueryPanel } | null>(null),
    [error, setError] = useState<string | null>(null);
  useEffect(() => {
    setDetails(null);
    setError(null);
    if (typeof path !== "string") return;
    const controller = new AbortController();
    void getDashboardPanelInformation(path, controller.signal)
      .then((value) => {
        if (!controller.signal.aborted) setDetails({ path, panel: value });
      })
      .catch((error) => {
        if (!controller.signal.aborted)
          setError(
            error instanceof Error
              ? error.message
              : translate("features.sourceInformationUnavailable"),
          );
      });
    return () => controller.abort();
  }, [path]);
  return (
    <>
      {children()}
      {error ? <p role="alert">{error}</p> : null}
      {details?.path === path ? (
        <details>
          <summary>{t("features.fullOwnerSourceSnapshot")}</summary>
          <Evidence value={details?.panel.data?.sources} />
        </details>
      ) : null}
    </>
  );
}
