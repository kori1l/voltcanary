import { MlLifecycleStatusFilter } from "./mlLifecycleContract";
import {
  type MlLifecycleActionRequest,
  type MlLifecycleImpact,
  statusFilterQuery,
  MlLifecycleAction,
} from "./mlLifecycleActionContract";
import { mlModelVersionSchema, parseMlModelResponse } from "./mlModelContract";
import { apiRequest } from "../api/client";
import { t } from "../i18n";

export async function listMlModels(
  statusFilter: MlLifecycleStatusFilter = MlLifecycleStatusFilter.DEFAULT,
) {
  const models = await apiRequest<unknown>(
    `/analytics/ml/models${statusFilterQuery(statusFilter)}`,
  );
  if (!Array.isArray(models))
    throw new Error(t("analytics.modelInventoryUnavailableInvalidListResponse"));
  return parseMlModelResponse(mlModelVersionSchema.array(), models);
}

export function approveMlModel(modelVersionId: string, reason: string) {
  return modelAction(modelVersionId, MlLifecycleAction.APPROVE, reason);
}

export function rejectMlModel(modelVersionId: string, reason: string) {
  return modelAction(modelVersionId, MlLifecycleAction.REJECT, reason);
}

export function archiveMlModel(modelVersionId: string, reason: string) {
  return modelAction(modelVersionId, MlLifecycleAction.ARCHIVE, reason);
}

export function deleteMlModel(modelVersionId: string, reason: string) {
  return modelAction(modelVersionId, MlLifecycleAction.DELETE, reason);
}

export function previewMlModelLifecycle(
  modelVersionId: string,
  action: typeof MlLifecycleAction.DELETE,
) {
  return apiRequest<MlLifecycleImpact>(
    `/analytics/ml/models/${modelVersionId}/lifecycle-impact?action=${action}`,
  );
}

async function modelAction(
  modelVersionId: string,
  action: Exclude<MlLifecycleAction, typeof MlLifecycleAction.DISABLE>,
  reason: string,
) {
  const response = await apiRequest<unknown>(`/analytics/ml/models/${modelVersionId}/${action}`, {
    method: "POST",
    body: JSON.stringify({ reason, force: false } satisfies MlLifecycleActionRequest),
  });
  const model = parseMlModelResponse(mlModelVersionSchema, response);
  if (model.id !== modelVersionId) throw new Error(t("analytics.modelMetadataInvalidResponse"));
  return model;
}
