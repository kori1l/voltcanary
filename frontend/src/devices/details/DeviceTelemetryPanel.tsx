import { Trans, useTranslation } from "react-i18next";
import { Link } from "react-router-dom";
import { TelemetryFieldTable } from "../../features/telemetry/components/TelemetryFieldTable";
import { TelemetryOverviewPage } from "../../features/telemetry/pages/TelemetryOverviewPage";
import { CHART_DENSITY_LIMITS } from "./deviceTelemetryModel";
import { useDeviceTelemetryWorkspace } from "./useDeviceTelemetryWorkspace";
import { useDeviceInsights } from "./useDeviceInsights";

export function DeviceTelemetryPanel({
  deviceId,
  telemetry,
  insights,
}: {
  deviceId: string | undefined;
  telemetry: ReturnType<typeof useDeviceTelemetryWorkspace>;
  insights: ReturnType<typeof useDeviceInsights>;
}) {
  const { t } = useTranslation();
  const { telemetryOverview, analyticsFocusedMetric, configureAlertRoute } = insights;
  const {
    chartTimeRange,
    setChartTimeRange,
    customChartFrom,
    setCustomChartFrom,
    customChartTo,
    setCustomChartTo,
    showChartPoints,
    setShowChartPoints,
    selectedChartMetricKeys,
    setSelectedChartMetricKeys,
    metricSearch,
    setMetricSearch,
    expandedChartMetricKey,
    setExpandedChartMetricKey,
    selectedTelemetryEventId,
    setSelectedTelemetryEventId,
    chartDensity,
    toggleChartMetric,
    selectAllChartMetrics,
    resetChartMetrics,
  } = telemetry;
  if (!telemetryOverview) return null;
  return (
    <>
      <section className="panel telemetry-action-panel">
        <div>
          <strong>
            <Trans
              i18nKey="devices.alerting2"
              values={{ value0: analyticsFocusedMetric?.label ?? t("devices.telemetry") }}
            />
          </strong>
          <span>{t("devices.createOrTuneARuleFromTheCurrentMetricAnd")}</span>
        </div>
        {configureAlertRoute ? (
          <Link className="primary-button button-link" to={configureAlertRoute}>
            {t("devices.configureAlert")}
          </Link>
        ) : null}
      </section>
      {deviceId ? <TelemetryFieldTable deviceId={deviceId} /> : null}
      <TelemetryOverviewPage
        overview={telemetryOverview}
        range={chartTimeRange}
        customFrom={customChartFrom}
        customTo={customChartTo}
        showPoints={showChartPoints}
        selectedMetricKeys={selectedChartMetricKeys}
        metricSearch={metricSearch}
        openedMetricKey={expandedChartMetricKey}
        selectedEventId={selectedTelemetryEventId}
        maxDisplayPoints={CHART_DENSITY_LIMITS[chartDensity]}
        onRangeChange={setChartTimeRange}
        onCustomFromChange={setCustomChartFrom}
        onCustomToChange={setCustomChartTo}
        onShowPointsChange={setShowChartPoints}
        onMetricSearchChange={setMetricSearch}
        onToggleMetric={toggleChartMetric}
        onSelectAll={selectAllChartMetrics}
        onResetMetrics={resetChartMetrics}
        onClearMetrics={() => setSelectedChartMetricKeys([])}
        onOpenMetric={setExpandedChartMetricKey}
        onCloseMetric={() => setExpandedChartMetricKey(null)}
        onSelectEvent={(eventId) => {
          setSelectedTelemetryEventId(eventId);
          const event = telemetryOverview.events.find((item) => item.id === eventId);
          if (event?.metricKey) {
            setExpandedChartMetricKey(event.metricKey);
          }
        }}
      />
    </>
  );
}
