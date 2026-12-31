import { MlSnapshotLifecycleStatus } from "../../../analytics/mlLifecycleContract";
import { MlInferenceStatus } from "../../../analytics/predictionContract";
import { isOneOf } from "../../../shared/valueMembership";
import { MlDatasetStatus, type MlDatasetSummary } from "../../../analytics/mlDatasetContract";
import { MlTrainingRunStatus, type MlTrainingRun } from "../../../analytics/mlTrainingApi";
import {
  MlModelStatus,
  MlModelFamily,
  type MlModelVersion,
} from "../../../analytics/mlModelContract";
import { MlDeploymentMode, MlDeploymentScope } from "../../../analytics/mlDeploymentContract";
import { MlLabelType, type MlLabel } from "../../../analytics/mlLabelsApi";
import type { MlDeploymentPolicy } from "../../../analytics/mlDeploymentPoliciesApi";
import type { MlFeatureSnapshotResponse } from "../../../analytics/mlFeatureSnapshotsApi";
import { t } from "../../../i18n";
import type { PredictionResponse } from "../../../analytics/analyticsApi";
import type {
  DatasetPipelineStep,
  DatasetWorkbenchModelFamily,
} from "../../ml-datasets/model/datasetWorkbench.types";

export interface PipelineContext {
  accountId: string | null;
  deviceId: string | null;
  deviceType: string | null;
  datasetVersionId: string;
  family: DatasetWorkbenchModelFamily;
  horizonDays: number | null;
  snapshotId: string;
  runId: string;
  modelId: string;
  policyId: string;
}
export const initialPipelineContext = (): PipelineContext => ({
  accountId: null,
  deviceId: null,
  deviceType: null,
  datasetVersionId: "",
  family: MlModelFamily.ANOMALY_DETECTION,
  horizonDays: null,
  snapshotId: "",
  runId: "",
  modelId: "",
  policyId: "",
});
export interface PipelineEvidence {
  datasets: MlDatasetSummary[];
  snapshots: MlFeatureSnapshotResponse[];
  runs: MlTrainingRun[];
  models: MlModelVersion[];
  policies: MlDeploymentPolicy[];
  labels: MlLabel[] | null;
  datasetDeviceIds: string[] | null;
  prediction: PredictionResponse | null;
}

