import { z } from "zod";
import { t } from "../i18n";
import { canonicalGuidSchema } from "../shared/protocolSchemas";
import type { PredictionResponse } from "./analyticsApi";

export const FailureRiskBand = {
  LOW: "LOW",
  MEDIUM: "MEDIUM",
  HIGH: "HIGH",
  CRITICAL: "CRITICAL",
} as const;
export type FailureRiskBand = (typeof FailureRiskBand)[keyof typeof FailureRiskBand];
export const RiskDriverDirection = {
  INCREASES_RISK: "increases_risk",
  DECREASES_RISK: "decreases_risk",
  MODEL_IMPORTANCE: "model_importance",
} as const;
export type RiskDriverDirection = (typeof RiskDriverDirection)[keyof typeof RiskDriverDirection];
export const failureRiskDriverSchema = z.strictObject({
  feature: z.string().refine((value) => value.trim().length > 0),
  value: z.number(),
  weight: z.number(),
  contribution: z.number(),
  direction: z.enum(RiskDriverDirection),
});
export type FailureRiskDriver = z.infer<typeof failureRiskDriverSchema>;

export const MlRuntimeModelType = {
  BASELINE_HEURISTIC: "baseline_heuristic",
  TRAINED_TABULAR_ANOMALY: "trained_tabular_anomaly",
  TRAINED_FAILURE_PREDICTION: "trained_failure_prediction",
} as const;
export const PredictionModelType = { ...MlRuntimeModelType, NONE: "" } as const;
export type PredictionModelType = (typeof PredictionModelType)[keyof typeof PredictionModelType];

export const MlInferenceStatus = {
  BASELINE_HEURISTIC: "BASELINE_HEURISTIC",
  TRAINED_MODEL: "TRAINED_MODEL",
  FEATURE_SCHEMA_MISMATCH: "FEATURE_SCHEMA_MISMATCH",
  FEATURES_UNAVAILABLE: "FEATURES_UNAVAILABLE",
  INSUFFICIENT_DATA: "INSUFFICIENT_DATA",
  MODEL_UNAVAILABLE: "MODEL_UNAVAILABLE",
  MODEL_INCOMPATIBLE: "MODEL_INCOMPATIBLE",
  INSUFFICIENT_LABELS: "INSUFFICIENT_LABELS",
} as const;
export const PredictionAvailability = {
  DISABLED: "DISABLED",
  CANARY_NOT_INCLUDED: "CANARY_NOT_INCLUDED",
  INCOMPATIBLE_MODEL: "INCOMPATIBLE_MODEL",
  SUPPRESSED_MAINTENANCE: "SUPPRESSED_MAINTENANCE",
  UNAVAILABLE: "UNAVAILABLE",
  AVAILABLE: "AVAILABLE",
} as const;
export const PredictionStatus = {
  ...MlInferenceStatus,
  ...PredictionAvailability,
  SHADOW: "SHADOW",
} as const;
export type PredictionStatus = (typeof PredictionStatus)[keyof typeof PredictionStatus];
const evidenceStatuses: ReadonlySet<PredictionStatus> = new Set([
  MlInferenceStatus.TRAINED_MODEL,
  MlInferenceStatus.BASELINE_HEURISTIC,
]);
export function hasInferenceEvidence(status: PredictionStatus): boolean {
  return evidenceStatuses.has(status);
}

export const PredictionFallbackReason = {
  NONE: "",
  BASELINE_HEURISTIC_FALLBACK: "BASELINE_HEURISTIC_FALLBACK",
  POLICY_DISABLED: "POLICY_DISABLED",
  ACCOUNT_UNKNOWN: "ACCOUNT_UNKNOWN",
  ML_DISABLED: "ML_DISABLED",
  CANARY_NOT_INCLUDED: "CANARY_NOT_INCLUDED",
  INCOMPATIBLE_DEVICE_TYPE: "INCOMPATIBLE_DEVICE_TYPE",
  INCOMPATIBLE_FEATURE_SCHEMA: "INCOMPATIBLE_FEATURE_SCHEMA",
  MAINTENANCE_SUPPRESSED: "MAINTENANCE_SUPPRESSED",
  ML_UNAVAILABLE_OR_BASELINE_FALLBACK: "ML_UNAVAILABLE_OR_BASELINE_FALLBACK",
} as const;
export type PredictionFallbackReason =
  (typeof PredictionFallbackReason)[keyof typeof PredictionFallbackReason];
export const PredictionPath = {
  SHADOW: "SHADOW",
  ACTIVE: "ACTIVE",
  CANARY: "CANARY",
  DISABLED: "DISABLED",
  FALLBACK: "FALLBACK",
} as const;
export type PredictionPath = (typeof PredictionPath)[keyof typeof PredictionPath];

export const predictionResponseSchema: z.ZodType<PredictionResponse> = z.object({
  deviceId: canonicalGuidSchema,
  modelVersionId: z.string(),
  modelFamily: z.string(),
  modelName: z.string(),
  modelVersion: z.string(),
  modelType: z.enum(PredictionModelType),
  modelStatus: z.string(),
  predictionStatus: z.enum(PredictionStatus),
  policySource: z.string(),
  deploymentMode: z.string(),
  resolvedDeviceType: z.string(),
  canaryPercent: z.int32().nullable(),
  canaryIncluded: z.boolean().nullable(),
  predictionPath: z.enum(PredictionPath),
  fallbackReason: z.enum(PredictionFallbackReason),
  shadowPrediction: z.boolean(),
  anomalyScore: z.number(),
  degradationScore: z.number(),
  failureRiskScore: z.number().nullable(),
  failureHorizonDays: z.int32().nullable(),
  failureRiskBand: z.enum(FailureRiskBand).nullable(),
  confidence: z.number(),
  inputHash: z.string(),
  riskDrivers: z.array(failureRiskDriverSchema),
  labelCoverage: z.number().nullable(),
  trainingDataWindow: z.record(z.string(), z.unknown()),
  signals: z.array(z.record(z.string(), z.unknown())),
  explanations: z.array(z.string()),
  recommendedActions: z.array(z.string()),
  createdAt: z.iso.datetime(),
});

export function parsePredictionMetadata<T>(schema: z.ZodType<T>, value: unknown): T {
  const parsed = schema.safeParse(value);
  if (!parsed.success) throw new Error(t("analytics.predictionMetadataInvalidResponse"));
  return parsed.data;
}
