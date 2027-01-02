import { codeLabel } from "../../../shared/codeLabel";
import type { FailureRiskDriver } from "../../../analytics/predictionContract";
import {
  MlModelFamily,
  MlModelOrigin,
  type MlModelVersion,
} from "../../../analytics/mlModelContract";
import { MlLabelSource, type MlLabel, MlLabelType } from "../../../analytics/mlLabelsApi";
import {
  generateFeatureSnapshot,
  type MlFeatureSnapshotResponse,
} from "../../../analytics/mlFeatureSnapshotsApi";
import i18n, { t } from "../../../i18n";
import { PredictionResponse } from "../../../analytics/analyticsApi";
import { Device } from "../../../devices/devicesApi";
import { DatasetWorkbenchModelFamily } from "../../ml-datasets/model/datasetWorkbench.types";
import { humanizeKey, formatQualityValue, stringMetric } from "./metricPresentation";

export type WorkflowMode = DatasetWorkbenchModelFamily;

export type FeatureSnapshotConfig = Parameters<typeof generateFeatureSnapshot>[0];

export const DatasetLifecycleKind = {
  DATASET: "dataset",
  SNAPSHOT: "snapshot",
} as const;
export type DatasetLifecycleKind = (typeof DatasetLifecycleKind)[keyof typeof DatasetLifecycleKind];

export { lifecycleStatusFilters } from "../../../analytics/mlLifecycleContract";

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

export { predictionStatusLabel as statusText } from "./predictionPresentation";

export function formatCanaryState(prediction: PredictionResponse) {
  const percent =
    prediction.canaryPercent === null || prediction.canaryPercent === undefined
      ? ""
      : ` / ${prediction.canaryPercent}%`;
  if (prediction.canaryIncluded === true) {
    return `${t("features.included")}${percent}`;
  }
  if (prediction.canaryIncluded === false) {
    return `${t("features.excluded2")}${percent}`;
  }
  return percent ? percent.slice(3) : "N/A";
}

const modelOriginMessageKeys = {
  [MlModelOrigin.DEMO]: "features.modelOriginDemo",
  [MlModelOrigin.SYSTEM_HEURISTIC]: "features.systemHeuristic",
  [MlModelOrigin.TRAINED]: "features.modelOriginTrained",
} as const;

export function modelOriginLabel(model: MlModelVersion) {
  return t(modelOriginMessageKeys[model.modelOrigin]);
}

export type RiskDriverView = FailureRiskDriver;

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
  return `${device.name} / ${codeLabel(device.type)} / ${codeLabel(device.status)}`;
}

export function snapshotLabel(snapshot: MlFeatureSnapshotResponse) {
  const family = snapshot.modelFamily ?? MlModelFamily.ANOMALY_DETECTION;
  const horizon = snapshot.horizonDays ? ` / h${snapshot.horizonDays}` : "";
  return `${codeLabel(family)}${horizon} / ${i18n.t("features.snapshotRows", { count: snapshot.rowCount })} / ${snapshot.featureSchemaHash} / ${snapshot.id}`;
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

export function normalizeRiskDrivers(drivers: FailureRiskDriver[]): RiskDriverView[] {
  return [...drivers].sort(
    (left, right) => Math.abs(right.contribution) - Math.abs(left.contribution),
  );
}

export { riskDriverDirectionLabel as readableDriverDirection } from "./predictionPresentation";

export function formatTrainingWindow(value: Record<string, unknown> | undefined) {
  if (!value || Object.keys(value).length === 0) {
    return t("aiAgent.unavailable");
  }
  const start =
    stringMetric(value, "start") ??
    stringMetric(value, "from") ??
    stringMetric(value, "windowStart");
  const end =
    stringMetric(value, "end") ?? stringMetric(value, "to") ?? stringMetric(value, "windowEnd");
  if (start || end) {
    return `${start ?? t("features.unknownStart")} - ${end ?? t("features.unknownEnd")}`;
  }
  return Object.entries(value)
    .map(([key, item]) => `${humanizeKey(key)}: ${formatQualityValue(item)}`)
    .join(" / ");
}
