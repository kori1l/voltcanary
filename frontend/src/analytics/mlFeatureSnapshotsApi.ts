import {
  type MlLifecycleActionRequest,
  type MlLifecycleImpact,
  type MlArchiveOrDelete,
  MlLifecycleAction,
} from "./mlLifecycleActionContract";
import { apiRequest } from "../api/client";

export interface MlFeatureSnapshotResponse {
  id: string;
  accountId: string;
  datasetVersionId: string;
  featureSetVersion: string;
  codeConfigVersion: string;
  featureSchemaHash: string;
  featureDataHash: string | null;
  featureConfigHash: string | null;
  rowCount: number;
  rejectedRowCount: number;
  artifactUri: string;
  immutableRowReference: string | null;
  modelFamily: string | null;
  horizonDays: number | null;
  featureTemplateId: string | null;
  featureTemplateVersion: string | null;
  lifecycleStatus: string | null;
  createdAt: string;
}

export function generateFeatureSnapshot(body: {
  datasetVersionId: string;
  featureSetVersion: string;
  codeConfigVersion: string;
  rollingWindowSize: number;
  missingGapSeconds: number;
  enabledFeatureFamilies: string[];
  modelFamily?: string | null;
  horizonDays?: number | null;
  featureTemplateId?: string | null;
  featureTemplateVersion?: string | null;
}) {
  return apiRequest<MlFeatureSnapshotResponse>("/analytics/ml/datasets/feature-snapshots", {
    method: "POST",
    body: JSON.stringify(body),
  });
}

export function listFeatureSnapshots(datasetVersionId?: string) {
  const query = datasetVersionId ? `?datasetVersionId=${encodeURIComponent(datasetVersionId)}` : "";
  return apiRequest<MlFeatureSnapshotResponse[]>(
    `/analytics/ml/datasets/feature-snapshots${query}`,
  );
}

export function archiveFeatureSnapshot(featureSnapshotId: string, reason: string) {
  return featureSnapshotAction(featureSnapshotId, MlLifecycleAction.ARCHIVE, reason);
}

export function previewFeatureSnapshotLifecycle(
  featureSnapshotId: string,
  action: MlArchiveOrDelete,
) {
  return apiRequest<MlLifecycleImpact>(
    `/analytics/ml/datasets/feature-snapshots/${featureSnapshotId}/lifecycle-impact?action=${action}`,
  );
}

export function deleteFeatureSnapshot(featureSnapshotId: string, reason: string) {
  return featureSnapshotAction(featureSnapshotId, MlLifecycleAction.DELETE, reason);
}

function featureSnapshotAction(
  featureSnapshotId: string,
  action: MlArchiveOrDelete,
  reason: string,
) {
  return apiRequest<MlFeatureSnapshotResponse>(
    `/analytics/ml/datasets/feature-snapshots/${featureSnapshotId}/${action}`,
    {
      method: "POST",
      body: JSON.stringify({ reason, force: false } satisfies MlLifecycleActionRequest),
    },
  );
}
