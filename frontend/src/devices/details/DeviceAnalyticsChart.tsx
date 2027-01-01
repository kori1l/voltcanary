import { CUSTOM_TIME_RANGE } from "../../shared/filterValues";
import { Trans, useTranslation } from "react-i18next";
import { formatMetricValue as formatTelemetryMetricValue } from "../../features/telemetry/model/telemetry.utils";
import { DeviceMetricChart as MetricChart } from "./DeviceMetricChart";
import { DeviceMetricCard as Metric } from "./DeviceMetricCard";
import { CHART_DENSITY_LIMITS, CHART_TIME_RANGES } from "./deviceTelemetryModel";
import { formatEnum } from "./deviceDetailsFormatting";
import { useDeviceInsights } from "./useDeviceInsights";
import { useDeviceAnalyticsWorkspace } from "./useDeviceAnalyticsWorkspace";
import { useDeviceTelemetryWorkspace } from "./useDeviceTelemetryWorkspace";
import { useDeviceMaintenanceActions } from "./useDeviceMaintenanceActions";

export function DeviceAnalyticsChart({
  telemetry,
  insights,
  analyticsJob,
  maintenanceWindows,
  onSelectMetric,
}: {
  telemetry: ReturnType<typeof useDeviceTelemetryWorkspace>;
  insights: ReturnType<typeof useDeviceInsights>;
  analyticsJob: ReturnType<typeof useDeviceAnalyticsWorkspace>["analyticsJob"];
  maintenanceWindows: ReturnType<typeof useDeviceMaintenanceActions>["maintenanceWindows"];
  onSelectMetric: (key: string) => void;
}) {
  const { t } = useTranslation();
  const {
    chartTimeRange,
    setChartTimeRange,
    customChartFrom,
    setCustomChartFrom,
    customChartTo,
    setCustomChartTo,
    showChartPoints,
    setShowChartPoints,
    chartDensity,
    chartTimeWindow,
    availableChartMetrics,
    selectAllChartMetrics,
    resetChartMetrics,
    isTelemetryLoading,
  } = telemetry;
  const {
    analyticsFocusedMetric,
    analyticsFocusedOverview,
    analyticsFocusedEvents,
    analyticsFocusedPoints,
    analyticsBaseline,
    latestAnomaly,
  } = insights;
  return (
    <section className="panel analytics-chart-panel">
      <div className="section-header analytics-chart-header">
        <div>
          <span className="telemetry-eyebrow">{t("devices.analyze")}</span>
          <h2>
            {analyticsFocusedMetric ? analyticsFocusedMetric.label : t("devices.noMetricSelected")}
          </h2>
          <p>
            {analyticsFocusedOverview
              ? t("devices.valueSamplesValueEventsInSelectedRange", {
                  value0: analyticsFocusedOverview.statistics.samplesCount,
                  value1: analyticsFocusedEvents.length,
                })
              : isTelemetryLoading
                ? t("devices.loadingTelemetrySamples")
                : t("devices.selectAMetricWithTelemetrySamples")}
          </p>
        </div>
        <div className="analytics-chart-actions">
          {analyticsJob ? (
            <span className={`status-pill status-pill-${analyticsJob.status.toLowerCase()}`}>
              <Trans i18nKey="devices.job2" values={{ value0: formatEnum(analyticsJob.status) }} />
            </span>
          ) : null}
          <button
            className="ghost-button"
            type="button"
            onClick={selectAllChartMetrics}
            disabled={availableChartMetrics.length === 0}
          >
            {t("devices.selectAll")}
          </button>
          <button
            className="ghost-button"
            type="button"
            onClick={resetChartMetrics}
            disabled={availableChartMetrics.length === 0}
          >
            {t("devices.reset")}
          </button>
        </div>
      </div>

      <div className="analytics-tool-row">
        <label className="chart-select analytics-metric-select">
          <span>{t("devices.signal")}</span>
          <select
            value={analyticsFocusedMetric?.key ?? ""}
            onChange={(event) => onSelectMetric(event.target.value)}
            disabled={availableChartMetrics.length === 0}
          >
            {availableChartMetrics.length === 0 ? (
              <option value="">{t("devices.noMetrics")}</option>
            ) : null}
            {availableChartMetrics.map((metric) => (
              <option value={metric.key} key={metric.key}>
                {metric.label}
              </option>
            ))}
          </select>
        </label>
        <div className="chart-time-controls">
          <div className="chart-range-buttons" aria-label={t("devices.analysisTimeRange")}>
            {CHART_TIME_RANGES.map((range) => (
              <button
                className={`chart-range-button${chartTimeRange === range.value ? " chart-range-button-active" : ""}`}
                type="button"
                key={range.value}
                onClick={() => setChartTimeRange(range.value)}
              >
                {range.label}
              </button>
            ))}
          </div>
          {chartTimeRange === CUSTOM_TIME_RANGE ? (
            <div className="chart-custom-range">
              <label>
                <span>{t("devices.from")}</span>
                <input
                  type="datetime-local"
                  value={customChartFrom}
                  onChange={(event) => setCustomChartFrom(event.target.value)}
                />
              </label>
              <label>
                <span>{t("devices.to")}</span>
                <input
                  type="datetime-local"
                  value={customChartTo}
                  onChange={(event) => setCustomChartTo(event.target.value)}
                />
              </label>
            </div>
          ) : null}
        </div>
        <div className="analytics-chart-settings">
          <label className="chart-option">
            <input
              type="checkbox"
              checked={showChartPoints}
              onChange={(event) => setShowChartPoints(event.target.checked)}
            />
            <span>{t("devices.showPoints")}</span>
          </label>
        </div>
      </div>

      <MetricChart
        points={analyticsFocusedPoints}
        label={analyticsFocusedMetric?.label ?? t("devices.metric")}
        unit={analyticsFocusedMetric?.unit ?? ""}
        timeRange={chartTimeWindow}
        baseline={analyticsBaseline?.mean}
        threshold={
          analyticsFocusedOverview?.threshold?.criticalMax ??
          analyticsFocusedOverview?.threshold?.warningMax ??
          analyticsBaseline?.p90
        }
        anomaly={latestAnomaly}
        maintenanceWindows={maintenanceWindows}
        showPoints={showChartPoints}
        maxDisplayPoints={CHART_DENSITY_LIMITS[chartDensity] * 2}
        size="large"
      />

      {analyticsFocusedOverview ? (
        <div className="analytics-stat-strip">
          <Metric
            label={t("devices.latest")}
            valueText={formatTelemetryMetricValue(
              analyticsFocusedOverview.statistics.latest,
              analyticsFocusedMetric?.unit ?? "",
            )}
          />
          <Metric
            label={t("devices.average")}
            valueText={formatTelemetryMetricValue(
              analyticsFocusedOverview.statistics.avg,
              analyticsFocusedMetric?.unit ?? "",
            )}
          />
          <Metric
            label={t("devices.peak")}
            valueText={formatTelemetryMetricValue(
              analyticsFocusedOverview.statistics.max,
              analyticsFocusedMetric?.unit ?? "",
            )}
          />
          <Metric label={t("devices.events")} value={analyticsFocusedEvents.length} unit="" />
        </div>
      ) : null}
    </section>
  );
}
