import i18n from "../../../i18n";
import { t } from "../../../i18n";
import { Trans, useTranslation } from "react-i18next";
import { VehicleFieldWidget } from "../../../vehicles/VehicleFieldWidget";
import { DashboardFleetMap } from "../../../vehicles/DashboardFleetMap";
import type { LatestPosition, PositionHistory } from "../../../vehicles/positionApi";
import { VehicleMap } from "../../../vehicles/VehicleMap";
import type { PositionEvidence } from "../../../vehicles/positionApi";
import { TelemetryChart } from "../../telemetry/components/TelemetryChart";
import { DashboardEnergyEvidence } from "./DashboardEnergyEvidence";
import { DashboardDiagram } from "./DashboardDiagram";
import { DashboardSeriesDiagram } from "./DashboardSeriesDiagram";
import { DashboardCostEvidence } from "./DashboardCostEvidence";
import { DashboardOperationalEvidence } from "./DashboardOperationalEvidence";
import { DashboardPredictionEvidence } from "./DashboardPredictionEvidence";
import { compatibleVisualizations, type Visualization } from "../model/dashboardVisualization";
import type { TelemetryEnvelopeBucket } from "../../../telemetry/telemetryApi";
import type { DashboardWidget } from "../../../dashboards/dashboardsApi";
import type { WidgetQueryPanel } from "../../../dashboards/dashboardQueriesApi";

type Row = Record<string, unknown>;
const record = (value: unknown): Row =>
  value && typeof value === "object" && !Array.isArray(value) ? (value as Row) : {};
const rows = (value: unknown): Row[] =>
  Array.isArray(value) ? (value.filter((item) => item && typeof item === "object") as Row[]) : [];
