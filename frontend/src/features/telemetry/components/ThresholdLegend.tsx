import { t } from "../../../i18n";
import { Trans, useTranslation } from "react-i18next";
import { MetricThreshold } from "../model/telemetry.types";
import { formatCompactNumber } from "../model/telemetry.utils";

export function ThresholdLegend({
  threshold,
  unit,
}: {
  threshold?: MetricThreshold;
  unit: string;
}) {
  const { t } = useTranslation();
  if (!threshold) {
    return (
      <section className="analysis-panel">
        <h3>{t("features.thresholds")}</h3>
        <p className="muted-text">{t("features.noThresholdRuleIsConfiguredForThisMetricYet")}</p>
      </section>
    );
  }

  return (
    <section className="analysis-panel">
      <h3>{t("features.thresholds")}</h3>
      <dl className="threshold-list">
        <div>
          <dt>{t("features.normalRange")}</dt>
          <dd>{formatRange(threshold.normalMin, threshold.normalMax, unit)}</dd>
        </div>
        <div>
          <dt>{t("features.warning")}</dt>
          <dd>{formatWarning(threshold.warningMin, threshold.warningMax, unit)}</dd>
        </div>
        <div>
          <dt>{t("features.critical")}</dt>
          <dd>{formatWarning(threshold.criticalMin, threshold.criticalMax, unit)}</dd>
        </div>
        {threshold.spikeThreshold !== undefined ? (
          <div>
            <dt>{t("features.spike")}</dt>
            <dd>
              <Trans
                i18nKey="features.above2"
                values={{
                  value0: formatCompactNumber(threshold.spikeThreshold),
                  value1: unit,
                  value2: threshold.spikeDurationSec
                    ? t("features.forValueS", { value0: threshold.spikeDurationSec })
                    : "",
                }}
              />
            </dd>
          </div>
        ) : null}
      </dl>
      <button className="ghost-button" type="button" disabled>
        {t("devices.configureAlert")}
      </button>
    </section>
  );
}

function formatRange(min: number | undefined, max: number | undefined, unit: string) {
  if (min !== undefined && max !== undefined)
    return `${formatCompactNumber(min)}-${formatCompactNumber(max)} ${unit}`;
  if (min !== undefined)
    return t("features.aboveValueValue", { value0: formatCompactNumber(min), value1: unit });
  if (max !== undefined)
    return t("features.belowValueValue", { value0: formatCompactNumber(max), value1: unit });
  return t("features.notConfigured");
}

function formatWarning(min: number | undefined, max: number | undefined, unit: string) {
  const parts = [];
  if (min !== undefined) parts.push(`< ${formatCompactNumber(min)} ${unit}`);
  if (max !== undefined) parts.push(`> ${formatCompactNumber(max)} ${unit}`);
  return parts.length > 0 ? parts.join(` ${t("features.or")} `) : t("features.notConfigured");
}
