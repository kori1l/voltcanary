import { MlModelFamily } from "../../../analytics/mlModuleApi";
import { MlLabelSource } from "../../../analytics/mlModuleApi";
import i18n from "../../../i18n";
import { t } from "../../../i18n";
import { PredictionResponse } from "../../../analytics/analyticsApi";
import {
  generateFeatureSnapshot,
  MlFeatureSnapshotResponse,
  MlLabel,
  MlLabelType,
  MlLifecycleStatusFilter,
  MlModelVersion,
} from "../../../analytics/mlModuleApi";
import { Device } from "../../../devices/devicesApi";
import { DatasetWorkbenchModelFamily } from "../../../features/ml-datasets/model/datasetWorkbench.types";

export type WorkflowMode = DatasetWorkbenchModelFamily;
export type FeatureSnapshotConfig = Parameters<typeof generateFeatureSnapshot>[0];
export type DatasetLifecycleKind = "dataset" | "snapshot";
export type ArchiveDeleteAction = "archive" | "delete";
export const lifecycleStatusFilters: MlLifecycleStatusFilter[] = [
  "default",
  "active",
  "failed",
  "archived",
  "deleted",
  "all",
];
export function summarizeLabels(labels: MlLabel[]) {
  return labels.reduce(
    (summary, item) => {
      if (
        item.label === MlLabelType.CONFIRMED_FAILURE ||
        item.label === MlLabelType.CORRECTIVE_MAINTENANCE
      ) {
        summary.positive += 1;
      }
      if (item.source === MlLabelSource.MAINTENANCE_OUTCOME) {
        summary.outcome += 1;
      }
      if (item.label === MlLabelType.UNKNOWN || item.label === MlLabelType.UNRESOLVED_ANOMALY) {
        summary.unresolved += 1;
      }
      if (item.label === MlLabelType.FALSE_POSITIVE) {
        summary.falsePositive += 1;
      }
      return summary;
    },
    { positive: 0, outcome: 0, unresolved: 0, falsePositive: 0 },
  );
}

export function upsertFeatureSnapshot(
  snapshots: MlFeatureSnapshotResponse[],
  snapshot: MlFeatureSnapshotResponse,
) {
  return [snapshot, ...snapshots.filter((item) => item.id !== snapshot.id)];
}

export function statusText(v: string) {
  return (
    (
      {
        UNAVAILABLE: "ML unavailable; rule analytics continue",
        INSUFFICIENT_DATA: "More telemetry required",
        SUPPRESSED_MAINTENANCE: "Suppressed during maintenance",
      } as Record<string, string>
    )[v] ?? v
  );
}

export function formatCanaryState(prediction: PredictionResponse) {
  const percent =
    prediction.canaryPercent === null || prediction.canaryPercent === undefined
      ? ""
      : ` / ${prediction.canaryPercent}%`;
  if (prediction.canaryIncluded === true) {
    return `Included${percent}`;
  }
  if (prediction.canaryIncluded === false) {
    return `Excluded${percent}`;
  }
  return percent ? percent.slice(3) : "N/A";
}

export function modelOriginLabel(model: MlModelVersion) {
  if (model.demoModel || model.modelOrigin === "DEMO") {
    return "Demo";
  }
  if (model.systemHeuristic || model.modelOrigin === "SYSTEM_HEURISTIC") {
    return t("features.systemHeuristic");
  }
  return "Trained";
}

export type TrainingTemplate = {
  modelFamily: "ANOMALY_DETECTION" | "FAILURE_PREDICTION";
  title: string;
  badge: string;
  description: string;
  defaultAlgorithm: string;
  algorithms: string[];
  checklist: string[];
};

export type RiskDriverView = {
  feature: string;
  value: number | null;
  weight: number | null;
  contribution: number;
  direction: string;
};

export type ApprovalGateCriterion = {
  name: string;
  observed: number | null;
  threshold: number | null;
  passed: boolean;
  reason: string;
};

export type ApprovalGateSummary = {
  status: string;
  profileId: string | null;
  profileVersion: string | null;
  thresholdSource: string | null;
  promotionEligible: boolean;
  criteria: ApprovalGateCriterion[];
  failedCriteria: ApprovalGateCriterion[];
};

export const trainingTemplates: Record<TrainingTemplate["modelFamily"], TrainingTemplate> = {
  ANOMALY_DETECTION: {
    modelFamily: MlModelFamily.ANOMALY_DETECTION,
    get title() {
      return t("features.anomalyDetection");
    },
    get badge() {
      return t("features.operationalBaseline");
    },
    get description() {
      return t("features.findUnusualTelemetryPatternsAndKeepBaselineFallbackAvailable");
    },
    defaultAlgorithm: "baseline-statistical-anomaly-v1",
    algorithms: ["baseline-statistical-anomaly-v1"],
    checklist: [
      "Use a READY dataset with normalized telemetry.",
      "Generate an anomaly feature snapshot for the selected dataset.",
      "Approve only after artifact load and model-only smoke inference pass.",
    ],
  },
  FAILURE_PREDICTION: {
    modelFamily: MlModelFamily.FAILURE_PREDICTION,
    get title() {
      return t("design.failurePrediction");
    },
    get badge() {
      return t("features.outcomeSupervised");
    },
    get description() {
      return t("features.estimateFailureOrCorrectiveMaintenanceRiskForAFixedFuture");
    },
    defaultAlgorithm: "sklearn-logistic-regression-failure-v1",
    algorithms: ["sklearn-logistic-regression-failure-v1", "sklearn-random-forest-failure-v1"],
    checklist: [
      "Generate horizon labels for the same dataset and horizon.",
      "Confirm enough positive outcomes and label coverage before training.",
      "Review the model card and approval gates before promotion.",
    ],
  },
};