export function selectedPipelineSteps(
  context: PipelineContext,
  evidence: PipelineEvidence,
): DatasetPipelineStep[] {
  const step = (
    id: string,
    label: string,
    status: DatasetPipelineStep["status"],
    detail: string,
  ): DatasetPipelineStep => ({ id, label, status, detail });
  const dataset = evidence.datasets.find(
    (item) => item.datasetVersionId === context.datasetVersionId,
  );
  const snapshot = evidence.snapshots.find((item) => item.id === context.snapshotId);
  const run = evidence.runs.find((item) => item.id === context.runId);
  const model = evidence.models.find((item) => item.id === context.modelId);
  const policy = evidence.policies.find((item) => item.id === context.policyId);
  const failure = context.family === MlModelFamily.FAILURE_PREDICTION;
  const accountMatches = (accountId: string | null | undefined) =>
    Boolean(context.accountId && accountId === context.accountId);
  const horizonValid = !failure || Boolean(context.horizonDays && context.horizonDays > 0);
  let runHorizonCompatible = true;
  if (failure && run?.hyperparametersJson) {
    try {
      const parameters = JSON.parse(run.hyperparametersJson) as { failureHorizonDays?: number };
      if (parameters.failureHorizonDays !== undefined)
        runHorizonCompatible = parameters.failureHorizonDays === context.horizonDays;
    } catch {
      runHorizonCompatible = false;
    }
  }
  const datasetCompatible = Boolean(
    dataset &&
    accountMatches(dataset.accountId) &&
    (!context.deviceId || evidence.datasetDeviceIds?.includes(context.deviceId)),
  );
  const snapshotCompatible = Boolean(
    snapshot &&
    datasetCompatible &&
    dataset?.status === MlDatasetStatus.READY &&
    snapshot.datasetVersionId === context.datasetVersionId &&
    accountMatches(snapshot.accountId) &&
    snapshot.modelFamily === context.family &&
    horizonValid &&
    (!failure || snapshot.horizonDays === context.horizonDays) &&
    snapshot.lifecycleStatus === MlSnapshotLifecycleStatus.ACTIVE &&
    snapshot.rowCount > 0 &&
    snapshot.artifactUri,
  );
  const runCompatible = Boolean(
    run &&
    snapshotCompatible &&
    runHorizonCompatible &&
    run.datasetVersionId === context.datasetVersionId &&
    run.featureSnapshotId === context.snapshotId &&
    accountMatches(run.accountId) &&
    run.modelFamily === context.family,
  );
  const modelCompatible = Boolean(
    model &&
    runCompatible &&
    model.datasetVersionId === context.datasetVersionId &&
    model.featureSnapshotId === context.snapshotId &&
    model.trainingRunId === context.runId &&
    accountMatches(model.accountId) &&
    model.family === context.family &&
    (!context.deviceId ||
      Boolean(context.deviceType && model.compatibleDeviceTypes?.includes(context.deviceType))),
  );
  const policyScopeMatches = Boolean(
    policy &&
    accountMatches(policy.accountId) &&
    (context.deviceId
      ? (policy.scope === MlDeploymentScope.DEVICE && policy.deviceId === context.deviceId) ||
        (policy.scope === MlDeploymentScope.DEVICE_TYPE &&
          policy.deviceType === context.deviceType) ||
        policy.scope === MlDeploymentScope.ACCOUNT
      : policy.scope === MlDeploymentScope.ACCOUNT),
  );
  const approved = Boolean(
    modelCompatible &&
    model &&
    run?.status === MlTrainingRunStatus.SUCCEEDED &&
    run.artifactUri &&
    run.completedAt &&
    isOneOf(model.status, [MlModelStatus.APPROVED, MlModelStatus.ACTIVE]) &&
    model.approvedAt &&
    model.artifactUri,
  );
  const policyCompatible = Boolean(
    policyScopeMatches && approved && policy?.modelVersionId === context.modelId,
  );
  const labels = evidence.labels?.filter(
    (label) =>
      label.datasetVersionId === context.datasetVersionId &&
      accountMatches(label.accountId) &&
      label.horizonDays === context.horizonDays &&
      (!context.deviceId || label.deviceId === context.deviceId),
  );
  const positive = labels?.some((label) =>
    isOneOf(label.label, [MlLabelType.CONFIRMED_FAILURE, MlLabelType.CORRECTIVE_MAINTENANCE]),
  );
  const snapshotDetail = !snapshot
    ? t("features.selectAFeatureSnapshot")
    : !snapshot.modelFamily
      ? t("features.legacySnapshotFamilyIsUnknown")
      : snapshot.modelFamily !== context.family
        ? t("features.familyMismatchValue", { value0: snapshot.modelFamily })
        : failure && snapshot.horizonDays !== context.horizonDays
          ? t("features.horizonMismatchSnapshotValueDaysSelectedValueDays", {
              value0: snapshot.horizonDays ?? "unknown",
              value1: context.horizonDays ?? "unknown",
            })
          : !snapshotCompatible
            ? t("features.snapshotDatasetAccountDeviceScopeOrLifecycleIsIncompatible")
            : t("features.selectedSnapshotLineageVerified");
  const prediction = evidence.prediction;
  const modelSnapshot = evidence.snapshots.find((item) => item.id === model?.featureSnapshotId);
  const modelHorizonMismatch =
    failure && modelSnapshot && modelSnapshot.horizonDays !== context.horizonDays;
  const observed = Boolean(
    prediction &&
    context.deviceId &&
    prediction.deviceId === context.deviceId &&
    prediction.modelVersionId === context.modelId &&
    prediction.modelFamily === context.family &&
    (!failure || prediction.failureHorizonDays === context.horizonDays) &&
    prediction.predictionStatus === MlInferenceStatus.TRAINED_MODEL,
  );
  return [
    step(
      "dataset",
      "Dataset",
      !dataset
        ? "blocked"
        : !datasetCompatible
          ? "review"
          : dataset.status === MlDatasetStatus.READY
            ? "ready"
            : "review",
      !dataset
        ? t("features.selectADatasetVersion")
        : !datasetCompatible
          ? t("features.datasetAccountOrDeviceLineageIsIncompatibleOrUnknown")
          : t("features.valueSelectedVersion", { value0: dataset.status }),
    ),
    step(
      "labels",
      "Labels",
      !failure
        ? "ready"
        : !horizonValid || !datasetCompatible
          ? "review"
          : evidence.labels === null
            ? "unavailable"
            : positive
              ? "ready"
              : "blocked",
      !failure
        ? t("features.notRequiredForAnomalyDetection")
        : !horizonValid
          ? t("features.chooseAPositiveFailureHorizon")
          : evidence.labels === null
            ? t("features.loadLabelsForTheSelectedDatasetToVerify")
            : t("features.valueCompatibleLabelsFailurePositivesValue", {
                value0: labels?.length ?? 0,
                value1: positive ? "present" : "missing",
              }),
    ),
    step(
      "snapshot",
      t("features.featureSnapshot"),
      snapshotCompatible &&
        dataset?.status === MlDatasetStatus.READY &&
        Boolean(snapshot?.rowCount && snapshot.artifactUri)
        ? "ready"
        : snapshot
          ? "review"
          : "blocked",
      snapshotDetail,
    ),
    step(
      "training",
      "Training",
      !run
        ? "blocked"
        : !runCompatible
          ? "review"
          : run.status === MlTrainingRunStatus.QUEUED
            ? "queued"
            : run.status === MlTrainingRunStatus.RUNNING
              ? "running"
              : run.status === MlTrainingRunStatus.SUCCEEDED && run.artifactUri && run.completedAt
                ? "ready"
                : "review",
      !run
        ? t("features.selectATrainingRun")
        : !runCompatible
          ? t("features.trainingLineageDoesNotMatchTheSelectedSnapshotDataset")
          : `${run.status}${run.status === MlTrainingRunStatus.SUCCEEDED && (!run.artifactUri || !run.completedAt) ? " · completion artifact metadata unknown" : " · selected run"}`,
    ),
    step(
      "model",
      t("features.modelApproval"),
      approved && run?.status === MlTrainingRunStatus.SUCCEEDED
        ? "ready"
        : model
          ? "review"
          : "blocked",
      !model
        ? t("features.selectAnEvaluatedModel")
        : modelHorizonMismatch
          ? t("features.modelHorizonMismatchValueDaysSelectedValueDays", {
              value0: modelSnapshot.horizonDays ?? "unknown",
              value1: context.horizonDays ?? "unknown",
            })
          : !modelCompatible
            ? t("features.modelTrainingLineageFamilyOrScopeIsIncompatibleOr")
            : t("features.valueServerApprovalValue", {
                value0: model.status,
                value1: model.approvedAt ? "recorded" : "not recorded",
              }),
    ),
    step(
      "policy",
      t("features.deploymentConfiguration"),
      policyCompatible && policy?.mode !== MlDeploymentMode.DISABLED ? "ready" : "blocked",
      !policy
        ? t("features.selectADeploymentPolicy")
        : !policyCompatible
          ? t("features.policyModelOrDeploymentScopeDoesNotMatchSelected")
          : `${policy.mode} configuration${policy.mode === MlDeploymentMode.DISABLED ? " · deployment disabled" : " · runtime inference remains independent"}`,
    ),
    step(
      "monitoring",
      t("features.observedInference"),
      observed ? "ready" : "review",
      observed
        ? t("features.selectedModelInferenceRecordedAtValue", {
            value0: prediction?.createdAt ?? "",
          })
        : t("features.noMatchingObservedInferenceApprovalAndConfiguredPolicyDo"),
    ),
  ];
}
