import {
  MlDeploymentMode,
  MlDeploymentScope,
  mlResolvedPolicySchema,
} from "./mlDeploymentContract";
import { MlLifecycleStatusFilter } from "./mlLifecycleContract";
import {
  type MlLifecycleActionRequest,
  type MlLifecycleImpact,
  statusFilterQuery,
  MlLifecycleAction,
} from "./mlLifecycleActionContract";
import { parsePredictionMetadata } from "./predictionContract";
import { apiRequest } from "../api/client";

export interface MlDeploymentPolicy {
  id: string;
  accountId: string | null;
  scope: MlDeploymentScope;
  deviceId: string | null;
  deviceType: string | null;
  modelVersionId: string | null;
  mode: MlDeploymentMode;
  canaryPercent: number | null;
  fallbackEnabled: boolean;
  updatedBy: string | null;
  updatedAt: string;
}

export function listDeploymentPolicies(
  statusFilter: MlLifecycleStatusFilter = MlLifecycleStatusFilter.DEFAULT,
) {
  return apiRequest<MlDeploymentPolicy[]>(
    `/analytics/ml/deployment-policies${statusFilterQuery(statusFilter)}`,
  );
}

export function saveDeploymentPolicy(body: {
  scope: MlDeploymentScope;
  deviceId?: string | null;
  deviceType?: string | null;
  modelVersionId?: string | null;
  mode: MlDeploymentMode;
  canaryPercent?: number | null;
  fallbackEnabled: boolean;
  reason?: string | null;
}) {
  return apiRequest<MlDeploymentPolicy>("/analytics/ml/deployment-policies", {
    method: "POST",
    body: JSON.stringify(body),
  });
}

export function resolveDeploymentPolicy(deviceId: string, deviceType: string) {
  const params = new URLSearchParams();
  if (deviceId.trim()) {
    params.set("deviceId", deviceId.trim());
  }
  if (deviceType.trim()) {
    params.set("deviceType", deviceType.trim());
  }
  const query = params.toString();
  return apiRequest<unknown>(
    `/analytics/ml/deployment-policies/resolve${query ? `?${query}` : ""}`,
  ).then((value) => parsePredictionMetadata(mlResolvedPolicySchema, value));
}

export function disableDeploymentPolicy(policyId: string, reason: string) {
  return deploymentPolicyAction(policyId, MlLifecycleAction.DISABLE, reason);
}

export function previewDeploymentPolicyLifecycle(
  policyId: string,
  action: typeof MlLifecycleAction.DISABLE | typeof MlLifecycleAction.DELETE,
) {
  return apiRequest<MlLifecycleImpact>(
    `/analytics/ml/deployment-policies/${policyId}/lifecycle-impact?action=${action}`,
  );
}

export function deleteDeploymentPolicy(policyId: string, reason: string) {
  return deploymentPolicyAction(policyId, MlLifecycleAction.DELETE, reason);
}

function deploymentPolicyAction(
  policyId: string,
  action: typeof MlLifecycleAction.DISABLE | typeof MlLifecycleAction.DELETE,
  reason: string,
) {
  return apiRequest<MlDeploymentPolicy>(`/analytics/ml/deployment-policies/${policyId}/${action}`, {
    method: "POST",
    body: JSON.stringify({ reason, force: false } satisfies MlLifecycleActionRequest),
  });
}
