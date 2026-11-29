import { useMemo } from "react";
import { mapTelemetryOverview } from "../../features/telemetry/model/telemetry.mappers";
import {
  buildWhyBullets,
  buildAnalyticsSummary,
  buildPredictionInsight,
  getRiskInsight,
} from "./deviceInsightPresentation";
import { useDeviceAnalyticsWorkspace } from "./useDeviceAnalyticsWorkspace";
import { useDeviceTelemetryWorkspace } from "./useDeviceTelemetryWorkspace";

export function useDeviceInsights(
  deviceId: string | undefined,
  telemetry: ReturnType<typeof useDeviceTelemetryWorkspace>,
  analytics: ReturnType<typeof useDeviceAnalyticsWorkspace>,
) {
  const {
    latest,
    charts,
    selectedChartMetricKeys,
    chartTimeWindow,
    chartTimeRange,
    expandedChartMetric,
    chartMetrics,
    availableChartMetrics,
  } = telemetry;
  const { baseline, risk, anomalies, recommendations, prediction } = analytics;
  const riskInsight = getRiskInsight(risk, anomalies, recommendations);
  const latestAnomaly = anomalies[0] ?? null;
  const telemetryOverview = useMemo(() => {
    if (!deviceId || !chartTimeWindow) {
      return null;
    }
    return mapTelemetryOverview({
      deviceId,
      charts,
      latestTimestamp: latest?.timestamp ?? null,
      selectedMetricKeys: selectedChartMetricKeys,
      range: {
        from: chartTimeWindow.from,
        to: chartTimeWindow.to,
        preset: chartTimeRange,
      },
      baseline,
      anomalies,
    });
  }, [
    deviceId,
    charts,
    latest?.timestamp,
    selectedChartMetricKeys,
    chartTimeRange,
    chartTimeWindow?.from,
    chartTimeWindow?.to,
    baseline,
    anomalies,
  ]);

  const whyBullets = telemetryOverview
    ? buildWhyBullets(telemetryOverview, riskInsight.reasons)
    : riskInsight.reasons.slice(0, 4);
  const analyticsSummary = telemetryOverview ? buildAnalyticsSummary(telemetryOverview) : null;
  const predictionInsight = analyticsSummary
    ? buildPredictionInsight(prediction, analyticsSummary)
    : null;
  const analyticsFocusedMetric =
    expandedChartMetric ?? chartMetrics[0] ?? availableChartMetrics[0] ?? null;
  const analyticsFocusedOverview =
    telemetryOverview?.metrics.find(
      (metric) => metric.definition.key === analyticsFocusedMetric?.key,
    ) ?? null;
  const analyticsFocusedEvents =
    telemetryOverview?.events.filter(
      (event) => !analyticsFocusedMetric || event.metricKey === analyticsFocusedMetric.key,
    ) ?? [];
  const analyticsFocusedPoints = analyticsFocusedMetric
    ? (charts[analyticsFocusedMetric.key]?.points ?? [])
    : [];
  const analyticsBaseline =
    analyticsFocusedMetric && baseline?.metric === analyticsFocusedMetric.key ? baseline : null;
  const configureAlertRoute =
    deviceId && analyticsFocusedMetric && chartTimeWindow
      ? `/alerts?view=rules&deviceId=${encodeURIComponent(deviceId)}&metric=${encodeURIComponent(analyticsFocusedMetric.key)}&from=${encodeURIComponent(chartTimeWindow.from)}&to=${encodeURIComponent(chartTimeWindow.to)}`
      : null;

  return {
    telemetryOverview,
    riskInsight,
    latestAnomaly,
    whyBullets,
    analyticsSummary,
    predictionInsight,
    analyticsFocusedMetric,
    analyticsFocusedOverview,
    analyticsFocusedEvents,
    analyticsFocusedPoints,
    analyticsBaseline,
    configureAlertRoute,
  };
}