export function humanizeAlgorithm(value: string) {
  return value
    .replace(/-v\d+$/i, "")
    .split("-")
    .map((part) =>
      part === "sklearn" ? "sklearn" : part.replace(/^./, (match) => match.toUpperCase()),
    )
    .join(" ");
}

export const defaultMapping = JSON.stringify(
  {
    timestampColumn: "ts",
    deviceKeyColumn: "device",
    metricNameColumn: "metric",
    metricValueColumn: "value",
    unitColumn: "unit",
    labelColumn: "label",
    existingDeviceIdColumn: "existingDeviceId",
    deviceTypeColumn: "deviceType",
    metadataColumns: ["firmware", "batch"],
    mappingVersion: "ui-mapping-v1",
    allowPartialAcceptance: true,
  },
  null,
  2,
);

export const labelOptions: MlLabelType[] = [
  MlLabelType.NORMAL,
  MlLabelType.ANOMALY,
  MlLabelType.DEGRADATION,
  MlLabelType.MAINTENANCE,
  MlLabelType.CONFIRMED_FAILURE,
  MlLabelType.CORRECTIVE_MAINTENANCE,
  MlLabelType.PREVENTIVE_MAINTENANCE,
  MlLabelType.INSPECTION_NORMAL,
  MlLabelType.FALSE_POSITIVE,
  MlLabelType.SENSOR_FAULT,
  MlLabelType.UNRESOLVED_ANOMALY,
  MlLabelType.UNKNOWN,
];

export function deviceLabel(device: Device) {
  return `${device.name} / ${device.type} / ${device.status}`;
}

export function snapshotLabel(snapshot: MlFeatureSnapshotResponse) {
  const family = snapshot.modelFamily ?? MlModelFamily.ANOMALY_DETECTION;
  const horizon = snapshot.horizonDays ? ` / h${snapshot.horizonDays}` : "";
  return `${family}${horizon} / ${snapshot.rowCount} rows / ${snapshot.featureSchemaHash} / ${snapshot.id}`;
}

export function defaultFeatureFamilies(modelFamily: "ANOMALY_DETECTION" | "FAILURE_PREDICTION") {
  if (modelFamily === MlModelFamily.FAILURE_PREDICTION) {
    return [
      "rolling_stats",
      "baseline_deviation",
      "missing_data",
      "time",
      "device_context",
      "label",
    ];
  }
  return ["rolling_stats", "baseline_deviation", "missing_data", "time", "label"];
}

export function toInstant(value: string) {
  return new Date(value).toISOString();
}

export function splitList(value: string) {
  return value
    .split(/[\n,]+/)
    .map((item) => item.trim())
    .filter(Boolean);
}

export function humanizeKey(value: string) {
  const text = value.replace(/([a-z])([A-Z])/g, "$1 $2").toLowerCase();
  return text.replace(/^./, (match) => match.toUpperCase());
}

export function formatQualityValue(value: unknown) {
  if (value === null || value === undefined) {
    return "N/A";
  }
  if (typeof value === "object") {
    return JSON.stringify(value);
  }
  return String(value);
}

export function metricNumber(metrics: Record<string, unknown>, key: string) {
  const value = metrics[key];
  if (typeof value === "number" && Number.isFinite(value)) {
    return value;
  }
  if (typeof value === "string" && value.trim()) {
    const parsed = Number(value);
    return Number.isFinite(parsed) ? parsed : null;
  }
  return null;
}

export function formatPercentMetric(value: number | null) {
  if (value === null) {
    return "N/A";
  }
  return `${Math.round(value * 100)}%`;
}

export function formatDecimalMetric(value: number | null) {
  if (value === null) {
    return "N/A";
  }
  return value.toLocaleString(i18n.resolvedLanguage, {
    maximumFractionDigits: 2,
    minimumFractionDigits: value < 10 ? 1 : 0,
  });
}

export function formatSignedMetric(value: number | null) {
  if (value === null) {
    return "N/A";
  }
  const sign = value > 0 ? "+" : "";
  return `${sign}${formatDecimalMetric(value)}`;
}

export function approvalGateSummary(model: MlModelVersion): ApprovalGateSummary {
  return (
    explicitApprovalGateSummary(model.evaluationMetrics ?? {}) ?? {
      status: "UNAVAILABLE",
      profileId: null,
      profileVersion: null,
      thresholdSource: null,
      promotionEligible: false,
      criteria: [],
      failedCriteria: [],
    }
  );
}

