import { t } from "../../../i18n";
import { Trans, useTranslation } from "react-i18next";
import { useState } from "react";
import { ChartLine, Hash, Table2, FileText, Plus, X, GripVertical, Search } from "lucide-react";
import type { WidgetManifest } from "../../../dashboards/dashboardQueriesApi";
import { visualizationLabels, type Visualization } from "../model/dashboardVisualization";
import { widgetManifestVisualizations } from "../model/widgetManifestCapabilities";

export const widgetDragMime = "application/x-voltcanary-widget";
const descriptions: Record<
  string,
  { name: string; detail: string; kind: "chart" | "number" | "table" | "note" }
> = {
  "configured-records": {
    get name() {
      return t("features.tableRecords");
    },
    get detail() {
      return t("features.selectedColumnsFromATableInYourAccount");
    },
    kind: "table",
  },
  "rule-window-result": {
    get name() {
      return t("features.savedRuleResult");
    },
    get detail() {
      return t("features.aFinalizedIntervalMeasureAndItsAvailableObservationReferences");
    },
    kind: "number",
  },
  "vehicle-value": {
    get name() {
      return t("vehicles.vehicleField");
    },
    get detail() {
      return t("features.currentSpeedDoorStateNextStopOrAnotherRecorded");
    },
    kind: "number",
  },
  "vehicle-timeline": {
    get name() {
      return t("features.vehicleStateHistory");
    },
    get detail() {
      return t("features.timestampedDoorAndJourneyObservations");
    },
    kind: "table",
  },
  "vehicle-map": {
    get name() {
      return t("features.vehicleMap");
    },
    get detail() {
      return t("features.gpsPositionAndMovementTrailOfOneAutomobile");
    },
    kind: "chart",
  },
  "time-series": {
    get name() {
      return t("features.timeSeries");
    },
    get detail() {
      return t("features.powerTemperatureAndSensorHistory");
    },
    kind: "chart",
  },
  "latest-value": {
    get name() {
      return t("features.currentValue");
    },
    get detail() {
      return t("features.theLatestMeasurementAndItsUnit");
    },
    kind: "number",
  },
  "metric-summary": {
    get name() {
      return t("features.statistic");
    },
    get detail() {
      return t("features.averageMinimumMaximumOrPercentile");
    },
    kind: "number",
  },
  "fleet-count": {
    get name() {
      return t("features.equipmentOverview");
    },
    get detail() {
      return t("features.equipmentCountAndMeasurementFreshness");
    },
    kind: "number",
  },
  "energy-period": {
    get name() {
      return t("features.energyConsumption");
    },
    get detail() {
      return t("features.coveredConsumptionForASelectedPeriod");
    },
    kind: "number",
  },
  "peak-and-ranking": {
    get name() {
      return t("features.energyRanking");
    },
    get detail() {
      return t("features.compareEquipmentConsumptionAndPeaks");
    },
    kind: "table",
  },
  "incident-list": {
    get name() {
      return t("features.incidents");
    },
    get detail() {
      return t("features.activeIncidentsOrEventsInAPeriod");
    },
    kind: "table",
  },
  "maintenance-agenda": {
    get name() {
      return t("app.maintenance2");
    },
    get detail() {
      return t("features.scheduledWorkForYourEquipment");
    },
    kind: "table",
  },
  "risk-list": {
    get name() {
      return t("features.riskEvidence");
    },
    get detail() {
      return t("features.recordedEquipmentRiskAssessments");
    },
    kind: "table",
  },
  "quality-and-freshness": {
    get name() {
      return t("design.dataQuality");
    },
    get detail() {
      return t("features.measurementAgeAndQualityIndicators");
    },
    kind: "number",
  },
  "location-matrix": {
    get name() {
      return t("features.locations");
    },
    get detail() {
      return t("features.equipmentEvidenceGroupedByLocation");
    },
    kind: "table",
  },
  "prediction-evidence": {
    get name() {
      return t("features.predictions");
    },
    get detail() {
      return t("features.recordedPredictionsAndModelEvidence");
    },
    kind: "table",
  },
  "context-note": {
    get name() {
      return t("features.note");
    },
    get detail() {
      return t("features.yourOwnTextOrWorkingInstructions");
    },
    kind: "note",
  },
  "estimated-cost": {
    get name() {
      return t("features.estimatedCost");
    },
    get detail() {
      return t("features.energyCostsWithVersionedTariffs");
    },
    kind: "number",
  },
  "uptime-or-cycle": {
    get name() {
      return t("features.cyclesAndUptime");
    },
    get detail() {
      return t("features.confirmedOperatingCyclesAndDowntime");
    },
    kind: "number",
  },
};
export function DashboardWidgetPalette({
  manifests,
  disabled,
  limitReached,
  onClose,
  onAdd,
  onDragType,
}: {
  manifests: WidgetManifest[];
  disabled: boolean;
  limitReached: boolean;
  onClose: () => void;
  onAdd: (type: string, visualization?: Visualization) => void;
  onDragType: (type: string | null, visualization?: Visualization) => void;
}) {
  const { t } = useTranslation();
  const [search, setSearch] = useState("");
  const visible = manifests.filter((m) =>
    `${descriptions[m.type]?.name} ${descriptions[m.type]?.detail} ${m.title} ${m.type} ${widgetManifestVisualizations(
      m,
    )
      .map((v) => visualizationLabels[v])
      .join(" ")}`
      .toLowerCase()
      .includes(search.toLowerCase()),
  );
  return (
    <aside className="dashboard-widget-palette" aria-label={t("features.widgetPalette")}>
      <header>
        <h2>{t("features.widgets2")}</h2>
        <button
          type="button"
          className="ghost-button"
          aria-label={t("features.closeWidgetPalette")}
          onClick={onClose}
        >
          <X size={18} />
        </button>
      </header>
      <p>{t("features.chooseADiagramBelowToAddItDirectlyOrDrag")}</p>
      <label className="dashboard-palette-search">
        <Search size={16} />
        <input
          aria-label={t("features.searchWidgets")}
          type="search"
          placeholder={t("features.searchWidgets2")}
          value={search}
          onChange={(e) => setSearch(e.target.value)}
        />
      </label>
      {limitReached ? (
        <p role="status">{t("features.24WidgetsMaximumRemoveAPanelToAddAnother")}</p>
      ) : null}
      <div className="dashboard-palette-cards">
        {visible.map((m) => {
          const description = descriptions[m.type] ?? {
            name: m.title,
            detail: m.dependency ?? t("features.recordedEquipmentEvidence"),
            kind: "table",
          };
          const locked = disabled || limitReached || !m.supported;
          const Icon =
            description.kind === "chart"
              ? ChartLine
              : description.kind === "number"
                ? Hash
                : description.kind === "note"
                  ? FileText
                  : Table2;
          return (
            <div
              key={`${m.type}:${m.typeVersion}`}
              className={`dashboard-palette-card ${locked ? "dashboard-palette-card-disabled" : ""}`}
              draggable={!locked}
              aria-label={`${description.name} widget`}
              onDragStart={(e) => {
                if (locked) {
                  e.preventDefault();
                  return;
                }
                e.dataTransfer.setData(widgetDragMime, m.type);
                e.dataTransfer.setData("text/plain", m.type);
                e.dataTransfer.effectAllowed = "copy";
                onDragType(m.type);
              }}
              onDragEnd={() => onDragType(null)}
            >
              <div
                className={`dashboard-palette-preview preview-${description.kind}`}
                aria-hidden="true"
              >
                <Icon size={30} />
                {description.kind === "chart" ? (
                  <svg viewBox="0 0 120 35">
                    <polyline
                      points="0,28 18,22 30,26 46,10 58,17 76,6 90,14 108,4 120,9"
                      fill="none"
                      stroke="currentColor"
                      strokeWidth="2"
                    />
                  </svg>
                ) : null}
              </div>
              <div className="dashboard-palette-card-title">
                <strong>{description.name}</strong>
                {!locked ? <GripVertical size={14} aria-hidden="true" /> : null}
              </div>
              <small>{description.detail}</small>
              <div
                className="dashboard-palette-diagrams"
                aria-label={t("features.compatibleVisualizations")}
              >
                {widgetManifestVisualizations(m).map((kind) => (
                  <button
                    type="button"
                    key={kind}
                    title={t("features.addValue", { value0: visualizationLabels[kind] })}
                    aria-label={`Add ${visualizationLabels[kind]} — ${description.name}`}
                    disabled={locked}
                    draggable={!locked}
                    onClick={() => onAdd(m.type, kind)}
                    onDragStart={(e) => {
                      e.stopPropagation();
                      if (locked) {
                        e.preventDefault();
                        return;
                      }
                      e.dataTransfer.setData(widgetDragMime, m.type);
                      e.dataTransfer.setData("text/plain", m.type);
                      e.dataTransfer.effectAllowed = "copy";
                      onDragType(m.type, kind);
                    }}
                    onDragEnd={() => onDragType(null)}
                  >
                    <svg viewBox="0 0 32 24" aria-label={visualizationLabels[kind]} role="img">
                      {kind === "pie" || kind === "donut" ? (
                        <>
                          <circle cx="16" cy="12" r="10" fill="currentColor" />
                          <path d="M16 12 L16 2 A10 10 0 0 1 26 12 Z" fill="#f59e0b" />
                          {kind === "donut" ? (
                            <circle cx="16" cy="12" r="5" fill="var(--panel-bg,#fff)" />
                          ) : null}
                        </>
                      ) : kind.includes("bar") ? (
                        <>
                          <rect x="3" y="12" width="6" height="10" fill="currentColor" />
                          <rect x="13" y="5" width="6" height="17" fill="currentColor" />
                          <rect x="23" y="9" width="6" height="13" fill="currentColor" />
                        </>
                      ) : kind === "number" ? (
                        <text x="3" y="19" fill="currentColor">
                          123
                        </text>
                      ) : (
                        <path
                          d={`M2 20 L10 12 L18 16 L30 3 ${kind === "area" ? "L30 22 L2 22 Z" : ""}`}
                          fill={kind === "area" ? "currentColor" : "none"}
                          stroke="currentColor"
                        />
                      )}
                    </svg>
                    <small>{visualizationLabels[kind]}</small>
                  </button>
                ))}
              </div>
              {m.supported ? (
                <button
                  type="button"
                  className="ghost-button"
                  disabled={locked}
                  aria-label={t("features.addValue", { value0: description.name })}
                  onClick={() => onAdd(m.type)}
                >
                  <Plus size={14} /> {t("features.add")}
                </button>
              ) : (
                <small className="dashboard-palette-unavailable">
                  <Trans
                    i18nKey="features.unavailable2"
                    values={{ value0: m.dependency ?? t("features.capabilityNotInstalled") }}
                  />
                </small>
              )}
            </div>
          );
        })}
      </div>
      {!visible.length ? <p>{t("features.noMatchingWidgets")}</p> : null}
    </aside>
  );
}
