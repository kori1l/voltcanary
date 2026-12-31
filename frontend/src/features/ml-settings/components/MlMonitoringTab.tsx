import { PredictionPath, hasInferenceEvidence } from "../../../analytics/predictionContract";
import { predictionFallbackLabel, predictionPathLabel } from "../model/predictionPresentation";
import { MlDatasetStatus, type MlDatasetSummary } from "../../../analytics/mlDatasetContract";
import { MlTrainingRunStatus, type MlTrainingRun } from "../../../analytics/mlTrainingApi";
import { MlModelStatus, type MlModelVersion } from "../../../analytics/mlModelContract";
import { MlDeploymentMode } from "../../../analytics/mlDeploymentContract";
import type { MlDeploymentPolicy } from "../../../analytics/mlDeploymentPoliciesApi";
import { useTranslation } from "react-i18next";
import { statusText, formatCanaryState } from "../model/mlConsolePresentation";
import { MlStatus } from "./MlPredictionStatus";
import { useMemo } from "react";
import { PredictionResponse } from "../../../analytics/analyticsApi";

export function MlMonitoringTab(props: {
  dataAvailable?: {
    datasets: boolean;
    models: boolean;
    policies: boolean;
    trainingRuns: boolean;
  };
  datasets: MlDatasetSummary[];
  deviceId: string;
  models: MlModelVersion[];
  policies: MlDeploymentPolicy[];
  prediction: PredictionResponse | null;
  statusError: string | null;
  trainingRuns: MlTrainingRun[];
}) {
  const { t } = useTranslation();
  const stats = useMemo(() => {
    const failedRuns = props.trainingRuns.filter(
      (run) => run.status === MlTrainingRunStatus.FAILED,
    ).length;
    const fallbackPolicies = props.policies.filter((policy) => policy.fallbackEnabled).length;
    const readyDatasets = props.datasets.filter(
      (dataset) => dataset.status === MlDatasetStatus.READY,
    ).length;
    const activeModels = props.models.filter(
      (model) => model.status === MlModelStatus.ACTIVE,
    ).length;
    const fallbackRate =
      props.policies.length === 0
        ? null
        : Math.round((fallbackPolicies / props.policies.length) * 100);
    const errorRate =
      props.trainingRuns.length === 0
        ? null
        : Math.round((failedRuns / props.trainingRuns.length) * 100);
    const predictionQuality =
      props.prediction &&
      Number.isFinite(props.prediction.confidence) &&
      hasInferenceEvidence(props.prediction.predictionStatus)
        ? Math.round(props.prediction.confidence * 100)
        : null;
    const latencyStatus = t("features.noLatencyMeasurementIsExposedByThisApi");
    const driftStatus =
      activeModels > 0 && readyDatasets > 0
        ? t("features.watchFeatureHashChanges")
        : t("features.insufficientModelBaseline");
    const deploymentPath = predictionPathLabel(props.prediction?.predictionPath);
    const canaryState =
      props.prediction?.canaryIncluded === true
        ? t("features.included")
        : props.prediction?.canaryIncluded === false
          ? t("features.excluded2")
          : t("features.nA");
    return {
      activeModels,
      canaryState,
      deploymentPath,
      driftStatus,
      errorRate,
      failedRuns,
      fallbackPolicies,
      fallbackRate,
      latencyStatus,
      predictionQuality,
      readyDatasets,
    };
  }, [props.datasets, props.models, props.policies, props.prediction, props.trainingRuns, t]);

  return (
    <div className="ml-workflow-grid">
      <section className="panel">
        <h2>{t("features.mlOperationsSnapshot")}</h2>
        <div className="ml-stat-grid">
          <article>
            <span>{t("features.readyDatasetsLoaded")}</span>
            <strong>
              {props.dataAvailable?.datasets === false
                ? t("aiAgent.unavailable")
                : stats.readyDatasets}
            </strong>
          </article>
          <article>
            <span>{t("features.activeModelsLoaded")}</span>
            <strong>
              {props.dataAvailable?.models === false
                ? t("aiAgent.unavailable")
                : stats.activeModels}
            </strong>
          </article>
          <article>
            <span>{t("features.fallbackEnabledPolicies")}</span>
            <strong>
              {props.dataAvailable?.policies === false || stats.fallbackRate === null
                ? t("aiAgent.unavailable")
                : `${stats.fallbackPolicies} / ${props.policies.length} (${stats.fallbackRate}%)`}
            </strong>
            <small>
              {t("features.configurationShareInLoadedScopesRuntimeFallbackFrequencyUnavailable")}
            </small>
          </article>
          <article>
            <span>{t("features.failedTrainingRuns")}</span>
            <strong>
              {props.dataAvailable?.trainingRuns === false || stats.errorRate === null
                ? t("aiAgent.unavailable")
                : `${stats.failedRuns} / ${props.trainingRuns.length} (${stats.errorRate}%)`}
            </strong>
            <small>{t("features.loadedLifecycleRecordsAllReturnedDates")}</small>
          </article>
          <article>
            <span>{t("features.predictionConfidence")}</span>
            <strong>
              {stats.predictionQuality === null
                ? t("aiAgent.unavailable")
                : `${stats.predictionQuality}%`}
            </strong>
            <small>{props.prediction?.createdAt ?? t("features.noPredictionObservation")}</small>
          </article>
          <article>
            <span>{t("features.inferenceLatency")}</span>
            <strong>{t("aiAgent.unavailable")}</strong>
          </article>
          <article>
            <span>{t("features.deploymentPath")}</span>
            <strong>{stats.deploymentPath}</strong>
          </article>
          <article>
            <span>{t("components.canary")}</span>
            <strong>{stats.canaryState}</strong>
          </article>
        </div>
        <div className="ml-readout">
          <strong>{t("features.drift")}</strong>
          <span>{stats.driftStatus}</span>
        </div>
        <div className="ml-readout">
          <strong>{t("features.latency")}</strong>
          <span>{stats.latencyStatus}</span>
        </div>
        <div className="ml-readout">
          <strong>{t("features.fallbackPolicies")}</strong>
          <span>
            {props.dataAvailable?.policies === false
              ? t("features.unavailablePolicyEvidence")
              : t("features.valuePolicyScopesHaveBaselineFallbackEnabled", {
                  value0: stats.fallbackPolicies,
                })}
          </span>
        </div>
        <div className="ml-readout">
          <strong>{t("features.trainingErrors")}</strong>
          <span>
            {props.dataAvailable?.trainingRuns === false
              ? t("features.unavailableTrainingEvidence")
              : t("features.valueFailedRunsInTheCurrentList", { value0: stats.failedRuns })}
          </span>
        </div>
        <h3>{t("features.deploymentComparison")}</h3>
        <dl className="ml-model-metric-grid">
          <div>
            <dt>{t("features.active2")}</dt>
            <dd>
              {props.prediction?.predictionPath === PredictionPath.ACTIVE
                ? statusText(props.prediction.predictionStatus)
                : t("features.noActivePathInLatestTrace")}
            </dd>
          </div>
          <div>
            <dt>{t("features.shadow")}</dt>
            <dd>
              {props.prediction?.shadowPrediction
                ? statusText(props.prediction.predictionStatus)
                : t("features.storedSeparatelyFromLatestActive")}
            </dd>
          </div>
          <div>
            <dt>{t("components.canary")}</dt>
            <dd>
              {props.prediction?.deploymentMode === MlDeploymentMode.CANARY
                ? formatCanaryState(props.prediction)
                : t("features.noCanaryPolicyInLatestTrace")}
            </dd>
          </div>
          <div>
            <dt>{t("features.fallback")}</dt>
            <dd>
              {props.prediction
                ? props.prediction.predictionPath === PredictionPath.FALLBACK
                  ? predictionFallbackLabel(props.prediction.fallbackReason)
                  : t("features.notUsedInThisTrace")
                : t("features.noPredictionTrace")}
            </dd>
          </div>
        </dl>
      </section>
      <MlStatus
        deviceMode={Boolean(props.deviceId)}
        error={props.statusError}
        prediction={props.prediction}
      />
    </div>
  );
}
