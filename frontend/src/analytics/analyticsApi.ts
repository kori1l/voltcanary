import type { FailureRiskBand, FailureRiskDriver } from "./predictionContract";
import { t } from "../i18n";
import {
  PredictionFallbackReason,
  PredictionPath,
  PredictionStatus,
  PredictionModelType,
  parsePredictionMetadata,
  predictionResponseSchema,
} from "./predictionContract";
import { z } from "zod";
import { apiRequest } from "../api/client";

export interface BaselineResponse {
  deviceId: string;
  metric: string;
  period: string;
  mean: number;
  median: number;
  p90: number;
  min: number;
  max: number;
  sampleCount: number;
  calculatedAt: string;
}

export interface AnomalyResponse {
  id: string;
  deviceId: string;
  type: string;
  severity: string;
  score: number;
  description: string;
  detectedAt: string;
}

export interface RiskResponse {
  deviceId: string;
  score: number;
  level: string;
  explanations: string[];
  calculatedAt: string;
}

export interface RecommendationResponse {
  id: string;
  deviceId: string;
  title: string;
  description: string;
  priority: string;
  createdAt: string;
}

export interface PredictionResponse {
  deviceId: string;
  modelVersionId?: string | null;
  modelFamily?: string | null;
  modelName: string;
  modelVersion: string;
  modelType?: PredictionModelType;
  modelStatus?: string;
  predictionStatus: PredictionStatus;
  policySource?: string | null;
  deploymentMode?: string | null;
  resolvedDeviceType?: string | null;
  canaryPercent?: number | null;
  canaryIncluded?: boolean | null;
  predictionPath?: PredictionPath | null;
  fallbackReason?: PredictionFallbackReason | null;
  shadowPrediction?: boolean;
  anomalyScore: number;
  degradationScore: number;
  failureRiskScore?: number | null;
  failureHorizonDays?: number | null;
  failureRiskBand?: FailureRiskBand | null;
  confidence: number;
  inputHash: string;
  riskDrivers?: FailureRiskDriver[];
  labelCoverage?: number | null;
  trainingDataWindow?: Record<string, unknown>;
  signals: Array<Record<string, unknown>>;
  explanations: string[];
  recommendedActions: string[];
  createdAt: string;
}

export interface FeatureSetResponse {
  id: string;
  deviceId: string;
  windowStart: string;
  windowEnd: string;
  features: Record<string, unknown>;
}

export interface RecalculateResponse {
  status: string;
  deviceId: string;
  jobId: string;
  baselineId: string | null;
  anomalyCount: number;
  riskScore: number;
  riskLevel: string;
  recommendationCount: number;
}

export const AnalyticsJobStatus = {
  PENDING: "PENDING",
  RUNNING: "RUNNING",
  COMPLETED: "COMPLETED",
  SKIPPED: "SKIPPED",
  FAILED: "FAILED",
  CANCELLED: "CANCELLED",
} as const;
export type AnalyticsJobStatus = (typeof AnalyticsJobStatus)[keyof typeof AnalyticsJobStatus];
export const AnalyticsJobType = { RECALCULATION: "RECALCULATION" } as const;
export type AnalyticsJobType = (typeof AnalyticsJobType)[keyof typeof AnalyticsJobType];

export interface AnalyticsJobResponse {
  id: string;
  deviceId: string;
  jobType: AnalyticsJobType;
  status: AnalyticsJobStatus;
  createdAt: string;
  startedAt: string | null;
  completedAt: string | null;
  errorMessage: string | null;
}

const analyticsJobStateSchema = z.object({
  status: z.enum(AnalyticsJobStatus),
  jobType: z.enum(AnalyticsJobType),
});

function parseAnalyticsJob(job: AnalyticsJobResponse): AnalyticsJobResponse {
  return { ...job, ...analyticsJobStateSchema.parse(job) };
}

export function recalculateAnalytics(deviceId: string) {
  return apiRequest<RecalculateResponse>(`/analytics/devices/${deviceId}/recalculate`, {
    method: "POST",
  });
}

export function getAnalyticsJobs(deviceId: string) {
  return apiRequest<AnalyticsJobResponse[]>(`/analytics/devices/${deviceId}/jobs`).then((jobs) =>
    jobs.map(parseAnalyticsJob),
  );
}

export function getAnalyticsJob(deviceId: string, jobId: string) {
  return apiRequest<AnalyticsJobResponse>(`/analytics/devices/${deviceId}/jobs/${jobId}`).then(
    parseAnalyticsJob,
  );
}

export function getDeviceBaseline(deviceId: string) {
  return apiRequest<BaselineResponse>(`/analytics/devices/${deviceId}/baseline`);
}

export function getDeviceAnomalies(deviceId: string) {
  return apiRequest<AnomalyResponse[]>(`/analytics/devices/${deviceId}/anomalies`);
}

export function getDeviceFeatures(deviceId: string) {
  return apiRequest<FeatureSetResponse[]>(`/analytics/devices/${deviceId}/features`);
}

export function getDeviceRisk(deviceId: string, signal?: AbortSignal) {
  return apiRequest<RiskResponse>(`/analytics/devices/${deviceId}/risk`, { signal });
}

export function getDeviceRecommendations(deviceId: string) {
  return apiRequest<RecommendationResponse[]>(`/analytics/devices/${deviceId}/recommendations`);
}

export function getLatestPrediction(deviceId: string) {
  return apiRequest<unknown>(`/analytics/devices/${deviceId}/predictions/latest`).then((value) => {
    const prediction = parsePredictionMetadata(predictionResponseSchema, value);
    if (prediction.deviceId !== deviceId)
      throw new Error(t("analytics.predictionMetadataInvalidResponse"));
    return prediction;
  });
}
