import { MlLifecycleStatusFilter } from "./mlLifecycleContract";
import {
  type MlLifecycleActionRequest,
  type MlLifecycleImpact,
  statusFilterQuery,
  type MlArchiveOrDelete,
  MlLifecycleAction,
} from "./mlLifecycleActionContract";
import { apiRequest } from "../api/client";

export const MlTrainingRunStatus = {
  QUEUED: "QUEUED",
  RUNNING: "RUNNING",
  SUCCEEDED: "SUCCEEDED",
  FAILED: "FAILED",
  CANCELED: "CANCELED",
  ARCHIVED: "ARCHIVED",
  DELETED: "DELETED",
} as const;
export type MlTrainingRunStatus = (typeof MlTrainingRunStatus)[keyof typeof MlTrainingRunStatus];

export interface MlTrainingRun {
  hyperparametersJson?: string | null;
  metricsJson?: string | null;
  id: string;
  accountId: string;
  datasetVersionId: string;
  featureSnapshotId: string | null;
  modelFamily: string;
  algorithm: string;
  status: MlTrainingRunStatus;
  evaluationMetricsJson: string | null;
  baselineMetricsJson: string | null;
  artifactUri: string | null;
  logSummary: string | null;
  failureReason: string | null;
  createdAt: string;
  startedAt: string | null;
  completedAt: string | null;
  leaseOwner?: string | null;
  leaseExpiresAt?: string | null;
  heartbeatAt?: string | null;
  cancellationRequested?: boolean;
  retryCount?: number;
  staleRecoveredAt?: string | null;
}

export const trainingPageSize = 100;

export function listTrainingRuns(
  statusFilter: MlLifecycleStatusFilter = MlLifecycleStatusFilter.DEFAULT,
  page = 0,
) {
  const query = new URLSearchParams(statusFilterQuery(statusFilter).replace(/^\?/, ""));
  if (page > 0) query.set("page", String(page));
  const suffix = query.size ? `?${query}` : "";
  return apiRequest<MlTrainingRun[]>(`/analytics/ml/training-runs${suffix}`);
}

export function getTrainingRun(id: string) {
  return apiRequest<MlTrainingRun>(`/analytics/ml/training-runs/${encodeURIComponent(id)}`);
}

export function createTrainingRun(body: {
  datasetVersionId: string;
  featureSnapshotId?: string | null;
  modelFamily: string;
  algorithm: string;
  failureHorizonDays?: number | null;
  minimumPositiveLabels?: number | null;
  minimumLabelCoverage?: number | null;
  hyperparametersJson: string;
}) {
  return apiRequest<MlTrainingRun>("/analytics/ml/training-runs", {
    method: "POST",
    body: JSON.stringify(body),
  });
}

export function cancelTrainingRun(runId: string) {
  return apiRequest<MlTrainingRun>(`/analytics/ml/training-runs/${runId}/cancel`, {
    method: "POST",
  });
}

export function retryTrainingRun(runId: string) {
  return apiRequest<MlTrainingRun>(`/analytics/ml/training-runs/${runId}/retry`, {
    method: "POST",
  });
}

export function archiveTrainingRun(runId: string, reason: string) {
  return trainingRunAction(runId, MlLifecycleAction.ARCHIVE, reason);
}

export function previewTrainingRunLifecycle(runId: string, action: MlArchiveOrDelete) {
  return apiRequest<MlLifecycleImpact>(
    `/analytics/ml/training-runs/${runId}/lifecycle-impact?action=${action}`,
  );
}

export function deleteTrainingRun(runId: string, reason: string) {
  return trainingRunAction(runId, MlLifecycleAction.DELETE, reason);
}

function trainingRunAction(runId: string, action: MlArchiveOrDelete, reason: string) {
  return apiRequest<MlTrainingRun>(`/analytics/ml/training-runs/${runId}/${action}`, {
    method: "POST",
    body: JSON.stringify({ reason, force: false } satisfies MlLifecycleActionRequest),
  });
}
