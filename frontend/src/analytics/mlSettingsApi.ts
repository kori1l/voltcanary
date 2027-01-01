import { t } from "../i18n";
import { apiRequest } from "../api/client";

export const PredictionMode = {
  MODEL_ONLY: "MODEL_ONLY",
  MODEL_OR_BASELINE_HEURISTIC: "MODEL_OR_BASELINE_HEURISTIC",
  RULE_BASED_ONLY: "RULE_BASED_ONLY",
} as const;
export type PredictionMode = (typeof PredictionMode)[keyof typeof PredictionMode];
export const MaintenanceMlBehavior = {
  SUPPRESS_ML: "SUPPRESS_ML",
  REDUCE_CONFIDENCE: "REDUCE_CONFIDENCE",
} as const;
export type MaintenanceMlBehavior =
  (typeof MaintenanceMlBehavior)[keyof typeof MaintenanceMlBehavior];
export const MlSettingsSource = {
  DEFAULT: "DEFAULT",
  ACCOUNT: "ACCOUNT",
  INHERITED: "INHERITED",
  DEVICE_OVERRIDE: "DEVICE_OVERRIDE",
} as const;
export type MlSettingsSource = (typeof MlSettingsSource)[keyof typeof MlSettingsSource];
export interface MlSettingsValues {
  mlEnabled: boolean;
  predictionMode: PredictionMode;
  confidenceWarningThreshold: number;
  maintenanceBehavior: MaintenanceMlBehavior;
  explanationsVisible: boolean;
}
export interface MlSettingsResponse extends MlSettingsValues {
  accountId: string;
  deviceId: string | null;
  source: MlSettingsSource;
  updatedAt: string | null;
}
export const getAccountMlSettings = () => apiRequest<MlSettingsResponse>("/analytics/ml-settings");
export const saveAccountMlSettings = (body: MlSettingsValues) =>
  apiRequest<MlSettingsResponse>("/analytics/ml-settings", {
    method: "PUT",
    body: JSON.stringify(body),
  });
export const getDeviceMlSettings = (deviceId: string) =>
  apiRequest<MlSettingsResponse>(`/analytics/ml-settings/devices/${deviceId}`);
export const saveDeviceMlSettings = (deviceId: string, body: MlSettingsValues) =>
  apiRequest<MlSettingsResponse>(`/analytics/ml-settings/devices/${deviceId}`, {
    method: "PUT",
    body: JSON.stringify(body),
  });
export const clearDeviceMlSettings = (deviceId: string) =>
  apiRequest<void>(`/analytics/ml-settings/devices/${deviceId}`, { method: "DELETE" });

export function safeMlError(error: unknown) {
  const message = normalizeApiError(
    error instanceof Error ? error.message : t("analytics.mlSettingsRequestFailed"),
  );
  return /https?:|stack|exception|localhost/i.test(message)
    ? t("features.mlSettingsAreTemporarilyUnavailableTryAgainLater")
    : message;
}

function normalizeApiError(message: string) {
  const trimmed = message.trim();
  if (!trimmed) {
    return t("analytics.mlSettingsRequestFailed");
  }
  if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
    try {
      const parsed = JSON.parse(trimmed) as {
        error?: string;
        message?: string;
        path?: string;
        status?: number;
      };
      const summary = parsed.message ?? parsed.error;
      if (summary) {
        return parsed.path
          ? t("analytics.valueForValue", { value0: summary, value1: parsed.path })
          : summary;
      }
      if (parsed.status) {
        return parsed.path
          ? t("analytics.requestFailedWithStatusValueForValue", {
              value0: parsed.status,
              value1: parsed.path,
            })
          : t("analytics.requestFailedWithStatusValue", { value0: parsed.status });
      }
    } catch {
      return trimmed;
    }
  }
  return trimmed.length > 220 ? `${trimmed.slice(0, 217)}...` : trimmed;
}