function text(value: unknown) {
  return value === null || value === undefined
    ? t("aiAgent.unavailable")
    : typeof value === "number"
      ? value.toLocaleString(i18n.resolvedLanguage)
      : typeof value === "boolean"
        ? value
          ? t("vehicles.yes")
          : t("vehicles.no")
        : String(value);
}
const labels: Record<string, string> = {
  deviceId: "Equipment",
  get title() {
    return t("features.title");
  },
  get name() {
    return t("design.name");
  },
  get message() {
    return t("features.description");
  },
  severity: "Severity",
  status: "Status",
  get level() {
    return t("features.recordedRisk");
  },
  get score() {
    return t("features.riskScore");
  },
  confidence: "Confidence (not accuracy)",
  get predictionStatus() {
    return t("features.predictionState");
  },
  get modelFamily() {
    return t("design.modelFamily");
  },
  horizonDays: "Horizon (days)",
  createdAt: "Created",
  measuredAt: "Measured",
  startAt: "Starts",
  endAt: "Ends",
  explanation: "Explanation",
  get suppressAlerts() {
    return t("maintenance.suppressAlerts");
  },
  get excludeFromAnalytics() {
    return t("features.excludeFromAnalytics");
  },
  get excludeFromMl() {
    return t("features.excludeFromMl");
  },
};
labels.deviceIds = "Equipment";
function rowText(field: string, value: unknown, names: Map<unknown, unknown>) {
  if (field === "deviceIds" && Array.isArray(value))
    return value.map((id) => text(names.get(id) ?? t("features.unavailableEquipment"))).join(", ");
  if (
    ["createdAt", "measuredAt", "startAt", "endAt"].includes(field) &&
    typeof value === "string" &&
    Number.isFinite(Date.parse(value))
  )
    return new Date(value).toLocaleString(i18n.resolvedLanguage);
  return text(value);
}
function BusinessRows({
  source,
  devices,
  widget,
}: {
  source: Row;
  devices: Row[];
  widget: DashboardWidget;
}) {
  const { t } = useTranslation();
  const data = rows(source.rows);
  const fields = Object.keys(labels).filter(
    (key) =>
      !(
        widget.presentation.showRecordTime === false && ["measuredAt", "createdAt"].includes(key)
      ) &&
      !(
        widget.presentation.showMaintenanceFlags === false &&
        ["suppressAlerts", "excludeFromAnalytics", "excludeFromMl"].includes(key)
      ) &&
      data.some((row) => Object.prototype.hasOwnProperty.call(row, key)),
  );
  const names = new Map(devices.map((device) => [device.id, device.name]));
  return (
    <>
      <p>
        <Trans
          i18nKey="features.recordedEntries2"
          values={{
            value0: text(source.total ?? data.length),
            value1: source.hasNext
              ? ` · Showing ${data.length}; open the full working view for more`
              : "",
          }}
        />
      </p>
      {data.length ? (
        <div
          className="dashboard-table-scroll"
          role="region"
          aria-label={t("features.recordedWorkingEntries")}
          tabIndex={0}
        >
          <table>
            <thead>
              <tr>
                {fields.map((field) => (
                  <th key={field}>{labels[field]}</th>
                ))}
              </tr>
            </thead>
            <tbody>
              {data.map((row, index) => (
                <tr key={index}>
                  {fields.map((field) => (
                    <td key={field}>
                      {field === "deviceId"
                        ? text(names.get(row[field]) ?? t("features.unavailableEquipment"))
                        : rowText(field, row[field], names)}
                    </td>
                  ))}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : (
        <p>{t("features.noRecordedEntriesForThisSelection")}</p>
      )}
    </>
  );
}
function SeriesEvidence({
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
          series.mode === "MEASURED_STATES"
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
              range={{ from: panel.time.from, to: panel.time.to, preset: "custom" }}
              events={[]}
              showPoints
              maxDisplayPoints={400}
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
export function DashboardBusinessEvidence({
  widget,
  panel,
}: {
  widget: DashboardWidget;
  panel: WidgetQueryPanel;
}) {
  const { t } = useTranslation();
  const data = record(panel.data),
    devices = rows(data.devices),
    sources = record(data.sources);
  const visualization = widget.presentation?.visualization as Visualization | undefined;
  if (["vehicle-value", "vehicle-timeline"].includes(widget.type))
    return (
      <VehicleFieldWidget widget={widget} evidence={(data.positions as PositionEvidence) ?? null} />
    );
  if (
    widget.type === "time-series" &&
    rows(data.series).some(
      (series) => series.mode === "MEASURED_STATES" || series.unit === "boolean",
    )
  )
    return <SeriesEvidence data={data} panel={panel} widget={widget} />;
  if (
    visualization &&
    visualization !== "number" &&
    compatibleVisualizations(widget.type).includes(visualization)
  ) {
    if (widget.type === "time-series" && rows(data.series).length > 1) {
      if (visualization === "line" || visualization === "area")
        return <DashboardSeriesDiagram widget={widget} panel={panel} />;
      return (
        <>
          <span className="dashboard-state-badge">
            {t("features.multipleSeriesRetainRecordedRangesAndGaps")}
          </span>
          <SeriesEvidence data={data} panel={panel} widget={widget} />
        </>
      );
    }
    return <DashboardDiagram widget={widget} panel={panel} kind={visualization} />;
  }
  if (widget.type === "context-note")
    return <p className="dashboard-context-note">{text(data.text)}</p>;
  if (widget.type === "estimated-cost")
    return <DashboardCostEvidence widget={widget} data={data} />;
  if (widget.type === "uptime-or-cycle")
    return <DashboardOperationalEvidence widget={widget} data={data} />;
  if (widget.type === "energy-period" || widget.type === "peak-and-ranking")
    return <DashboardEnergyEvidence widget={widget} data={data} />;
  if (widget.type === "fleet-count" || widget.type === "quality-and-freshness") {
    const counts = record(data.counts);
    return (
      <>
        <dl className="dashboard-kpis">
          {[
            ["registered", t("features.registeredEquipment")],
            ["fresh", t("features.freshMeasurements")],
            ["stale", t("features.staleMeasurements")],
            ["unknown", t("features.measurementAgeUnknown")],
          ]
            .filter(([key]) => Object.prototype.hasOwnProperty.call(counts, key))
            .map(([key, label]) => (
              <div key={key}>
                <dt>{label}</dt>
                <dd>{text(counts[key])}</dd>
              </div>
            ))}
        </dl>
        {widget.presentation?.showCalculation === true ? (
          <small>{t("features.registrationAndMeasurementAgeAreSeparateFacts")}</small>
        ) : null}
      </>
    );
  }
  if (widget.type === "latest-value") {
    const value = record(data.value);
    return (
      <>
        <p className="dashboard-primary-value">
          {text(value.value)} <span>{text(value.unit)}</span>
        </p>
        {widget.presentation?.showLegend === true ? (
          <p>
            {text(namesForDevice(devices, value.deviceId))} · {text(value.metric)}
          </p>
        ) : null}
        {widget.presentation?.showCalculation === true ? (
          <small>
            <Trans
              i18nKey="features.measuredQuality"
              values={{ value0: text(value.measuredAt), value1: text(value.quality) }}
            />
          </small>
        ) : null}
      </>
    );
  }
  if (widget.type === "metric-summary") {
    const summary = record(data.summary),
      field = String(data.reducer ?? "mean");
    return (
      <>
        <p className="dashboard-primary-value">
          {text(summary[field])} <span>{text(summary.unit)}</span>
        </p>
        {widget.presentation?.showCalculation === true ? (
          <p>
            <Trans
              i18nKey="features.acrossAcceptedSamplesEquipmentWithEvidence"
              values={{
                value0: field,
                value1: text(summary.sampleCount),
                value2: text(summary.deviceCount),
              }}
            />
          </p>
        ) : null}
        {widget.presentation?.showComparison === true && data.comparison ? (
          <p>
            <Trans
              i18nKey="features.previousPeriodChangePercent"
              values={{
                value0: text(record(data.comparison).difference),
                value1: text(summary.unit),
                value2:
                  record(data.comparison).percent === null
                    ? "unavailable"
                    : `${text(record(data.comparison).percent)}%`,
              }}
            />
          </p>
        ) : null}
      </>
    );
  }
  if (widget.type === "vehicle-map" && Array.isArray(record(data.positions).fleet))
    return (
      <DashboardFleetMap
        showDetails={widget.presentation.showMapDetails !== false}
        positions={record(data.positions).fleet as LatestPosition[]}
        tracks={
          Array.isArray(record(data.positions).tracks)
            ? (record(data.positions).tracks as PositionHistory[])
            : undefined
        }
        devices={devices as { id: string; name: string }[]}
        visibleFields={
          Array.isArray(widget.presentation.mapFields)
            ? (widget.presentation.mapFields as string[])
            : undefined
        }
        attribution={
          typeof widget.presentation.attribution === "string"
            ? widget.presentation.attribution
            : undefined
        }
      />
    );
  if (widget.type === "vehicle-map")
    return (
      <VehicleMap
        compact
        showNotices={widget.presentation.showMapNotices !== false}
        showDetails={widget.presentation.showMapDetails !== false}
        key={`${data.positions && (data.positions as PositionEvidence).latest.deviceId}:${widget.query.sourceId}`}
        evidence={(data.positions as PositionEvidence) ?? null}
        initialFollow={widget.presentation.follow !== false}
        visibleFields={
          Array.isArray(widget.presentation.mapFields)
            ? (widget.presentation.mapFields as string[])
            : undefined
        }
      />
    );
  if (widget.type === "time-series")
    return <SeriesEvidence data={data} panel={panel} widget={widget} />;
  if (widget.type === "incident-list")
    return <BusinessRows source={record(sources.incidents)} devices={devices} widget={widget} />;
  if (widget.type === "maintenance-agenda")
    return <BusinessRows source={record(sources.maintenance)} devices={devices} widget={widget} />;
  if (widget.type === "prediction-evidence")
    return <DashboardPredictionEvidence widget={widget} data={data} />;
  if (widget.type === "risk-list")
    return <BusinessRows source={data} devices={devices} widget={widget} />;
  return (
    <p>
      <Trans
        i18nKey="features.recordedEvidenceForOfAuthorizedEquipmentOpenDetailsFor"
        values={{ value0: panel.evaluatedCount, value1: panel.requestedCount }}
      />
    </p>
  );
}
function namesForDevice(devices: Row[], id: unknown) {
  return devices.find((device) => device.id === id)?.name ?? t("features.recordedEquipment");
}
