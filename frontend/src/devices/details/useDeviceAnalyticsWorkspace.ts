import { isOneOf } from "../../shared/valueMembership";
import { AnalyticsJobStatus } from "../../analytics/analyticsApi";
import { AnalyticsJobType } from "../../analytics/analyticsApi";
import { useTranslation } from "react-i18next";
import { useRef, useState } from "react";
import {
  AnomalyResponse,
  AnalyticsJobResponse,
  BaselineResponse,
  getAnalyticsJob,
  getDeviceAnomalies,
  getDeviceBaseline,
  getDeviceRecommendations,
  getDeviceRisk,
  getLatestPrediction,
  PredictionResponse,
  recalculateAnalytics,
  RecommendationResponse,
  RiskResponse,
} from "../../analytics/analyticsApi";
import { delay } from "./deviceDetailsFormatting";
import { useSectionResource } from "../../components/useSectionResource";

const ANALYTICS_POLL_MAX_ATTEMPTS = 12;
const ANALYTICS_POLL_INTERVAL_MS = 1000;

export function useDeviceAnalyticsWorkspace(deviceId: string | undefined) {
  const { t } = useTranslation();
  const baselineSection = useSectionResource<BaselineResponse>(deviceId);
  const riskSection = useSectionResource<RiskResponse>(deviceId);
  const anomaliesSection = useSectionResource<AnomalyResponse[]>(deviceId);
  const recommendationsSection = useSectionResource<RecommendationResponse[]>(deviceId);
  const predictionSection = useSectionResource<PredictionResponse>(deviceId);
  const baseline = baselineSection.data;
  const risk = riskSection.data;
  const anomalies = anomaliesSection.data ?? [];
  const recommendations = recommendationsSection.data ?? [];
  const prediction = predictionSection.data;
  const [analyticsJob, setAnalyticsJob] = useState<AnalyticsJobResponse | null>(null);
  const [isRecalculating, setIsRecalculating] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const recalculationPending = useRef(false);

  async function loadAnalytics(currentDeviceId = deviceId) {
    if (!currentDeviceId) {
      return null;
    }
    const [, riskResponse] = await Promise.all([
      baselineSection.load(() => getDeviceBaseline(currentDeviceId)),
      riskSection.load(() => getDeviceRisk(currentDeviceId)),
      anomaliesSection.load(
        () => getDeviceAnomalies(currentDeviceId),
        (data) => !data.length,
      ),
      recommendationsSection.load(
        () => getDeviceRecommendations(currentDeviceId),
        (data) => !data.length,
      ),
      predictionSection.load(() => getLatestPrediction(currentDeviceId)),
    ]);
    return riskResponse;
  }

  async function enqueueAndWaitForAnalyticsJob(currentDeviceId = deviceId) {
    if (!currentDeviceId) {
      return null;
    }
    const response = await recalculateAnalytics(currentDeviceId);
    if (!response.jobId) {
      return null;
    }
    let job: AnalyticsJobResponse = {
      id: response.jobId,
      deviceId: currentDeviceId,
      jobType: AnalyticsJobType.RECALCULATION,
      status: AnalyticsJobStatus.PENDING,
      createdAt: new Date().toISOString(),
      startedAt: null,
      completedAt: null,
      errorMessage: null,
    };
    setAnalyticsJob(job);
    job = await getAnalyticsJob(currentDeviceId, response.jobId).catch(() => job);
    if (job) {
      setAnalyticsJob(job);
    }
    for (
      let attempt = 0;
      attempt < ANALYTICS_POLL_MAX_ATTEMPTS &&
      job &&
      isOneOf(job.status, [AnalyticsJobStatus.PENDING, AnalyticsJobStatus.RUNNING]);
      attempt += 1
    ) {
      await delay(ANALYTICS_POLL_INTERVAL_MS);
      job = await getAnalyticsJob(currentDeviceId, response.jobId).catch(() => job);
      if (job) {
        setAnalyticsJob(job);
      }
    }
    if (job?.status === AnalyticsJobStatus.FAILED) {
      throw new Error(job.errorMessage ?? t("devices.analyticsRecalculationFailed"));
    }
    return job;
  }

  async function recalculateDeviceAnalytics() {
    if (
      !deviceId ||
      recalculationPending.current ||
      (analyticsJob &&
        isOneOf(analyticsJob.status, [AnalyticsJobStatus.PENDING, AnalyticsJobStatus.RUNNING]))
    ) {
      return;
    }
    setIsRecalculating(true);
    recalculationPending.current = true;
    setError(null);
    try {
      await enqueueAndWaitForAnalyticsJob(deviceId);
      await loadAnalytics(deviceId);
    } catch (requestError) {
      setError(
        requestError instanceof Error ? requestError.message : t("devices.failedToRecalculateRisk"),
      );
    } finally {
      setIsRecalculating(false);
      recalculationPending.current = false;
    }
  }

  async function refreshAnalyticsJob() {
    if (!deviceId || !analyticsJob) return;
    try {
      setAnalyticsJob(await getAnalyticsJob(deviceId, analyticsJob.id));
      setError(null);
    } catch (error) {
      setError(
        error instanceof Error
          ? error.message
          : t("devices.jobStatusUnavailableRetainingLastKnownState"),
      );
    }
  }

  return {
    sections: [
      { label: t("devices.baseline"), resource: baselineSection },
      { label: t("devices.risk"), resource: riskSection },
      { label: t("devices.anomalies2"), resource: anomaliesSection },
      { label: t("devices.recommendations"), resource: recommendationsSection },
      { label: t("devices.prediction2"), resource: predictionSection },
    ],
    baseline,
    risk,
    anomalies,
    recommendations,
    prediction,
    analyticsJob,
    isRecalculating,
    error,
    setError,
    loadAnalytics,
    enqueueAndWaitForAnalyticsJob,
    recalculateDeviceAnalytics,
    refreshAnalyticsJob,
  };
}
