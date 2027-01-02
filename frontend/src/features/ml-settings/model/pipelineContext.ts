import { codeLabel } from "../../../shared/codeLabel";
import {
  DatasetPipelineStepStatus,
  type DatasetPipelineStep,
  type DatasetWorkbenchModelFamily,
} from "../../ml-datasets/model/datasetWorkbench.types";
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
        ? t("features.familyMismatchValue", { value0: codeLabel(snapshot.modelFamily) })
        : failure && snapshot.horizonDays !== context.horizonDays
          ? t("features.horizonMismatchSnapshotValueDaysSelectedValueDays", {
              value0: snapshot.horizonDays ?? t("devices.unknown"),
              value1: context.horizonDays ?? t("devices.unknown"),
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
      t("features.dataset"),
      !dataset
        ? DatasetPipelineStepStatus.BLOCKED
        : !datasetCompatible
          ? DatasetPipelineStepStatus.REVIEW
          : dataset.status === MlDatasetStatus.READY
            ? DatasetPipelineStepStatus.READY
            : DatasetPipelineStepStatus.REVIEW,
      !dataset
        ? t("features.selectADatasetVersion")
        : !datasetCompatible
          ? t("features.datasetAccountOrDeviceLineageIsIncompatibleOrUnknown")
          : t("features.valueSelectedVersion", { value0: codeLabel(dataset.status) }),
    ),
    step(
      "labels",
      t("features.labels"),
      !failure
        ? DatasetPipelineStepStatus.READY
        : !horizonValid || !datasetCompatible
          ? DatasetPipelineStepStatus.REVIEW
          : evidence.labels === null
            ? DatasetPipelineStepStatus.UNAVAILABLE
            : positive
              ? DatasetPipelineStepStatus.READY
              : DatasetPipelineStepStatus.BLOCKED,
      !failure
        ? t("features.notRequiredForAnomalyDetection")
        : !horizonValid
          ? t("features.chooseAPositiveFailureHorizon")
          : evidence.labels === null
            ? t("features.loadLabelsForTheSelectedDatasetToVerify")
            : t("features.valueCompatibleLabelsFailurePositivesValue", {
                value0: labels?.length ?? 0,
                value1: positive ? t("features.present") : t("features.missing"),
              }),
    ),
    step(
      "snapshot",
      t("features.featureSnapshot"),
      snapshotCompatible &&
        dataset?.status === MlDatasetStatus.READY &&
        Boolean(snapshot?.rowCount && snapshot.artifactUri)
        ? DatasetPipelineStepStatus.READY
        : snapshot
          ? DatasetPipelineStepStatus.REVIEW
          : DatasetPipelineStepStatus.BLOCKED,
      snapshotDetail,
    ),
    step(
      "training",
      t("features.training"),
      !run
        ? DatasetPipelineStepStatus.BLOCKED
        : !runCompatible
          ? DatasetPipelineStepStatus.REVIEW
          : run.status === MlTrainingRunStatus.QUEUED
            ? DatasetPipelineStepStatus.QUEUED
            : run.status === MlTrainingRunStatus.RUNNING
              ? DatasetPipelineStepStatus.RUNNING
              : run.status === MlTrainingRunStatus.SUCCEEDED && run.artifactUri && run.completedAt
                ? DatasetPipelineStepStatus.READY
                : DatasetPipelineStepStatus.REVIEW,
      !run
        ? t("features.selectATrainingRun")
        : !runCompatible
          ? t("features.trainingLineageDoesNotMatchTheSelectedSnapshotDataset")
          : `${codeLabel(run.status)}${run.status === MlTrainingRunStatus.SUCCEEDED && (!run.artifactUri || !run.completedAt) ? ` · ${t("features.completionArtifactMetadataUnknown")}` : ` · ${t("features.selectedRun")}`}`,
    ),
    step(
      "model",
      t("features.modelApproval"),
      approved && run?.status === MlTrainingRunStatus.SUCCEEDED
        ? DatasetPipelineStepStatus.READY
        : model
          ? DatasetPipelineStepStatus.REVIEW
          : DatasetPipelineStepStatus.BLOCKED,
      !model
        ? t("features.selectAnEvaluatedModel")
        : modelHorizonMismatch
          ? t("features.modelHorizonMismatchValueDaysSelectedValueDays", {
              value0: modelSnapshot.horizonDays ?? t("devices.unknown"),
              value1: context.horizonDays ?? t("devices.unknown"),
            })
          : !modelCompatible
            ? t("features.modelTrainingLineageFamilyOrScopeIsIncompatibleOr")
            : t("features.valueServerApprovalValue", {
                value0: codeLabel(model.status),
                value1: model.approvedAt ? t("features.recorded") : t("features.notRecorded"),
              }),
    ),
    step(
      "policy",
      t("features.deploymentConfiguration"),
      policyCompatible && policy?.mode !== MlDeploymentMode.DISABLED
        ? DatasetPipelineStepStatus.READY
        : DatasetPipelineStepStatus.BLOCKED,
      !policy
        ? t("features.selectADeploymentPolicy")
        : !policyCompatible
          ? t("features.policyModelOrDeploymentScopeDoesNotMatchSelected")
          : policy.mode === MlDeploymentMode.DISABLED
            ? t("features.valueConfigurationDeploymentDisabled", { value0: codeLabel(policy.mode) })
            : t("features.valueConfigurationRuntimeInferenceRemainsIndependent", {
                value0: codeLabel(policy.mode),
              }),
    ),
    step(
      "monitoring",
      t("features.observedInference"),
      observed ? DatasetPipelineStepStatus.READY : DatasetPipelineStepStatus.REVIEW,
      observed
        ? t("features.selectedModelInferenceRecordedAtValue", {
            value0: prediction?.createdAt ?? "",
          })
        : t("features.noMatchingObservedInferenceApprovalAndConfiguredPolicyDo"),
    ),
  ];
}
