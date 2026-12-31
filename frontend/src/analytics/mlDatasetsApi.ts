import { MlLifecycleStatusFilter } from "./mlLifecycleContract";
import { MlModelFamily } from "./mlModelContract";
import {
  type MlLifecycleActionRequest,
  type MlLifecycleImpact,
  statusFilterQuery,
  type MlArchiveOrDelete,
  MlLifecycleAction,
} from "./mlLifecycleActionContract";
import {
  MlTrainingSplitStrategy,
  type MlDatasetSummary,
  type MlDatasetDetail,
  type MlExternalImportResponse,
  type MlInternalDatasetResponse,
} from "./mlDatasetContract";
import {
  MlMetricSelectionMode,
  type MlDatasetWorkbenchPreviewRequest,
  type MlDatasetWorkbenchPreviewResponse,
} from "./mlDatasetPreviewContract";
import { apiRequest } from "../api/client";

export const datasetPageSize = 100;

export function listMlDatasets(
  statusFilter: MlLifecycleStatusFilter = MlLifecycleStatusFilter.DEFAULT,
  page = 0,
) {
  const query = new URLSearchParams(statusFilterQuery(statusFilter).replace(/^\?/, ""));
  query.set("page", String(page));
  query.set("size", String(datasetPageSize));
  return apiRequest<MlDatasetSummary[]>(`/analytics/ml/datasets?${query}`);
}

export function getMlDatasetVersion(datasetVersionId: string) {
  return apiRequest<MlDatasetDetail>(`/analytics/ml/datasets/versions/${datasetVersionId}`);
}

export function createInternalTelemetryDataset(body: {
  name: string;
  description?: string | null;
  deviceIds: string[];
  deviceType?: string | null;
  deviceMetadata?: Record<string, string>;
  metrics: string[];
  from: string;
  to: string;
  splitStrategy: MlTrainingSplitStrategy;
  splitConfigJson?: string | null;
  featureConfigVersion: string;
  minSamplesPerMetric: number;
  maxSamplingGapSeconds: number;
  previewId?: string | null;
  previewHash?: string | null;
  modelFamily?: MlModelFamily | null;
  horizonDays?: number | null;
  metricSelectionMode?: MlMetricSelectionMode | null;
}) {
  return apiRequest<MlInternalDatasetResponse>("/analytics/ml/datasets/internal-telemetry", {
    method: "POST",
    body: JSON.stringify(body),
  });
}

export function previewInternalTelemetryDataset(body: MlDatasetWorkbenchPreviewRequest) {
  return apiRequest<MlDatasetWorkbenchPreviewResponse>(
    "/analytics/ml/datasets/internal-telemetry/preview",
    {
      method: "POST",
      body: JSON.stringify(body),
    },
  );
}

export function importMlDataset(
  kind: "csv" | "jsonl",
  file: File,
  mapping: Record<string, unknown>,
  datasetName: string,
  description: string,
) {
  const form = new FormData();
  form.set("file", file);
  form.set("mappingJson", JSON.stringify(mapping));
  if (datasetName.trim()) {
    form.set("datasetName", datasetName.trim());
  }
  if (description.trim()) {
    form.set("description", description.trim());
  }
  return apiRequest<MlExternalImportResponse>(`/analytics/ml/datasets/external-${kind}`, {
    method: "POST",
    body: form,
  });
}

export function archiveMlDatasetVersion(datasetVersionId: string, reason: string) {
  return datasetVersionAction(datasetVersionId, MlLifecycleAction.ARCHIVE, reason);
}

export function previewMlDatasetVersionLifecycle(
  datasetVersionId: string,
  action: MlArchiveOrDelete,
) {
  return apiRequest<MlLifecycleImpact>(
    `/analytics/ml/datasets/versions/${datasetVersionId}/lifecycle-impact?action=${action}`,
  );
}

export function deleteMlDatasetVersion(datasetVersionId: string, reason: string) {
  return datasetVersionAction(datasetVersionId, MlLifecycleAction.DELETE, reason);
}

function datasetVersionAction(datasetVersionId: string, action: MlArchiveOrDelete, reason: string) {
  return apiRequest<MlDatasetSummary>(
    `/analytics/ml/datasets/versions/${datasetVersionId}/${action}`,
    {
      method: "POST",
      body: JSON.stringify({ reason, force: false } satisfies MlLifecycleActionRequest),
    },
  );
}
