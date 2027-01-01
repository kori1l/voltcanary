import type {
  MlDatasetWorkbenchPreviewResponse,
  MlMetricSelectionMode,
} from "../../../analytics/mlDatasetPreviewContract";
import type { MlModelFamily } from "../../../analytics/mlModelContract";
import type { MlTrainingSplitStrategy } from "../../../analytics/mlDatasetContract";

export const DatasetWorkbenchPreviewStatus = {
  IDLE: "idle",
  LOADING: "loading",
  READY: "ready",
  STALE: "stale",
  ERROR: "error",
} as const;
export type DatasetWorkbenchPreviewStatus =
  (typeof DatasetWorkbenchPreviewStatus)[keyof typeof DatasetWorkbenchPreviewStatus];
export type DatasetWorkbenchModelFamily = Extract<
  MlModelFamily,
  typeof MlModelFamily.ANOMALY_DETECTION | typeof MlModelFamily.FAILURE_PREDICTION
>;
export type DatasetWorkbenchQuickRange = "24h" | "7d" | "30d" | "custom";
export const DatasetPipelineStepStatus = {
  READY: "ready",
  REVIEW: "review",
  BLOCKED: "blocked",
  LOADING: "loading",
  UNAVAILABLE: "unavailable",
  STALE: "stale",
  QUEUED: "queued",
  RUNNING: "running",
} as const;
export type DatasetPipelineStepStatus =
  (typeof DatasetPipelineStepStatus)[keyof typeof DatasetPipelineStepStatus];

export interface DatasetPipelineStep {
  id: string;
  label: string;
  detail: string;
  status: DatasetPipelineStepStatus;
}

export interface DatasetWorkbenchDraft {
  name: string;
  description: string;
  modelFamily: DatasetWorkbenchModelFamily;
  horizonDays: number;
  deviceIds: string[];
  deviceQuery: string;
  deviceTypeFilter: string;
  deviceStatusFilter: string;
  metricSelectionMode: MlMetricSelectionMode;
  selectedMetrics: string[];
  focusedMetric: string;
  from: string;
  to: string;
  quickRange: DatasetWorkbenchQuickRange;
  selectedCandidateId: string | null;
  splitStrategy: MlTrainingSplitStrategy;
  featureConfigVersion: string;
  minSamplesPerMetric: number;
  maxSamplingGapSeconds: number;
}

export interface DatasetWorkbenchDefaults {
  modelFamily: DatasetWorkbenchModelFamily;
  horizonDays: number | null;
  datasetName: string;
}

export interface DatasetWorkbenchValidation {
  staleDeviceIds: string[];
  staleMetrics: string[];
  blockingReasons: string[];
  warningReasons: string[];
  createDisabled: boolean;
  createDisabledReason: string | null;
}

export interface DatasetWorkbenchPreviewState {
  preview: MlDatasetWorkbenchPreviewResponse | null;
  status: DatasetWorkbenchPreviewStatus;
  error: string | null;
}
