import { CUSTOM_TIME_RANGE } from "../../../shared/filterValues";
import { useTranslation } from "react-i18next";
import { MetricDefinition } from "../model/telemetry.types";
import { MetricSelector } from "./MetricSelector";
import { TimezoneNote } from "../../../components/TimeDisplay";

export type TelemetryToolbarRange = "15m" | "1h" | "6h" | "24h" | "7d" | "custom";

export function TelemetryToolbar({
  range,
  customFrom,
  customTo,
  showPoints,
  metrics,
  selectedMetricKeys,
  metricSearch,
  onRangeChange,
  onCustomFromChange,
  onCustomToChange,
  onShowPointsChange,
  onMetricSearchChange,
  onToggleMetric,
  onSelectAll,
  onReset,
  onClear,
}: {
  range: TelemetryToolbarRange;
  customFrom: string;
  customTo: string;
  showPoints: boolean;
  metrics: MetricDefinition[];
  selectedMetricKeys: string[];
  metricSearch: string;
  onRangeChange: (range: TelemetryToolbarRange) => void;
  onCustomFromChange: (value: string) => void;
  onCustomToChange: (value: string) => void;
  onShowPointsChange: (value: boolean) => void;
  onMetricSearchChange: (value: string) => void;
  onToggleMetric: (metricKey: string) => void;
  onSelectAll: () => void;
  onReset: () => void;
  onClear: () => void;
}) {
  const { t } = useTranslation();
  return (
    <div className="telemetry-toolbar">
      <div className="chart-time-controls">
        <div className="chart-range-buttons" aria-label={t("features.chartTimeRange")}>
          {(["15m", "1h", "6h", "24h", "7d", CUSTOM_TIME_RANGE] as const).map((item) => (
            <button
              className={`chart-range-button${range === item ? " chart-range-button-active" : ""}`}
              type="button"
              aria-pressed={range === item}
              key={item}
              onClick={() => onRangeChange(item)}
            >
              {item === CUSTOM_TIME_RANGE ? t("devices.custom") : item}
            </button>
          ))}
        </div>
        {range === CUSTOM_TIME_RANGE ? (
          <div className="chart-custom-range">
            <TimezoneNote />
            <label>
              <span>{t("devices.from")}</span>
              <input
                type="datetime-local"
                step="1"
                value={customFrom}
                onInput={(event) => onCustomFromChange(event.currentTarget.value)}
                onChange={(event) => onCustomFromChange(event.target.value)}
              />
            </label>
            <label>
              <span>{t("devices.to")}</span>
              <input
                type="datetime-local"
                step="1"
                value={customTo}
                onInput={(event) => onCustomToChange(event.currentTarget.value)}
                onChange={(event) => onCustomToChange(event.target.value)}
              />
            </label>
          </div>
        ) : null}
      </div>
      <div className="telemetry-toolbar-actions">
        <MetricSelector
          metrics={metrics}
          selectedMetricKeys={selectedMetricKeys}
          search={metricSearch}
          onSearchChange={onMetricSearchChange}
          onToggleMetric={onToggleMetric}
          onSelectAll={onSelectAll}
          onReset={onReset}
          onClear={onClear}
        />
        <label className="chart-option">
          <input
            type="checkbox"
            checked={showPoints}
            onChange={(event) => onShowPointsChange(event.target.checked)}
          />
          <span>{t("devices.showPoints")}</span>
        </label>
      </div>
    </div>
  );
}
