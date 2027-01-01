import { Visualization, compatibleVisualizations } from "../model/dashboardVisualization";
import { WidgetType, type WidgetQueryPanel } from "../../../dashboards/dashboardQueriesApi";
import { isOneOf } from "../../../shared/valueMembership";
import { TelemetryAggregationMode } from "../../../telemetry/telemetryEvidenceContract";
import { t } from "../../../i18n";
import { Trans, useTranslation } from "react-i18next";
import { VehicleFieldWidget } from "../../../vehicles/VehicleFieldWidget";
import { DashboardFleetMap } from "../../../vehicles/DashboardFleetMap";
import type {
  LatestPosition,
  PositionHistory,
  PositionEvidence,
} from "../../../vehicles/positionApi";
import { VehicleMap } from "../../../vehicles/VehicleMap";
import { DashboardEnergyEvidence } from "./DashboardEnergyEvidence";
import { DashboardDiagram } from "./DashboardDiagram";
import { DashboardSeriesDiagram } from "./DashboardSeriesDiagram";
import { DashboardCostEvidence } from "./DashboardCostEvidence";
import { DashboardOperationalEvidence } from "./DashboardOperationalEvidence";
import { DashboardPredictionEvidence } from "./DashboardPredictionEvidence";
import type { DashboardWidget } from "../../../dashboards/dashboardsApi";
import { type Row, record, rows } from "../model/evidenceRecords";
import { text, BusinessRows } from "./BusinessRows";
import { SeriesEvidence } from "./SeriesEvidence";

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
  if (isOneOf(widget.type, [WidgetType.VEHICLE_VALUE, WidgetType.VEHICLE_TIMELINE]))
    return (
      <VehicleFieldWidget widget={widget} evidence={(data.positions as PositionEvidence) ?? null} />
    );
  if (
    widget.type === WidgetType.TIME_SERIES &&
    rows(data.series).some(
      (series) =>
        series.mode === TelemetryAggregationMode.MEASURED_STATES || series.unit === "boolean",
    )
  )
    return <SeriesEvidence data={data} panel={panel} widget={widget} />;
  if (
    visualization &&
    visualization !== Visualization.NUMBER &&
    compatibleVisualizations(widget.type).includes(visualization)
  ) {
    if (widget.type === WidgetType.TIME_SERIES && rows(data.series).length > 1) {
      if (visualization === Visualization.LINE || visualization === Visualization.AREA)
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
  if (widget.type === WidgetType.CONTEXT_NOTE)
    return <p className="dashboard-context-note">{text(data.text)}</p>;
  if (widget.type === WidgetType.ESTIMATED_COST)
    return <DashboardCostEvidence widget={widget} data={data} />;
  if (widget.type === WidgetType.UPTIME_OR_CYCLE)
    return <DashboardOperationalEvidence widget={widget} data={data} />;
  if (widget.type === WidgetType.ENERGY_PERIOD || widget.type === WidgetType.PEAK_AND_RANKING)
    return <DashboardEnergyEvidence widget={widget} data={data} />;
  if (widget.type === WidgetType.FLEET_COUNT || widget.type === WidgetType.QUALITY_AND_FRESHNESS) {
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
  if (widget.type === WidgetType.LATEST_VALUE) {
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
  if (widget.type === WidgetType.METRIC_SUMMARY) {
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
                    ? t("components.unavailable")
                    : `${text(record(data.comparison).percent)}%`,
              }}
            />
          </p>
        ) : null}
      </>
    );
  }
  if (widget.type === WidgetType.VEHICLE_MAP && Array.isArray(record(data.positions).fleet))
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
  if (widget.type === WidgetType.VEHICLE_MAP)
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
  if (widget.type === WidgetType.TIME_SERIES)
    return <SeriesEvidence data={data} panel={panel} widget={widget} />;
  if (widget.type === WidgetType.INCIDENT_LIST)
    return <BusinessRows source={record(sources.incidents)} devices={devices} widget={widget} />;
  if (widget.type === WidgetType.MAINTENANCE_AGENDA)
    return <BusinessRows source={record(sources.maintenance)} devices={devices} widget={widget} />;
  if (widget.type === WidgetType.PREDICTION_EVIDENCE)
    return <DashboardPredictionEvidence widget={widget} data={data} />;
  if (widget.type === WidgetType.RISK_LIST)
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
