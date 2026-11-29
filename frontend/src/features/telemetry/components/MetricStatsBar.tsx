import { useTranslation } from "react-i18next";
import { MetricDefinition, MetricStatistics } from "../model/telemetry.types";
import { formatMetricValue } from "../model/telemetry.utils";

export function MetricStatsBar({
  metric,
  statistics,
}: {
  metric: MetricDefinition;
  statistics: MetricStatistics;
}) {
  const { t } = useTranslation();
  return (
    <div className="metric-detail-stats">
      <article>
        <span>{t("features.latestInRange")}</span>
        <strong>{formatMetricValue(statistics.latest, metric.unit)}</strong>
      </article>
      <article>
        <span>{t("features.avg")}</span>
        <strong>{formatMetricValue(statistics.avg, metric.unit)}</strong>
      </article>
      <article>
        <span>{t("features.min2")}</span>
        <strong>{formatMetricValue(statistics.min, metric.unit)}</strong>
      </article>
      <article>
        <span>{t("features.max2")}</span>
        <strong>{formatMetricValue(statistics.max, metric.unit)}</strong>
      </article>
      <article>
        <span>{t("features.p95")}</span>
        <strong>{formatMetricValue(statistics.p95, metric.unit)}</strong>
      </article>
      <article>
        <span>{t("features.p99")}</span>
        <strong>{formatMetricValue(statistics.p99, metric.unit)}</strong>
      </article>
    </div>
  );
}
