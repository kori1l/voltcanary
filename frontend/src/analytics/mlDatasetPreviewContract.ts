import { MlModelFamily } from "./mlModelContract";
import { MlTrainingSplitStrategy } from "./mlDatasetContract";

export const MlMetricSelectionMode = { COMMON: "COMMON", ALL_AVAILABLE: "ALL_AVAILABLE" } as const;
export type MlMetricSelectionMode =
  (typeof MlMetricSelectionMode)[keyof typeof MlMetricSelectionMode];

export const MlWorkbenchStatus = {
  READY: "READY",
  READY_WITH_WARNINGS: "READY_WITH_WARNINGS",
  BLOCKED: "BLOCKED",
  NO_DATA: "NO_DATA",
} as const;
export type MlWorkbenchStatus = (typeof MlWorkbenchStatus)[keyof typeof MlWorkbenchStatus];

export const MlWorkbenchGateStatus = { PASS: "PASS", WARN: "WARN", BLOCK: "BLOCK" } as const;
export type MlWorkbenchGateStatus =
  (typeof MlWorkbenchGateStatus)[keyof typeof MlWorkbenchGateStatus];

export const MlCandidateWindowKind = {
  BEST_COVERAGE: "BEST_COVERAGE",
  RECENT_STABLE: "RECENT_STABLE",
  FAILURE_RICH: "FAILURE_RICH",
  USER_SELECTED: "USER_SELECTED",
} as const;
export type MlCandidateWindowKind =
  (typeof MlCandidateWindowKind)[keyof typeof MlCandidateWindowKind];

export interface MlDatasetWorkbenchPreviewRequest {
  modelFamily?: MlModelFamily | null;
  deviceIds: string[];
  deviceType?: string | null;
  deviceMetadata?: Record<string, string> | null;
  metricSelectionMode?: MlMetricSelectionMode | null;
  selectedMetrics?: string[];
  from: string;
  to: string;
  quickRange?: string | null;
  horizonDays?: number | null;
  splitStrategy?: MlTrainingSplitStrategy | null;
  splitConfigJson?: string | null;
  featureConfigVersion?: string | null;
  minSamplesPerMetric?: number | null;
  maxSamplingGapSeconds?: number | null;
  candidateLimit?: number | null;
}

export interface MlDatasetMetricCoverage {
  metricName: string;
  displayName: string;
  canonicalMetricName: string;
  unit: string | null;
  devicesWithMetric: number;
  selectedDeviceCount: number;
  coverageRatio: number;
  sampleCount: number;
  maxSamplingGapSeconds: number;
  duplicateTimestampRate: number;
  nonFiniteImpossibleValueCount: number;
  unitNormalizationWarnings: number;
  status: MlWorkbenchStatus;
  blockingReasons: string[];
  warningReasons: string[];
}

export interface MlDatasetCandidateWindow {
  id: string;
  kind: MlCandidateWindowKind;
  from: string;
  to: string;
  score: number;
  status: MlWorkbenchStatus;
  recommended: boolean;
  sampleCount: number;
  deviceCount: number;
  metricCount: number;
  coverageRatio: number;
  maxSamplingGapSeconds: number;
  positiveLabels: number;
  normalLabels: number;
  unobservableLabels: number;
  maintenanceExcludedLabels: number;
  blockingReasons: string[];
  warningReasons: string[];
  explanation: string;
}

export interface MlDatasetTimelineBucket {
  bucketStart: string;
  bucketEnd: string;
  sampleCount: number;
  coverageRatio: number;
  status: MlWorkbenchStatus;
  events: string[];
}

export interface MlDatasetLabelReadiness {
  horizonDays: number | null;
  positiveLabels: number;
  normalLabels: number;
  unresolvedLabels: number;
  unobservableRows: number;
  maintenanceExcludedLabels: number;
  coverageRatio: number;
  status: MlWorkbenchStatus;
}

export interface MlDatasetQualityGate {
  key: string;
  label: string;
  status: MlWorkbenchGateStatus;
  actual: unknown;
  threshold: unknown;
  blocking: boolean;
  message: string;
}

export interface MlDatasetWorkbenchPreviewResponse {
  previewId: string;
  previewHash: string;
  expiresAt: string;
  status: MlWorkbenchStatus;
  recommendedCandidateId: string | null;
  selectedWindow: {
    from: string;
    to: string;
    source: MlCandidateWindowKind;
  };
  availableMetrics: MlDatasetMetricCoverage[];
  candidateWindows: MlDatasetCandidateWindow[];
  timeline: MlDatasetTimelineBucket[];
  labelReadiness: MlDatasetLabelReadiness | null;
  qualityGates: MlDatasetQualityGate[];
  blockingReasons: string[];
  warningReasons: string[];
  createRequestDefaults: {
    metrics: string[];
    from: string;
    to: string;
    splitStrategy: MlTrainingSplitStrategy;
    featureConfigVersion: string;
    minSamplesPerMetric: number;
    maxSamplingGapSeconds: number;
    modelFamily: MlModelFamily;
    horizonDays: number | null;
    metricSelectionMode: MlMetricSelectionMode;
  };
}
