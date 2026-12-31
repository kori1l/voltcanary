import { CUSTOM_TIME_RANGE } from "../../../shared/filterValues";
import { TelemetryAggregationMode } from "../../../telemetry/telemetryEvidenceContract";
import { Trans, useTranslation } from "react-i18next";
import { TelemetryChart } from "../../telemetry/components/TelemetryChart";
import type { TelemetryEnvelopeBucket } from "../../../telemetry/telemetryApi";
import type { DashboardWidget } from "../../../dashboards/dashboardsApi";
import type { WidgetQueryPanel } from "../../../dashboards/dashboardQueriesApi";
import { type Row, rows } from "../model/evidenceRecords";

const MAX_DISPLAY_POINTS = 400;

export function SeriesEvidence({
  data,
  panel,
  widget,
}: {
  data: Row;
  panel: WidgetQueryPanel;
  widget: DashboardWidget;
}) {
  const { t } = useTranslation();
  const devices = rows(data.devices);
  const names = new Map(devices.map((device) => [device.id, device.name]));
  return (
    <>
      {rows(data.series).map((series, index) => {
        const bins = rows(series.buckets).filter(
          (bucket) =>
            ["minimum", "maximum", "first_value", "last_value", "sampleCount", "gapCount"].every(
              (key) => typeof bucket[key] === "number" && Number.isFinite(bucket[key]),
            ) &&
            Number(bucket.sampleCount) > 0 &&
            ["firstAt", "lastAt", "minimumAt", "maximumAt"].every(
              (key) =>
                typeof bucket[key] === "string" && Number.isFinite(Date.parse(String(bucket[key]))),
            ),
        );
        const buckets: TelemetryEnvelopeBucket[] = bins.map((bucket) => ({
          from: String(bucket.firstAt),
          to: String(bucket.lastAt),
          count: Number(bucket.sampleCount),
          min: Number(bucket.minimum),
          max: Number(bucket.maximum),
          minAt: String(bucket.minimumAt),
          maxAt: String(bucket.maximumAt),
          firstAt: String(bucket.firstAt),
          firstValue: Number(bucket.first_value),
          lastAt: String(bucket.lastAt),
          lastValue: Number(bucket.last_value),
          gapCount: Number(bucket.gapCount ?? 0),
        }));
        const states =
          series.mode === TelemetryAggregationMode.MEASURED_STATES
            ? rows(series.points)
                .filter(
                  (point) =>
                    typeof point.timestamp === "string" &&
                    Number.isFinite(Date.parse(point.timestamp)) &&
                    (point.value === 0 || point.value === 1),
                )
                .map((point) => ({
                  metricKey: String(series.metric),
                  timestamp: String(point.timestamp),
                  value: Number(point.value),
                }))
            : [];
        const unit = String(series.unit ?? bins[0]?.unit ?? "");
        const label = `${names.get(series.deviceId) ?? t("features.recordedEquipment")} · ${series.label ?? series.metric ?? t("features.measurement")}`;
        if (!panel.time || (!buckets.length && !states.length))
          return (
            <p key={index}>
              <Trans
                i18nKey="features.noRecordedSamplesInThisInterval2"
                values={{ value0: label }}
              />
            </p>
          );
        return (
          <div className="dashboard-series" key={index}>
            {widget.presentation?.showLegend === true ? (
              <strong>
                {label} · {unit}
              </strong>
            ) : null}
            <TelemetryChart
              fillContainer
              showSummary={widget.presentation?.showCalculation === true}
              showAxes={widget.presentation?.showAxes !== false}
              series={states}
              label={label}
              unit={unit}
              range={{ from: panel.time.from, to: panel.time.to, preset: CUSTOM_TIME_RANGE }}
              events={[]}
              showPoints
              maxDisplayPoints={MAX_DISPLAY_POINTS}
              evidence={
                states.length
                  ? undefined
                  : {
                      deviceId: String(series.deviceId),
                      metric: String(series.metric),
                      points: [],
                      unit,
                      buckets,
                      rawPointCount: buckets.reduce((sum, bucket) => sum + bucket.count, 0),
                    }
              }
            />
            {widget.presentation?.showCalculation === true ? (
              <small>{t("features.observedMinimumMaximumRangesBlankIntervalsAndGapsAreNot")}</small>
            ) : null}
          </div>
        );
      })}
    </>
  );
}
