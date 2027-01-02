import { codeLabel } from "../../../shared/codeLabel";
import { MetricStatus, TelemetryOverviewResponse } from "../model/telemetry.types";
import { isOneOf } from "../../../shared/valueMembership";
import i18n from "../../../i18n";
import { Trans, useTranslation } from "react-i18next";
import { formatMetricValue } from "../model/telemetry.utils";

export function HealthSummaryCards({ overview }: { overview: TelemetryOverviewResponse }) {
  const { t } = useTranslation();
  const problematic = overview.metrics.filter(
    (metric) => !isOneOf(metric.status, [MetricStatus.NORMAL, MetricStatus.NO_DATA]),
  );
  const worst = problematic[0] ?? overview.metrics[0];
  const totalSamples = overview.metrics.reduce(
    (sum, metric) => sum + metric.statistics.samplesCount,
    0,
  );

  return (
    <div className="telemetry-summary-grid">
      <article>
        <span>{t("features.health")}</span>
        <strong>{codeLabel(overview.health.status)}</strong>
        <p>{overview.health.reason}</p>
      </article>
      <article>
        <span>{t("features.problemMetric")}</span>
        <strong>{worst ? worst.definition.name : t("devices.noData")}</strong>
        <p>{worst ? worst.conclusion : t("features.noTelemetrySamplesInRange")}</p>
      </article>
      <article>
        <span>{t("devices.events")}</span>
        <strong>{overview.events.length}</strong>
        <p>
          {overview.events.length > 0
            ? t("features.eventsAreMarkedOnChartsAndTimeline")
            : t("features.noEventsInSelectedRange2")}
        </p>
      </article>
      <article>
        <span>{t("features.latestValue")}</span>
        <strong>
          {worst
            ? formatMetricValue(worst.statistics.latest, worst.definition.unit)
            : t("devices.noData")}
        </strong>
        <p>
          <Trans
            i18nKey="features.samplesLoaded2"
            values={{ value0: totalSamples.toLocaleString(i18n.resolvedLanguage) }}
          />
        </p>
      </article>
    </div>
  );
}
