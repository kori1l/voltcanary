import {
  WidgetPanelStatus,
  WidgetType,
  type WidgetQueryPanel,
} from "../../../dashboards/dashboardQueriesApi";
import { isOneOf } from "../../../shared/valueMembership";
import { EvidenceCoverage, EvidenceReducer } from "../../../dashboards/dashboardEvidenceContract";
import { t } from "../../../i18n";
import type { DashboardWidget } from "../../../dashboards/dashboardsApi";

/** How a dashboard panel draws its values. */
export const Visualization = {
  LIST: "list",
  NUMBER: "number",
  LINE: "line",
  AREA: "area",
  BAR: "bar",
  HORIZONTAL_BAR: "horizontal-bar",
  STACKED_BAR: "stacked-bar",
  PIE: "pie",
  DONUT: "donut",
} as const;
export type Visualization = (typeof Visualization)[keyof typeof Visualization];
export const visualizations = Object.values(Visualization);
export const visualizationLabels: Record<Visualization, string> = {
  get list() {
    return t("features.recordedObservations");
  },
  get number() {
    return t("telemetry.fieldType.number");
  },
  get line() {
    return t("features.line");
  },
  get area() {
    return t("features.area");
  },
  get bar() {
    return t("features.verticalBars");
  },
  get "horizontal-bar"() {
    return t("features.horizontalBars");
  },
  get "stacked-bar"() {
    return t("features.stackedBars");
  },
  get pie() {
    return t("features.pie");
  },
  get donut() {
    return t("features.donut");
  },
};
export function compatibleVisualizations(type: string): Visualization[] {
  if (isOneOf(type, [WidgetType.FLEET_COUNT, WidgetType.QUALITY_AND_FRESHNESS]))
    return [
      Visualization.NUMBER,
      Visualization.BAR,
      Visualization.HORIZONTAL_BAR,
      Visualization.STACKED_BAR,
      Visualization.PIE,
      Visualization.DONUT,
    ];
  if (type === WidgetType.VEHICLE_TIMELINE) return [Visualization.LIST, Visualization.LINE];
  if (type === WidgetType.TIME_SERIES)
    return [
      Visualization.LINE,
      Visualization.AREA,
      Visualization.BAR,
      Visualization.HORIZONTAL_BAR,
    ];
  if (type === WidgetType.ENERGY_PERIOD)
    return [
      Visualization.NUMBER,
      Visualization.BAR,
      Visualization.HORIZONTAL_BAR,
      Visualization.PIE,
      Visualization.DONUT,
    ];
  if (
    isOneOf(type, [
      WidgetType.LATEST_VALUE,
      WidgetType.METRIC_SUMMARY,
      WidgetType.ESTIMATED_COST,
      WidgetType.UPTIME_OR_CYCLE,
    ])
  )
    return [Visualization.NUMBER];
  return [];
}
export interface ChartValue {
  label: string;
  value: number;
  unit: string;
  at?: string;
  from?: string;
  gap?: boolean;
}
export interface DiagramEvidence {
  values: ChartValue[];
  reason?: string;
  total?: number;
  partial: boolean;
}
const row = (v: unknown): Record<string, unknown> =>
  v && typeof v === "object" ? (v as Record<string, unknown>) : {};
