import { Trans, useTranslation } from "react-i18next";
import {
  TelemetryEvent,
  TelemetryMetricOverview,
  TelemetryOverviewResponse,
} from "../model/telemetry.types";
import { formatMetricValue } from "../model/telemetry.utils";
import { StatusBadge } from "./StatusBadge";
import { TelemetryChart } from "./TelemetryChart";

export function MetricCard({
  metric,
  events,
  range,
  showPoints,
  maxDisplayPoints,
  onAnalyze,
}: {
  metric: TelemetryMetricOverview;
  events: TelemetryEvent[];
  range: TelemetryOverviewResponse["range"];
  showPoints: boolean;
  maxDisplayPoints: number;
  onAnalyze: () => void;
}) {
  const { t } = useTranslation();
  return (
    <article className={`telemetry-monitor-card telemetry-monitor-card-${metric.status}`}>
      <div className="telemetry-card-head">
        <div>
          <h3>{metric.definition.name}</h3>
          <p>{metric.conclusion}</p>
        </div>
        <StatusBadge status={metric.status} />
      </div>
      <div className="telemetry-card-stats">
        <span>
          <Trans
            i18nKey="features.latestInRange2"
            values={{ value0: formatMetricValue(metric.statistics.latest, metric.definition.unit) }}
            components={{ part0: <strong /> }}
          />
        </span>
        <span>
          <Trans
            i18nKey="features.avg2"
            values={{ value0: formatMetricValue(metric.statistics.avg, metric.definition.unit) }}
            components={{ part0: <strong /> }}
          />
        </span>
        <span>
          <Trans
            i18nKey="features.min3"
            values={{ value0: formatMetricValue(metric.statistics.min, metric.definition.unit) }}
            components={{ part0: <strong /> }}
          />
        </span>
        <span>
          <Trans
            i18nKey="features.max4"
            values={{ value0: formatMetricValue(metric.statistics.max, metric.definition.unit) }}
            components={{ part0: <strong /> }}
          />
        </span>
        <span>
          <Trans
            i18nKey="features.evidenceEvents2"
            values={{ value0: metric.statistics.alertsCount }}
            components={{ part0: <strong /> }}
          />
        </span>
      </div>
      <TelemetryChart
        evidence={metric.evidence}
        series={metric.series}
        label={metric.definition.name}
        unit={metric.definition.unit}
        range={range}
        threshold={metric.threshold}
        events={events.filter((event) => event.metricKey === metric.definition.key)}
        showPoints={showPoints}
        maxDisplayPoints={maxDisplayPoints}
        mode="compact"
      />
      <div className="telemetry-card-actions">
        <button className="ghost-button" type="button" onClick={onAnalyze}>
          {t("devices.analyze")}
        </button>
      </div>
    </article>
  );
}