export function explicitApprovalGateSummary(
  metrics: Record<string, unknown>,
): ApprovalGateSummary | null {
  const raw = metrics.approvalGates;
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) return null;
  const gates = raw as Record<string, unknown>;
  const profileId = stringMetric(gates, "profileId");
  const profileVersion = stringMetric(gates, "profileVersion");
  const thresholdSource = stringMetric(gates, "thresholdSource");
  const status = stringMetric(gates, "status");
  if (
    !profileId?.trim() ||
    !profileVersion?.trim() ||
    !thresholdSource?.trim() ||
    !status ||
    typeof gates.promotionEligible !== "boolean" ||
    !Array.isArray(gates.criteria) ||
    gates.criteria.length === 0
  )
    return null;
  const criteria: ApprovalGateCriterion[] = [];
  for (const rawCriterion of gates.criteria) {
    if (!rawCriterion || typeof rawCriterion !== "object" || Array.isArray(rawCriterion))
      return null;
    const item = rawCriterion as Record<string, unknown>;
    const name = stringMetric(item, "name");
    if (!name?.trim() || typeof item.passed !== "boolean") return null;
    criteria.push({
      name,
      observed: metricNumber(item, "observed"),
      threshold: metricNumber(item, "threshold"),
      passed: item.passed,
      reason: stringMetric(item, "reason") ?? t("features.approvalGateFailed"),
    });
  }
  const failedCriteria = criteria.filter((item) => !item.passed);
  return {
    status,
    profileId,
    profileVersion,
    thresholdSource,
    criteria,
    failedCriteria,
    promotionEligible:
      gates.promotionEligible && status === "PASSED" && failedCriteria.length === 0,
  };
}

export function formatGateValue(gate: ApprovalGateCriterion) {
  if (gate.observed === null) {
    return "N/A";
  }
  if (
    gate.name.includes("coverage") ||
    gate.name.includes("precision") ||
    gate.name.includes("recall")
  ) {
    return formatPercentMetric(gate.observed);
  }
  return formatGateNumber(gate.observed);
}

export function formatGateThreshold(gate: ApprovalGateCriterion) {
  if (gate.threshold === null) {
    return "N/A";
  }
  if (
    gate.name.includes("coverage") ||
    gate.name.includes("precision") ||
    gate.name.includes("recall")
  ) {
    return formatPercentMetric(gate.threshold);
  }
  return formatGateNumber(gate.threshold);
}

export function formatGateNumber(value: number) {
  return Number.isInteger(value) ? String(value) : formatDecimalMetric(value);
}

export function normalizeRiskDrivers(drivers: Array<Record<string, unknown>>) {
  return drivers
    .map((driver) => {
      const feature =
        stringMetric(driver, "feature") ?? stringMetric(driver, "metric") ?? "unknown_feature";
      const contribution =
        metricNumber(driver, "contribution") ?? metricNumber(driver, "score") ?? 0;
      return {
        feature,
        value: metricNumber(driver, "value"),
        weight: metricNumber(driver, "weight"),
        contribution,
        direction:
          stringMetric(driver, "direction") ??
          (contribution >= 0 ? "increases_risk" : "decreases_risk"),
      };
    })
    .sort((left, right) => Math.abs(right.contribution) - Math.abs(left.contribution));
}

export function stringMetric(metrics: Record<string, unknown>, key: string) {
  const value = metrics[key];
  return typeof value === "string" && value.trim() ? value : null;
}

export function readableDriverDirection(value: string) {
  if (value.toLowerCase().includes("decrease")) {
    return t("features.lowersRisk");
  }
  if (value.toLowerCase().includes("increase")) {
    return t("features.raisesRisk");
  }
  return humanizeKey(value);
}

export function humanizeFeatureName(value: string) {
  return value
    .replace(/[_-]+/g, " ")
    .replace(/([a-z])([A-Z])/g, "$1 $2")
    .split(/\s+/)
    .filter(Boolean)
    .map((part) =>
      part.length <= 2 ? part.toUpperCase() : part.replace(/^./, (match) => match.toUpperCase()),
    )
    .join(" ");
}

export function formatDriverNumber(value: number | null) {
  if (value === null) {
    return "N/A";
  }
  return value.toLocaleString(i18n.resolvedLanguage, { maximumFractionDigits: 4 });
}

export function formatTrainingWindow(value: Record<string, unknown> | undefined) {
  if (!value || Object.keys(value).length === 0) {
    return "Unavailable";
  }
  const start =
    stringMetric(value, "start") ??
    stringMetric(value, "from") ??
    stringMetric(value, "windowStart");
  const end =
    stringMetric(value, "end") ?? stringMetric(value, "to") ?? stringMetric(value, "windowEnd");
  if (start || end) {
    return `${start ?? "unknown start"} - ${end ?? "unknown end"}`;
  }
  return Object.entries(value)
    .map(([key, item]) => `${humanizeKey(key)}: ${formatQualityValue(item)}`)
    .join(" / ");
}