// Fresh/stale/unknown/manual/sparse are disjoint states. Registered/active overlap them.
export function diagramEvidence(widget: DashboardWidget, panel: WidgetQueryPanel): DiagramEvidence {
  const data = row(panel.data),
    values: ChartValue[] = [];
  const partial =
    panel.requestedCount !== panel.evaluatedCount || row(panel.provenance).partial === true;
  if (panel.status !== WidgetPanelStatus.READY)
    return { values, partial, reason: t("features.currentAuthorizedEvidenceIsUnavailable") };
  if (widget.type === WidgetType.ENERGY_PERIOD) {
    const energy = row(data.energy),
      devices = Array.isArray(energy.devices) ? energy.devices : [];
    if (energy.coverage !== EvidenceCoverage.COMPLETE)
      return { values, partial, reason: t("features.distributionRequiresCompleteCoveredEnergy") };
    for (const entry of devices) {
      const device = row(entry),
        value = device.energyKWh;
      if (typeof value !== "number" || !Number.isFinite(value) || value < 0)
        return {
          values: [],
          partial,
          reason: t("features.equipmentEnergyIsUnknownOrIncompatible"),
        };
      values.push({
        label: String(device.deviceName ?? t("features.equipment")),
        value,
        unit: "kWh",
      });
    }
    const total = values.reduce((sum, v) => sum + v.value, 0);
    if (
      typeof energy.energyKWh !== "number" ||
      Math.abs(total - energy.energyKWh) > Math.max(1e-8, total * 1e-8)
    )
      return {
        values: [],
        partial,
        reason: t("features.equipmentEnergyDoesNotMatchTheCoveredTotal"),
      };
    return {
      values,
      total,
      partial,
      reason: total === 0 ? t("features.zeroTotalNoCoveredEnergy") : undefined,
    };
  }
  if (isOneOf(widget.type, [WidgetType.FLEET_COUNT, WidgetType.QUALITY_AND_FRESHNESS])) {
    const counts = row(data.counts);
    for (const [key, label] of [
      ["fresh", t("vehicles.fresh")],
      ["stale", t("features.stale2")],
      ["unknown", t("features.unknownAge")],
      ["manualImport", t("features.manualImport")],
      ["sparse", t("features.sparse")],
    ]) {
      const value = counts[key];
      if (typeof value !== "number" || !Number.isFinite(value) || value < 0)
        return {
          values: [],
          partial,
          reason: t("features.categoriesRequireKnownNonnegativeCounts"),
        };
      values.push({ label, value, unit: "equipment" });
    }
    const total = values.reduce((sum, item) => sum + item.value, 0);
    if (!Number.isFinite(total) || total !== counts.registered)
      return {
        values: [],
        partial,
        reason: t("features.categoryTotalsDoNotMatchTheAuthorizedScope"),
      };
    return {
      values,
      total,
      partial,
      reason: total === 0 ? t("features.zeroTotalNoEquipment") : undefined,
    };
  }
  if (widget.type === WidgetType.TIME_SERIES) {
    const series = Array.isArray(data.series) ? data.series : [];
    if (series.length !== 1)
      return { values, partial, reason: t("features.useTheDefaultChartForMultipleSeries") };
    const reducer = String(data.reducer ?? EvidenceReducer.RAW).toUpperCase();
    for (const bucket of (Array.isArray(row(series[0]).buckets)
      ? row(series[0]).buckets
      : []) as unknown[]) {
      const bin = row(bucket),
        value =
          bin[
            reducer === EvidenceReducer.MIN
              ? "minimum"
              : reducer === EvidenceReducer.MAX
                ? "maximum"
                : reducer === EvidenceReducer.AVG
                  ? "mean"
                  : "last_value"
          ];
      if (
        typeof value !== "number" ||
        !Number.isFinite(value) ||
        typeof bin.lastAt !== "string" ||
        !Number.isFinite(Date.parse(bin.lastAt))
      )
        return { values: [], partial, reason: t("features.recordedBinsAreIncomplete") };
      values.push({
        label: bin.lastAt,
        value,
        unit: String(bin.unit ?? ""),
        at: bin.lastAt,
        from: typeof bin.firstAt === "string" ? bin.firstAt : undefined,
        gap: Number(bin.gapCount) > 0,
      });
    }
    if (new Set(values.map((item) => item.unit)).size > 1)
      return { values: [], partial, reason: t("features.recordedUnitsAreIncompatible") };
    return { values, partial, reason: values.length ? undefined : t("features.noRecordedSamples") };
  }
  return {
    values,
    partial,
    reason: t("features.thisEvidenceHasNoDisjointCategoriesOrRecordedSeries"),
  };
}
