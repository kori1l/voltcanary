import { isOneOf } from "../../../shared/valueMembership";
import { MlModelFamily } from "../../../analytics/mlModuleApi";
import { useTranslation } from "react-i18next";
import { t } from "../../../i18n";
import { MlFeatureSnapshotResponse } from "../../../analytics/mlModuleApi";
import { decodeDraftFields, draftScope } from "../../../components/scopedDrafts";
import { useScopedDraftValue } from "../../../components/useScopedDraftValue";

export type TrainingDraft = {
  datasetVersionId: string;
  featureSnapshotId: string;
  modelFamily: "ANOMALY_DETECTION" | "FAILURE_PREDICTION";
  algorithm: string;
  failureHorizonDays: number;
  minimumPositiveLabels: number;
  minimumLabelCoverage: number;
};

export function useTrainingDraft(
  accountId: string,
  datasetVersionId = "new",
  selection?: {
    snapshotId: string;
    family: TrainingDraft["modelFamily"];
    horizonDays: number | null;
  },
) {
  useTranslation();
  const initial: TrainingDraft = {
    datasetVersionId: datasetVersionId === "new" ? "" : datasetVersionId,
    featureSnapshotId: selection?.snapshotId ?? "",
    modelFamily: selection?.family ?? MlModelFamily.ANOMALY_DETECTION,
    algorithm: "baseline-statistical-anomaly-v1",
    failureHorizonDays: selection?.horizonDays ?? 14,
    minimumPositiveLabels: 20,
    minimumLabelCoverage: 0.8,
  };
  const scope = draftScope(accountId, `training.${datasetVersionId || "new"}`, "new-run-v1");
  return useScopedDraftValue(
    scope,
    initial,
    (data) => {
      const decoded = decodeDraftFields(data, initial);
      if (
        decoded?.modelFamily &&
        !isOneOf(decoded.modelFamily, [
          MlModelFamily.ANOMALY_DETECTION,
          MlModelFamily.FAILURE_PREDICTION,
        ])
      )
        return null;
      if (
        datasetVersionId !== "new" &&
        decoded?.datasetVersionId &&
        decoded.datasetVersionId !== datasetVersionId
      )
        return null;
      return decoded;
    },
    `voltcanary.ml.${accountId}.training.ANOMALY_DETECTION.training-run`,
  );
}

export function trainingBlockReason(
  datasetVersionId: string,
  featureSnapshotId: string,
  selectedSnapshot: MlFeatureSnapshotResponse | undefined,
  modelFamily: "ANOMALY_DETECTION" | "FAILURE_PREDICTION",
  failureHorizonDays: number,
) {
  if (!datasetVersionId) {
    return t("features.selectAReadyDatasetBeforeQueueingTraining");
  }
  if (!featureSnapshotId) {
    return t("features.selectOrGenerateAFeatureSnapshotBeforeQueueingTraining");
  }
  if (!selectedSnapshot) {
    return t("features.selectedFeatureSnapshotIsUnavailableGenerateOrSelectA");
  }
  if (selectedSnapshot.modelFamily && selectedSnapshot.modelFamily !== modelFamily) {
    return t("features.featureSnapshotFamilyValueMustMatchTrainingFamilyValue", {
      value0: selectedSnapshot.modelFamily,
      value1: modelFamily,
    });
  }
  if (
    modelFamily === MlModelFamily.FAILURE_PREDICTION &&
    (!failureHorizonDays || failureHorizonDays < 1)
  ) {
    return t("features.failurePredictionRequiresAPositiveHorizon");
  }
  if (
    modelFamily === MlModelFamily.FAILURE_PREDICTION &&
    selectedSnapshot.horizonDays &&
    selectedSnapshot.horizonDays !== failureHorizonDays
  ) {
    return t("features.featureSnapshotHorizonValueMustMatchTrainingHorizonValue", {
      value0: selectedSnapshot.horizonDays,
      value1: failureHorizonDays,
    });
  }
  return null;
}
