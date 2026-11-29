import { useTranslation } from "react-i18next";
import {
  TelemetryEvent,
  TelemetryMetricOverview,
  TelemetryOverviewResponse,
} from "../model/telemetry.types";
import { MetricCard } from "./MetricCard";

export function MetricGrid({
  metrics,
  events,
  range,
  showPoints,
  maxDisplayPoints,
  onAnalyze,
}: {
  metrics: TelemetryMetricOverview[];
  events: TelemetryEvent[];
  range: TelemetryOverviewResponse["range"];
  showPoints: boolean;
  maxDisplayPoints: number;
  onAnalyze: (metricKey: string) => void;
}) {
  const { t } = useTranslation();
  if (metrics.length === 0) {
    return (
      <div className="empty-state">
        <strong>{t("features.noChartsSelected")}</strong>
        <span>{t("features.selectAtLeastOneMetricInChartSettings")}</span>
      </div>
    );
  }

  return (
    <div className="telemetry-monitor-grid">
      {metrics.map((metric) => (
        <MetricCard
          key={metric.definition.key}
          metric={metric}
          events={events}
          range={range}
          showPoints={showPoints}
          maxDisplayPoints={maxDisplayPoints}
          onAnalyze={() => onAnalyze(metric.definition.key)}
        />
      ))}
    </div>
  );
}
