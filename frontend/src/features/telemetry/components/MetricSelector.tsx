import { Trans, useTranslation } from "react-i18next";
import { MetricDefinition } from "../model/telemetry.types";

export function MetricSelector({
  metrics,
  selectedMetricKeys,
  search,
  onSearchChange,
  onToggleMetric,
  onSelectAll,
  onReset,
  onClear,
}: {
  metrics: MetricDefinition[];
  selectedMetricKeys: string[];
  search: string;
  onSearchChange: (value: string) => void;
  onToggleMetric: (metricKey: string) => void;
  onSelectAll: () => void;
  onReset: () => void;
  onClear: () => void;
}) {
  const { t } = useTranslation();
  const query = search.trim().toLowerCase();
  const filtered = metrics.filter(
    (metric) =>
      !query ||
      metric.key.toLowerCase().includes(query) ||
      metric.name.toLowerCase().includes(query),
  );

  return (
    <details className="metric-selector">
      <summary>
        <Trans
          i18nKey="features.metricsShown2"
          values={{
            value0: metrics.filter((metric) => selectedMetricKeys.includes(metric.key)).length,
          }}
          components={{ part0: <strong /> }}
        />
      </summary>
      <div className="metric-selector-panel">
        <div className="chart-settings-actions">
          <button className="chart-text-button" type="button" onClick={onSelectAll}>
            {t("features.all")}
          </button>
          <button className="chart-text-button" type="button" onClick={onReset}>
            {t("features.default2")}
          </button>
          <button className="chart-text-button" type="button" onClick={onClear}>
            {t("features.clear")}
          </button>
        </div>
        <input
          className="chart-metric-search"
          type="search"
          aria-label={t("features.searchTelemetryMetrics")}
          value={search}
          onChange={(event) => onSearchChange(event.target.value)}
          placeholder={t("features.filterMetrics")}
        />
        <div className="chart-metric-list">
          {!filtered.length ? <p>{t("features.noMetricsMatchThisSearch")}</p> : null}
          {filtered.map((metric) => (
            <label className="chart-metric-toggle" key={metric.key}>
              <input
                type="checkbox"
                checked={selectedMetricKeys.includes(metric.key)}
                onChange={() => onToggleMetric(metric.key)}
              />
              <span>{metric.name}</span>
            </label>
          ))}
        </div>
      </div>
    </details>
  );
}
