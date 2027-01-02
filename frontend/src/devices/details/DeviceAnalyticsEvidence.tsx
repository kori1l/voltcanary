import { codeLabel } from "../../shared/codeLabel";
import { useTranslation } from "react-i18next";
import { DeviceMetricCard as Metric } from "./DeviceMetricCard";
import { formatShortDateTime } from "./deviceDetailsFormatting";
import { useDeviceInsights } from "./useDeviceInsights";

export function DeviceAnalyticsEvidence({
  insights,
  isChecked,
  onCheck,
  onSelectMetric,
}: {
  insights: ReturnType<typeof useDeviceInsights>;
  isChecked: boolean;
  onCheck: () => void;
  onSelectMetric: (key: string) => void;
}) {
  const { t } = useTranslation();
  const {
    analyticsSummary,
    analyticsFocusedMetric,
    riskInsight,
    whyBullets,
    analyticsFocusedEvents,
  } = insights;
  return (
    <section className="analytics-workbench-grid">
      <section className="panel analytics-grid">
        <h2>{t("devices.riskAnalysis")}</h2>
        {analyticsSummary ? (
          <div className="analytics-tab-stack">
            <div className="analytics-metric-table">
              <div className="analytics-metric-row analytics-metric-row-head">
                <span>{t("devices.metric")}</span>
                <span>{t("devices.status")}</span>
                <span>{t("devices.latest")}</span>
                <span>{t("devices.peak")}</span>
                <span>{t("devices.events")}</span>
              </div>
              {analyticsSummary.metrics.map((metric) => (
                <button
                  className={`analytics-metric-row${analyticsFocusedMetric?.key === metric.key ? " analytics-metric-row-active" : ""}`}
                  type="button"
                  key={metric.key}
                  onClick={() => onSelectMetric(metric.key)}
                >
                  <span>{metric.name}</span>
                  <span>{codeLabel(metric.status)}</span>
                  <span>{metric.latest}</span>
                  <span>{metric.peak}</span>
                  <span>{metric.events}</span>
                </button>
              ))}
            </div>
          </div>
        ) : (
          <div className="empty-state">
            <strong>{t("devices.noTelemetryAnalyticsYet")}</strong>
            <span>{t("devices.startTheSimulatorOrConnectTelemetryToCalculateMetricStatus")}</span>
          </div>
        )}
      </section>

      <aside className="analytics-side-tools">
        <section className="panel compact-side-panel">
          <h2>{t("devices.whyThisMatters")}</h2>
          <ul className="explanation-list compact-bullet-list">
            {whyBullets.slice(0, 5).map((reason) => (
              <li key={reason}>{reason}</li>
            ))}
          </ul>
        </section>
        <section className="panel compact-side-panel recommended-action-panel">
          <h2>{t("devices.recommendedAction")}</h2>
          <p className="muted-text">{riskInsight.nextAction}</p>
          <button className="ghost-button" type="button" onClick={onCheck} disabled={isChecked}>
            {isChecked ? t("devices.checked") : t("devices.markAsChecked")}
          </button>
        </section>
        <section className="panel compact-side-panel">
          <h2>{t("devices.recentEvents")}</h2>
          {analyticsFocusedEvents.length > 0 ? (
            <ul className="plain-list compact-list">
              {analyticsFocusedEvents.slice(0, 6).map((event) => (
                <li key={event.id}>
                  <strong>{event.title}</strong>
                  <span>
                    {codeLabel(event.severity)} - {formatShortDateTime(event.timestamp)}
                  </span>
                </li>
              ))}
            </ul>
          ) : (
            <p className="muted-text">{t("devices.noEventsForSelectedSignal")}</p>
          )}
        </section>
        {analyticsSummary ? (
          <section className="panel compact-side-panel">
            <h2>{t("design.signals")}</h2>
            <div className="analytics-signal-grid">
              <Metric label={t("devices.events")} value={analyticsSummary.eventCount} unit="" />
              <Metric
                label={t("devices.warningMetrics")}
                value={analyticsSummary.warningCount}
                unit=""
              />
              <Metric
                label={t("devices.criticalMetrics")}
                value={analyticsSummary.criticalCount}
                unit=""
              />
            </div>
          </section>
        ) : null}
      </aside>
    </section>
  );
}
