import {
  type MlLifecycleActionRequest,
  type MlLifecycleImpact,
  MlLifecycleAction,
} from "./mlLifecycleActionContract";
import { apiRequest } from "../api/client";

export const MlLabelType = {
  NORMAL: "NORMAL",
  ANOMALY: "ANOMALY",
  DEGRADATION: "DEGRADATION",
  MAINTENANCE: "MAINTENANCE",
  CONFIRMED_FAILURE: "CONFIRMED_FAILURE",
  CORRECTIVE_MAINTENANCE: "CORRECTIVE_MAINTENANCE",
  PREVENTIVE_MAINTENANCE: "PREVENTIVE_MAINTENANCE",
  INSPECTION_NORMAL: "INSPECTION_NORMAL",
  FALSE_POSITIVE: "FALSE_POSITIVE",
  SENSOR_FAULT: "SENSOR_FAULT",
  UNRESOLVED_ANOMALY: "UNRESOLVED_ANOMALY",
  UNKNOWN: "UNKNOWN",
} as const;
export type MlLabelType = (typeof MlLabelType)[keyof typeof MlLabelType];

export const MlLabelSource = {
  MANUAL: "MANUAL",
  ALERT_OUTCOME: "ALERT_OUTCOME",
  MAINTENANCE_OUTCOME: "MAINTENANCE_OUTCOME",
  IMPORTED: "IMPORTED",
} as const;
export type MlLabelSource = (typeof MlLabelSource)[keyof typeof MlLabelSource];

export interface MlLabel {
  id: string;
  accountId: string;
  datasetVersionId: string;
  deviceId: string | null;
  externalDeviceKey: string | null;
  metricName: string | null;
  labelStartAt: string;
  labelEndAt: string;
  label: MlLabelType;
  source: MlLabelSource;
  createdBy: string | null;
  createdAt: string;
  reason: string | null;
  horizonDays: number | null;
  generationVersion: string | null;
  sourceOutcomeIdsJson: string | null;
  lineageHash: string | null;
}

export interface MlLabelAudit {
  id: string;
  labelId: string;
  previousLabel: MlLabelType | null;
  newLabel: MlLabelType;
  editedBy: string | null;
  editedAt: string;
  reason: string | null;
}

export const MlHorizonLabelGenerationStatus = {
  QUEUED: "QUEUED",
  RUNNING: "RUNNING",
  COMPLETED: "COMPLETED",
  FAILED: "FAILED",
} as const;
export type MlHorizonLabelGenerationStatus =
  (typeof MlHorizonLabelGenerationStatus)[keyof typeof MlHorizonLabelGenerationStatus];

export interface MlHorizonLabelGenerationResult {
  lineageHash: string;
  generatedLabels: number;
  positiveLabels: number;
  normalLabels: number;
  maintenanceExcludedLabels: number;
  unresolvedLabels: number;
  unobservableRows: number;
}

export interface MlHorizonLabelGenerationResponse {
  jobId: string;
  datasetVersionId: string;
  status: MlHorizonLabelGenerationStatus;
  submittedAt: string;
  startedAt: string | null;
  completedAt: string | null;
  progress: number | null;
  message: string | null;
  failureReason: string | null;
  horizonDays: number;
  generationVersion: string;
  includePreventiveMaintenance: boolean;
  inputLineageHash: string;
  result: MlHorizonLabelGenerationResult | null;
}

export function listMlLabels(datasetVersionId: string) {
  return apiRequest<MlLabel[]>(
    `/analytics/ml/labels?datasetVersionId=${encodeURIComponent(datasetVersionId)}`,
  );
}

export function createMlLabel(body: {
  datasetVersionId: string;
  deviceId?: string | null;
  externalDeviceKey?: string | null;
  metricName?: string | null;
  labelStartAt: string;
  labelEndAt: string;
  label: MlLabelType;
  reason?: string | null;
}) {
  return apiRequest<MlLabel>("/analytics/ml/labels", {
    method: "POST",
    body: JSON.stringify(body),
  });
}

export function correctMlLabel(
  labelId: string,
  body: { label: MlLabelType; reason?: string | null },
) {
  return apiRequest<MlLabel>(`/analytics/ml/labels/${labelId}`, {
    method: "PUT",
    body: JSON.stringify(body),
  });
}

export function getMlLabelAudit(labelId: string) {
  return apiRequest<MlLabelAudit[]>(`/analytics/ml/labels/${labelId}/audit`);
}

export function deleteMlLabel(labelId: string, reason: string) {
  return apiRequest<MlLabel>(`/analytics/ml/labels/${labelId}/delete`, {
    method: "POST",
    body: JSON.stringify({ reason, force: false } satisfies MlLifecycleActionRequest),
  });
}

export function previewMlLabelLifecycle(labelId: string, action: typeof MlLifecycleAction.DELETE) {
  return apiRequest<MlLifecycleImpact>(
    `/analytics/ml/labels/${labelId}/lifecycle-impact?action=${action}`,
  );
}

export function generateHorizonLabels(body: {
  datasetVersionId: string;
  horizonDays: number;
  generationVersion?: string | null;
  includePreventiveMaintenance: boolean;
}) {
  return apiRequest<MlHorizonLabelGenerationResponse>("/analytics/ml/datasets/horizon-labels", {
    method: "POST",
    body: JSON.stringify(body),
  });
}

export function getHorizonLabelGenerationStatus(jobId: string) {
  return apiRequest<MlHorizonLabelGenerationResponse>(
    `/analytics/ml/datasets/horizon-labels/${jobId}`,
  );
}
